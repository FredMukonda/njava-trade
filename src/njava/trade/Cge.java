package njava.trade;

import njava.Out;
import org.apache.commons.math3.linear.*;
import tech.tablesaw.api.*;

import java.util.*;

/**
 * A computable general equilibrium model of one country, built from its social accounting matrix (SAM): firms, households,
 * government, investment and trade with the rest of the world, all markets clearing together.
 *
 * <pre>
 *   Cge m = Cge.of(sam, "sectors=agr min man srv; factors=labour capital; households=rural urban");
 *   m.describe();   m.check();
 *   Cge r = m.tariff("man", 0);                 // no tariff on manufactures
 *   r.summary();   r.sectors();   r.households();   r.plot();
 *   m.fixedWage("labour").worldPrice("min", 10).summary();
 * </pre>
 *
 * <b>The model.</b> Firms combine inputs in fixed proportions with a CES bundle of factors, and sell at home or abroad (CET).
 * Buyers combine home goods and imports (CES, Armington). Households spend with a linear expenditure system, Cobb-Douglas unless
 * {@link #demand} is used. The country is small: world prices are given. All prices are 1 in the base year and are measured against consumer prices.
 * <b>Closures.</b> Unless changed, factors are fully employed and move freely, government spending and investment are fixed in
 * volume, foreign saving is fixed in foreign money, and households' saving pays for what is missing. A tariff cut is then paid
 * for by households without distortion, so the welfare effect is complete.
 * <b>The SAM.</b> Rows receive, columns pay. Roles: sectors (or activities and commodities apart), factors, households, and if
 * present enterprises, government, saving, world, tariffs, sales (indirect taxes), exporttax, activitytax, incometax, stocks and margins.
 * Usual names of the last ones are recognised. With sectors that are both activity and good, sales taxes are taken as taxes on output.
 */
public final class Cge {
    // names
    private String[] A, C, F, H;                             // activities, commodities, factors, households followed by enterprises
    private int nh;                                          // households among H
    // base data: values, equal to quantities at base prices
    private double[][] make, io, va, mg, xm, cons, dist, pay;    // [a][c], [c][a], [f][a], margins per unit sold at home and abroad [c'][c], [c][h], factor income shares [f][h], transfer shares [from][to]
    private double[] ta, tm0, te0, tq0, M0, E0, D0, X0, Q0, QA0, Eb, R0, rm, ms, up, G, I, FS, fGov, fRow, dtax, sav, hGov, hRow, gTr, rTr, Y0;
    private double gRow, rGov, fsav0, gsav0, inv0;
    private double[] rTf;                                    // factor income from abroad
    // elasticities
    private double[] sArm, sCet, sVa, eta;
    private double frisch = 0;                               // 0: Cobb-Douglas
    // scenario
    private double[] tm, te, tq, taN, pwm, pwe, prod, fs, quota;
    private double[] aim, abroad;                            // wanted output as a ratio to the base year (NaN: none), and the foreign share in the return on added capital
    private int[] aimBy;                                     // -1 productivity, else the factor whose stock grows
    private double fsav, numeraire = 1;
    private int[] fMode;                                     // 0 mobile, 1 specific to each activity, 2 fixed real wage, 3 long run
    private boolean saveDriven, fixedRate, balanced;
    private String replace = "";
    private String what = "base year", closure = "";
    private Sol sol, base;

    private Cge() {}

    // ------------------------------------------------------------------ reading the SAM

    private static final Map<String, String> USUAL = new LinkedHashMap<>();
    static {
        USUAL.put("government", "gov|govt|government|state"); USUAL.put("saving", "s-i|si|sav|saving|savings|inv|investment|savinv|sav-inv|save-inv");
        USUAL.put("world", "row|world|ext|abroad|rest of the world|restofworld"); USUAL.put("tariffs", "tar|tariff|tariffs|mtax|imptax|importtax|trf|duties");
        USUAL.put("sales", "stax|sales|salestax|itax|indtax|indirect|idt|vat|indirecttax"); USUAL.put("exporttax", "etax|exptax|exporttax"); USUAL.put("activitytax", "atax|acttax|activitytax|ptax|prodtax");
        USUAL.put("incometax", "ytax|dtax|instax|hotax|dirtax|incometax|directtax"); USUAL.put("stocks", "dstk|stocks|dst"); USUAL.put("margins", "trc|trcost|trcosts|margins|trcd|trcm|trce");
        USUAL.put("enterprises", "ent|ents|enterprises|firms|enterprise|corp");
    }

    /**
     * A model from a SAM. The table has the accounts' names in its first column and one column per account in any order (a total
     * is ignored). roles names the accounts: "sectors=agr man; factors=labour capital; households=rural urban". Use
     * "activities=a-*; commodities=c-*" when the SAM separates them; a star stands for any ending.
     */
    public static Cge of(Table sam, String roles) {
        double[][] t; String[] n;
        { List<String> names = new ArrayList<>(); String[] first = Cols.text(sam, sam.columnNames().get(0));
            for (String s : first) if (!s.isBlank() && !s.equalsIgnoreCase("total")) names.add(s);
            n = names.toArray(new String[0]); t = new double[n.length][n.length];
            for (int j = 0; j < n.length; j++) { double[] v = Cols.num(sam, col(sam, n[j])); for (int i = 0, k = 0; i < first.length; i++) if (!first[i].isBlank() && !first[i].equalsIgnoreCase("total")) t[k++][j] = Measures.nz(v[i]); } }
        // roles
        Map<String, List<Integer>> role = new HashMap<>();
        Set<Integer> left = new LinkedHashSet<>();
        for (int i = 0; i < n.length; i++) left.add(i);
        for (String part : roles.split(";")) {
            if (part.isBlank()) continue;
            int q = part.indexOf('=');
            if (q < 0) throw new IllegalArgumentException("Write the roles like \"sectors=agr man; factors=labour capital; households=hh\".");
            String r = part.substring(0, q).strip().toLowerCase(Locale.ROOT);
            if (!Set.of("sectors", "activities", "commodities", "factors", "households").contains(r) && !USUAL.containsKey(r)) throw new IllegalArgumentException("Unknown role \"" + r + "\". Roles: sectors, activities, commodities, factors, households, " + String.join(", ", USUAL.keySet()) + ".");
            for (String w : Cols.words(part.substring(q + 1))) {
                boolean hit = false;
                for (int i = 0; i < n.length; i++) if (w.endsWith("*") ? n[i].toLowerCase(Locale.ROOT).startsWith(w.substring(0, w.length() - 1).toLowerCase(Locale.ROOT)) : n[i].equalsIgnoreCase(w)) if (left.remove(i)) { role.computeIfAbsent(r, k -> new ArrayList<>()).add(i); hit = true; }
                if (!hit) throw new IllegalArgumentException("The SAM has no free account \"" + w + "\". Its accounts: " + String.join(" ", n) + ".");
            }
        }
        for (Integer i : new ArrayList<>(left)) for (var u : USUAL.entrySet()) if (n[i].toLowerCase(Locale.ROOT).matches(u.getValue())) { role.computeIfAbsent(u.getKey(), k -> new ArrayList<>()).add(i); left.remove(i); break; }
        if (!left.isEmpty()) throw new IllegalArgumentException("Give these accounts a role: " + String.join(" ", left.stream().map(i -> n[i]).toList()) + ".");
        for (String r : new String[]{"factors", "households", "government", "saving", "world"}) if (!role.containsKey(r)) throw new IllegalArgumentException("The SAM needs an account for: " + r + ".");
        double tot = 0;
        for (double[] r : t) for (double v : r) tot += Math.abs(v);
        StringBuilder bad = new StringBuilder();
        for (int i = 0; i < n.length; i++) { double r = 0, c = 0; for (int j = 0; j < n.length; j++) { r += t[i][j]; c += t[j][i]; } if (Math.abs(r - c) > 1e-6 * tot) bad.append(' ').append(n[i]).append(" (").append(Out.f(r, 2)).append(" in, ").append(Out.f(c, 2)).append(" out)"); }
        if (bad.length() > 0) throw new IllegalArgumentException("Receipts and payments differ for:" + bad + ". Correct the SAM, or use Cge.balance(sam) when the gaps are small.");
        return new Cge().build(t, n, role);
    }

    /** Sectors for {@link #nexus(String, String)}: 42 activities in 15 groups. */
    public static final String SECTORS = "crops=maiz rice ocer puls oils root vege sugr toba cott frui coff ocrp; livestock=catt poul oliv; forest_fish=fore fish; mining=mine; food=food beve; textiles=text; "
            + "chemicals=chem nmet; metals=metl; machinery=mach; other_manuf=wood oman; utilities=elec watr; construction=cons; trade_transport=trad tran hotl; services=comm fsrv real bsrv osrv; public=padm educ heal";

    /** A model from the file of an IFPRI Nexus SAM (freely available for many countries), with all its 42 activities. */
    public static Cge nexus(String file) { return nexus(file, ""); }

    /**
     * The same with accounts added up into groups, for goods, factors or households: Cge.SECTORS, or your own such as
     * "farming=maiz rice ocer; rural=hhd-r1 hhd-r2". Accounts that are not named stay as they are.
     */
    public static Cge nexus(String file, String groups) { return of(aggregate(read(file), groups), "activities=a*; commodities=c*; factors=f*; households=" + households(groups)); }

    private static String households(String groups) {
        StringBuilder s = new StringBuilder("hhd*");
        for (String g : groups.split(";")) { int q = g.indexOf('='); if (q > 0 && g.substring(q + 1).toLowerCase(Locale.ROOT).contains("hhd")) s.append(' ').append(g.substring(0, q).strip()); }
        return s.length() > 4 && groups.toLowerCase(Locale.ROOT).split("hhd-").length > 10 ? s.substring(5) : s.toString();
    }

    /** Reads a SAM from a csv file: the accounts are found by matching a column of names with the header, wherever that column stands. */
    public static Table read(String file) {
        List<String[]> rows = new ArrayList<>();
        try { for (String l : java.nio.file.Files.readString(java.nio.file.Path.of(file)).replace("\uFEFF", "").split("\\R")) rows.add(cut(l)); }
        catch (java.io.IOException e) { throw new IllegalArgumentException("Cannot read " + file + ": " + e.getMessage()); }
        String[] h = rows.get(0);
        Set<String> head = new HashSet<>(Arrays.asList(h));
        head.remove("");
        int at = 0, best = -1;
        for (int c = 0; c < Math.min(3, h.length); c++) { int k = 0; for (String[] r : rows.subList(1, rows.size())) if (c < r.length && head.contains(r[c])) k++; if (k > best) { best = k; at = c; } }
        if (best < 3) throw new IllegalArgumentException("No column of " + file + " has the same names as its header.");
        List<String> names = new ArrayList<>();
        List<String[]> keep = new ArrayList<>();
        for (String[] r : rows.subList(1, rows.size())) if (at < r.length && head.contains(r[at]) && !r[at].equalsIgnoreCase("total")) { names.add(r[at]); keep.add(r); }
        Table t = Table.create("SAM", StringColumn.create("account", names));
        for (int j = at + 1; j < h.length; j++) {
            if (!names.contains(h[j])) continue;
            double[] v = new double[names.size()];
            for (int i = 0; i < v.length; i++) { String s = j < keep.get(i).length ? keep.get(i)[j].replace(",", "").strip() : ""; v[i] = s.isEmpty() || s.equals("-") ? 0 : Double.parseDouble(s); }
            t.addColumns(DoubleColumn.create(h[j], v));
        }
        return Cols.nice(t);
    }

    private static String[] cut(String l) {
        List<String> r = new ArrayList<>(); StringBuilder b = new StringBuilder(); boolean q = false;
        for (char c : l.toCharArray()) if (c == '"') q = !q; else if (c == ',' && !q) { r.add(b.toString().strip()); b.setLength(0); } else b.append(c);
        r.add(b.toString().strip());
        return r.toArray(new String[0]);
    }

    /** Adds accounts of a SAM up into groups: "farming=amaiz arice; rural=hhd-r1 hhd-r2". A name without its first letter a or c stands for both the activity and the commodity. */
    public static Table aggregate(Table sam, String groups) {
        String[] n = Cols.text(sam, sam.columnNames().get(0));
        Map<String, String> to = new HashMap<>();
        for (String g : groups.split(";")) {
            if (g.isBlank()) continue;
            int q = g.indexOf('=');
            if (q < 0) throw new IllegalArgumentException("Write groups like \"farming=maiz rice; rural=hhd-r1 hhd-r2\".");
            String name = g.substring(0, q).strip();
            for (String w : Cols.words(g.substring(q + 1))) {
                boolean hit = false;
                for (String a : n) if (a.equalsIgnoreCase(w)) { to.put(a, name); hit = true; } else if (a.equalsIgnoreCase("a" + w)) { to.put(a, "a" + name); hit = true; } else if (a.equalsIgnoreCase("c" + w)) { to.put(a, "c" + name); hit = true; }
                if (!hit) throw new IllegalArgumentException("The SAM has no account \"" + w + "\". Its accounts: " + String.join(" ", n) + ".");
            }
        }
        Map<String, Integer> at = new LinkedHashMap<>();
        for (String a : n) if (!a.isBlank() && !a.equalsIgnoreCase("total")) at.putIfAbsent(to.getOrDefault(a, a), at.size());
        double[][] v = new double[at.size()][at.size()];
        for (String b : n) { if (b.isBlank() || b.equalsIgnoreCase("total")) continue; double[] c = Cols.num(sam, col(sam, b)); for (int i = 0; i < n.length; i++) if (!n[i].isBlank() && !n[i].equalsIgnoreCase("total")) v[at.get(to.getOrDefault(b, b))][at.get(to.getOrDefault(n[i], n[i]))] += Measures.nz(c[i]); }
        Table t = Table.create("SAM", StringColumn.create("account", new ArrayList<>(at.keySet())));
        for (var e : at.entrySet()) t.addColumns(DoubleColumn.create(e.getKey(), v[e.getValue()]));
        return Cols.nice(t);
    }

    private static String col(Table t, String n) { for (int j = 1; j < t.columnCount(); j++) if (t.column(j).name().equalsIgnoreCase(n)) return t.column(j).name(); throw new IllegalArgumentException("The SAM has a row " + n + " but no column with that name."); }

    /**
     * Balances a SAM whose receipts and payments differ: each account's row and column are scaled by one factor until they agree.
     * Zeros stay zero and signs stay. Good for rounding and small gaps; large gaps mean that data are wrong or missing.
     */
    public static Table balance(Table sam) {
        String[] first = Cols.text(sam, sam.columnNames().get(0));
        List<Integer> at = new ArrayList<>();
        for (int i = 0; i < first.length; i++) if (!first[i].isBlank() && !first[i].equalsIgnoreCase("total")) at.add(i);
        int n = at.size();
        double[][] a = new double[n][n];
        boolean[][] neg = new boolean[n][n];
        for (int j = 0; j < n; j++) { double[] v = Cols.num(sam, col(sam, first[at.get(j)])); for (int i = 0; i < n; i++) { double x = Measures.nz(v[at.get(i)]); if (x < 0) { a[j][i] -= x; neg[i][j] = true; } else a[i][j] += x; } }
        double[][] b0 = Arrays.stream(a).map(double[]::clone).toArray(double[][]::new);
        double[] d = new double[n];
        Arrays.fill(d, 1);
        for (int it = 0; it < 100000; it++) {
            double gap = 0;
            for (int i = 0; i < n; i++) {
                double r = 0, c = 0;
                for (int j = 0; j < n; j++) if (j != i) { r += b0[i][j] * d[i] / d[j]; c += b0[j][i] * d[j] / d[i]; }
                if (r <= 0 && c <= 0) continue;
                if (r <= 0 || c <= 0) throw new IllegalArgumentException("Account " + first[at.get(i)] + " only " + (r <= 0 ? "pays" : "receives") + ".");
                gap = Math.max(gap, Math.abs(r / c - 1)); d[i] *= Math.sqrt(c / r);
            }
            if (gap < 1e-13) break;
        }
        Table t = Table.create("SAM", StringColumn.create("account", at.stream().map(i -> first[i]).toList()));
        double[][] orig = new double[n][n];
        for (int j = 0; j < n; j++) { double[] v = Cols.num(sam, col(sam, first[at.get(j)])); for (int i = 0; i < n; i++) orig[i][j] = Measures.nz(v[at.get(i)]); }
        for (int j = 0; j < n; j++) { double[] v = new double[n]; for (int i = 0; i < n; i++) v[i] = neg[i][j] ? orig[i][j] * d[j] / d[i] : orig[i][j] * d[i] / d[j]; t.addColumns(DoubleColumn.create(first[at.get(j)], v)); }
        return Cols.nice(t);
    }

    private static double cell(double[][] t, List<Integer> r, List<Integer> c) { double s = 0; if (r != null && c != null) for (int i : r) for (int j : c) s += t[i][j]; return s; }
    private static double cell(double[][] t, int r, List<Integer> c) { return cell(t, List.of(r), c); }
    private static double cell(double[][] t, List<Integer> r, int c) { return cell(t, r, List.of(c)); }

    private Cge build(double[][] t, String[] n, Map<String, List<Integer>> role) {
        List<Integer> sec = role.getOrDefault("sectors", List.of()), act = role.get("activities"), com = role.get("commodities"), fac = role.get("factors"), hh = role.get("households"),
                ent = role.getOrDefault("enterprises", List.of()), gov = role.get("government"), si = role.get("saving"), row = role.get("world"), tar = role.get("tariffs"), stax = role.get("sales"),
                xt = role.get("exporttax"), at = role.get("activitytax"), dt = role.get("incometax"), stk = role.get("stocks"), trc = role.get("margins");
        boolean one = !sec.isEmpty();
        if (one == (act != null || com != null) || !one && (act == null || com == null)) throw new IllegalArgumentException("Name either the sectors, or both the activities and the commodities.");
        List<Integer> a = one ? sec : act, c = one ? sec : com, h = new ArrayList<>(hh);
        h.addAll(ent);
        A = names(n, a); C = names(n, c); plain(); F = names(n, fac); H = names(n, h); nh = hh.size();
        int na = A.length, nc = C.length, nf = F.length, m = H.length;
        io = new double[nc][na]; va = new double[nf][na]; make = new double[na][nc]; cons = new double[nc][m]; dist = new double[nf][m]; pay = new double[m][m]; mg = new double[nc][nc]; xm = new double[nc][nc]; Eb = new double[nc]; R0 = new double[nc]; rm = new double[nc]; ms = new double[nc]; up = new double[nc];
        ta = new double[na]; QA0 = new double[na]; tm0 = new double[nc]; te0 = new double[nc]; tq0 = new double[nc]; M0 = new double[nc]; E0 = new double[nc]; D0 = new double[nc]; X0 = new double[nc]; Q0 = new double[nc]; G = new double[nc]; I = new double[nc];
        FS = new double[nf]; fGov = new double[nf]; fRow = new double[nf]; rTf = new double[nf]; dtax = new double[m]; sav = new double[m]; hGov = new double[m]; hRow = new double[m]; gTr = new double[m]; rTr = new double[m]; Y0 = new double[m];
        for (int j = 0; j < na; j++) {
            int q = a.get(j);
            double cost = 0;
            for (int i = 0; i < nc; i++) { io[i][j] = t[c.get(i)][q]; cost += io[i][j]; }
            for (int f = 0; f < nf; f++) { va[f][j] = t[fac.get(f)][q]; cost += va[f][j]; if (va[f][j] < 0) throw new IllegalArgumentException("Negative factor income: " + F[f] + " in " + A[j] + "."); }
            double tx = cell(t, at, q) + (one ? cell(t, stax, q) : cell(t, stax, q) + cell(t, gov, q));
            QA0[j] = cost + tx;
            if (QA0[j] <= 0) throw new IllegalArgumentException("Activity " + A[j] + " has no output.");
            ta[j] = tx / QA0[j];
            if (one) make[j][j] = QA0[j]; else for (int i = 0; i < nc; i++) make[j][i] = t[q][c.get(i)];
        }
        if (!one) for (int j = 0; j < na; j++) for (int k = 0; k < m; k++) {                      // what households eat of their own output
            double v = t[a.get(j)][h.get(k)];
            if (v == 0) continue;
            int b = 0; for (int i = 0; i < nc; i++) if (make[j][i] > make[j][b]) b = i;
            make[j][b] += v; cons[b][k] += v;
        }
        double[][] mc = new double[nc][];
        double mt = 0;
        for (int i = 0; i < nc; i++) mt += cell(t, c.get(i), trc);
        StringBuilder again = new StringBuilder();
        for (int i = 0; i < nc; i++) {
            int q = c.get(i);
            M0[i] = cell(t, row, q); E0[i] = cell(t, q, row);
            double duty = cell(t, tar, q), xtax = cell(t, xt, q), sale = one ? 0 : cell(t, stax, q) + cell(t, gov, q), marg = cell(t, trc, q);
            for (int j = 0; j < na; j++) X0[i] += make[j][i];
            double all = X0[i] + M0[i] + duty, rate = all > 0 ? marg / all : 0;                  // margins fall on all sales alike
            Eb[i] = (E0[i] - xtax) / (1 + rate);
            if (Eb[i] > X0[i] * (1 + 1e-9)) {                                                    // exports hold home goods and imports in the proportion of supply; the imports pass duty free
                double own = Eb[i] * X0[i] / (X0[i] + M0[i]);
                R0[i] = Eb[i] - own; M0[i] -= R0[i]; Eb[i] = own; E0[i] = own * (1 + rate) + xtax; again.append(' ').append(C[i]);
                if (M0[i] < -1e-9) throw new IllegalArgumentException("Exports of " + C[i] + " exceed output and imports together.");
            }
            te0[i] = E0[i] > 0 ? xtax / E0[i] : 0; tm0[i] = M0[i] > 0 ? duty / M0[i] : 0; rm[i] = rate;
            D0[i] = X0[i] - Eb[i]; if (D0[i] < 1e-9 * X0[i]) D0[i] = 0;
            Q0[i] = D0[i] + M0[i] * (1 + tm0[i]);
            tq0[i] = Q0[i] > 0 ? sale / Q0[i] : 0;
            up[i] = 1 + tq0[i] + rate;
            if (rate > 0) for (int k = 0; k < nc; k++) { double sh = cell(t, c.get(k), trc) / mt; ms[k] = sh; mg[k][i] = rate * sh; xm[k][i] = E0[i] > 0 ? rate * Eb[i] / E0[i] * sh : 0; }
            for (int k = 0; k < m; k++) cons[i][k] += t[q][h.get(k)];
            G[i] = cell(t, q, gov); I[i] = cell(t, q, si) + cell(t, q, stk);
        }
        if (again.length() > 0) System.out.println("More is exported than produced, so exports include imported goods:" + again + ". That part passes through at world prices.");
        for (int f = 0; f < nf; f++) {
            int q = fac.get(f);
            for (int j = 0; j < na; j++) FS[f] += va[f][j];
            rTf[f] = cell(t, q, row);
            double y = FS[f] + rTf[f];
            for (int k = 0; k < m; k++) dist[f][k] = t[h.get(k)][q] / y;
            fGov[f] = (cell(t, gov, q) + cell(t, dt, q)) / y; fRow[f] = cell(t, row, q) / y;
        }
        for (int k = 0; k < m; k++) {
            int q = h.get(k);
            for (int j = 0; j < n.length; j++) Y0[k] += t[j][q];
            for (int l = 0; l < m; l++) pay[k][l] = t[h.get(l)][q] / Y0[k];
            dtax[k] = cell(t, dt, q) / Y0[k]; hGov[k] = cell(t, gov, q) / Y0[k]; sav[k] = cell(t, si, q) / Y0[k]; hRow[k] = cell(t, row, q) / Y0[k];
            gTr[k] = cell(t, q, gov); rTr[k] = cell(t, q, row);
        }
        gRow = cell(t, row, gov); rGov = cell(t, gov, row); gsav0 = cell(t, si, gov); fsav0 = cell(t, si, row);
        for (double v : I) inv0 += v;
        sArm = fill(nc, 2); sCet = fill(nc, 2); sVa = fill(na, 0.8); eta = fill(nc, 1);
        tm = tm0.clone(); te = te0.clone(); tq = tq0.clone(); taN = ta.clone(); pwm = fill(nc, 1); pwe = fill(nc, 1); prod = fill(na, 1); fs = fill(nf, 1); quota = fill(nc, Double.NaN); aim = fill(na, Double.NaN); abroad = new double[na]; aimBy = new int[na]; fsav = fsav0; fMode = new int[nf];
        return this;
    }

    /** The accounts amaiz and cmaiz are both called maiz when that is clear. */
    private void plain() {
        for (String s : A) if (!s.matches("a.+")) return;
        for (String s : C) if (!s.matches("c.+")) return;
        Set<String> x = new HashSet<>(), y = new HashSet<>();
        for (String s : A) x.add(s.substring(1)); for (String s : C) y.add(s.substring(1));
        if (!x.equals(y)) return;
        A = Arrays.stream(A).map(s -> s.substring(1).replaceFirst("^[-_]", "")).toArray(String[]::new); C = Arrays.stream(C).map(s -> s.substring(1).replaceFirst("^[-_]", "")).toArray(String[]::new);
    }

    private static double[] fill(int n, double v) { double[] r = new double[n]; Arrays.fill(r, v); return r; }
    private static String[] names(String[] n, List<Integer> at) { return at.stream().map(i -> n[i]).toArray(String[]::new); }

    // ------------------------------------------------------------------ choices

    private Cge copy() {
        Cge g = new Cge();
        g.A = A; g.C = C; g.F = F; g.H = H; g.nh = nh; g.make = make; g.io = io; g.va = va; g.mg = mg; g.xm = xm; g.Eb = Eb; g.R0 = R0; g.rm = rm; g.ms = ms; g.up = up; g.cons = cons; g.dist = dist; g.pay = pay; g.ta = ta; g.tm0 = tm0; g.te0 = te0; g.tq0 = tq0; g.M0 = M0; g.E0 = E0; g.D0 = D0; g.X0 = X0; g.Q0 = Q0; g.QA0 = QA0; g.G = G; g.I = I; g.FS = FS;
        g.fGov = fGov; g.fRow = fRow; g.rTf = rTf; g.dtax = dtax; g.sav = sav; g.hGov = hGov; g.hRow = hRow; g.gTr = gTr; g.rTr = rTr; g.Y0 = Y0; g.gRow = gRow; g.rGov = rGov; g.fsav0 = fsav0; g.gsav0 = gsav0; g.inv0 = inv0; g.frisch = frisch;
        g.sArm = sArm.clone(); g.sCet = sCet.clone(); g.sVa = sVa.clone(); g.eta = eta.clone();
        g.tm = tm.clone(); g.te = te.clone(); g.tq = tq.clone(); g.taN = taN.clone(); g.pwm = pwm.clone(); g.pwe = pwe.clone(); g.prod = prod.clone(); g.fs = fs.clone(); g.quota = quota.clone(); g.aim = aim.clone(); g.aimBy = aimBy.clone(); g.abroad = abroad.clone(); g.fsav = fsav; g.numeraire = numeraire;
        g.fMode = fMode.clone(); g.saveDriven = saveDriven; g.balanced = balanced; g.fixedRate = fixedRate; g.replace = replace; g.what = what; g.closure = closure;
        return g;
    }

    private static int[] pick(String[] all, String names, String what) {
        if (names.strip().equalsIgnoreCase("all")) { int[] r = new int[all.length]; for (int i = 0; i < r.length; i++) r[i] = i; return r; }
        List<Integer> l = new ArrayList<>();
        for (String w : Cols.words(names)) { int k = -1; for (int i = 0; i < all.length; i++) if (all[i].equalsIgnoreCase(w)) k = i; if (k < 0) throw new IllegalArgumentException("No " + what + " \"" + w + "\". The model has: " + String.join(" ", all) + "."); l.add(k); }
        return l.stream().mapToInt(i -> i).toArray();
    }

    /** Elasticities for some goods ("all" for all): substitution between home goods and imports, transformation between home sales and exports. Both are 2 unless set. */
    public Cge trade(String goods, double substitution, double transformation) { Cge g = copy(); for (int i : pick(C, goods, "good")) { g.sArm[i] = pos(substitution); g.sCet[i] = pos(transformation); } return g; }

    /** The elasticity of substitution between factors in some activities (0.8 unless set). */
    public Cge factors(String activities, double substitution) { Cge g = copy(); for (int i : pick(A, activities, "activity")) g.sVa[i] = pos(substitution); return g; }

    private static double pos(double v) { if (!(v > 0)) throw new IllegalArgumentException("Elasticities must be above 0."); return v; }

    /**
     * Household demand with necessities (a linear expenditure system): income elasticities of goods, "agr=0.6 srv=1.2" (1 for the
     * others, all scaled so that budgets add up), and the Frisch parameter, about -4 for poor and -2 for richer households.
     */
    public Cge demand(double frisch, String incomeElasticities) {
        if (!(frisch < -1)) throw new IllegalArgumentException("The Frisch parameter is below -1.");
        Cge g = copy(); g.frisch = frisch;
        for (String p : Cols.words(incomeElasticities)) { String[] kv = p.split("="); g.eta[pick(C, kv[0], "good")[0]] = Double.parseDouble(kv[1]); }
        return g;
    }

    private Cge mode(String factors, int k, String how) { Cge g = copy(); for (int f : pick(F, factors, "factor")) g.fMode[f] = k; g.closure += (closure.isEmpty() ? "" : "; ") + factors + " " + how; return g; }

    /** These factors stay in their activity: a short run, in which returns differ between activities. */
    public Cge specific(String factors) { return mode(factors, 1, "fixed in each activity"); }

    /** Unemployment: the wage stays constant against consumer prices, and employment changes. */
    public Cge fixedWage(String factors) { return mode(factors, 2, "at a fixed real wage"); }

    /** The long run: capital grows or shrinks until its return, against the price of investment goods, is back at the base level. Nobody pays for the added capital here, so read output rather than welfare; {@link #path} does pay for it. */
    public Cge longRun(String factors) { return mode(factors, 3, "adjusts until its real return is back"); }

    /** Investment follows saving, instead of being fixed. Consumption is then not the whole welfare effect. */
    public Cge investmentFollowsSaving() { Cge g = copy(); g.saveDriven = true; g.balanced = false; g.closure += (closure.isEmpty() ? "" : "; ") + "investment follows saving"; return g; }

    /** Households, government and investment share gains and losses: each keeps its share of total spending at home. Households' saving adjusts to investment. */
    public Cge balanced() { Cge g = copy(); g.balanced = true; g.saveDriven = false; g.closure += (closure.isEmpty() ? "" : "; ") + "consumption, government and investment keep their shares"; return g; }

    /** The government keeps its real saving by changing a tax: "income" (all households' rates by equal points) or "sales" (all goods by equal points). */
    public Cge replaceRevenue(String tax) {
        if (!tax.matches("income|sales")) throw new IllegalArgumentException("Use replaceRevenue(\"income\") or replaceRevenue(\"sales\").");
        Cge g = copy(); g.replace = tax; g.closure += (closure.isEmpty() ? "" : "; ") + tax + " tax makes up lost revenue"; return g;
    }

    /** The exchange rate stays fixed against consumer prices, and foreign saving pays for the change in the trade balance. */
    public Cge fixedExchangeRate() { Cge g = copy(); g.fixedRate = true; g.closure += (closure.isEmpty() ? "" : "; ") + "fixed exchange rate"; return g; }

    // ------------------------------------------------------------------ shocks

    private Cge say(String s) { what = what.equals("base year") ? s : what + "; " + s; return this; }

    /** A new tariff, in %, on some goods. */
    public Cge tariff(String goods, double rate) { Cge g = copy(); for (int i : pick(C, goods, "good")) { g.tm[i] = rate / 100; g.quota[i] = Double.NaN; } return g.say("tariff on " + goods + " " + Out.f(rate, 1) + "%"); }

    /** All tariffs changed by a percentage: tariffs(-50) halves them. */
    public Cge tariffs(double percent) { Cge g = copy(); for (int i = 0; i < C.length; i++) g.tm[i] *= 1 + percent / 100; return g.say("all tariffs " + sg(percent)); }

    /** A new export tax, in %, on some goods. */
    public Cge exportTax(String goods, double rate) { Cge g = copy(); for (int i : pick(C, goods, "good")) g.te[i] = rate / 100; return g.say("export tax on " + goods + " " + Out.f(rate, 1) + "%"); }

    /** A new sales tax, in % of the price before tax, on some goods. */
    public Cge salesTax(String goods, double rate) { Cge g = copy(); for (int i : pick(C, goods, "good")) g.tq[i] = rate / 100; return g.say("sales tax on " + goods + " " + Out.f(rate, 1) + "%"); }

    /** Imports of some goods limited to a volume, in % of the base year. The licences are sold, so the rent goes to the government. */
    public Cge quota(String goods, double percentOfBase) { Cge g = copy(); for (int i : pick(C, goods, "good")) { if (M0[i] <= 0) throw new IllegalArgumentException("There are no imports of " + C[i] + "."); g.quota[i] = percentOfBase / 100; } return g.say("imports of " + goods + " held at " + Out.f(percentOfBase, 0) + "%"); }

    /** World prices of some goods, both as exports and as imports, changed by a percentage. */
    public Cge worldPrice(String goods, double percent) { return exportPrice(goods, percent).copyFrom(importPrice(goods, percent)).rename("world price of " + goods + " " + sg(percent)); }
    private Cge copyFrom(Cge o) { pwm = o.pwm.clone(); return this; }
    private Cge rename(String s) { int k = what.lastIndexOf("; "); what = k < 0 ? s : what.substring(0, k + 2) + s; return this; }

    /** World prices of exports changed by a percentage. */
    public Cge exportPrice(String goods, double percent) { Cge g = copy(); for (int i : pick(C, goods, "good")) g.pwe[i] *= 1 + percent / 100; return g.say("export price of " + goods + " " + sg(percent)); }

    /** World prices of imports changed by a percentage. */
    public Cge importPrice(String goods, double percent) { Cge g = copy(); for (int i : pick(C, goods, "good")) g.pwm[i] *= 1 + percent / 100; return g.say("import price of " + goods + " " + sg(percent)); }

    /** Productivity of factors in some activities changed by a percentage. */
    public Cge productivity(String activities, double percent) { Cge g = copy(); for (int i : pick(A, activities, "activity")) g.prod[i] *= 1 + percent / 100; return g.say("productivity in " + activities + " " + sg(percent)); }

    /** The supply of a factor changed by a percentage. */
    public Cge supply(String factors, double percent) { Cge g = copy(); for (int f : pick(F, factors, "factor")) g.fs[f] *= 1 + percent / 100; return g.say("supply of " + factors + " " + sg(percent)); }

    /**
     * Output targets: some activities reach an output, in % above the base year, and the model finds what that takes.
     * by is "productivity" (better yields, for free) or a factor that is {@link #specific}, such as "fcap": investors then build up its
     * stock in these activities. foreignShare (0 to 1) of the return on the added stock leaves the country. {@link #targetTable} shows
     * how much productivity or capital the target takes. Nobody at home pays for the added capital, so gains are an upper bound.
     * <pre>  m.specific("fcap").target("mine=150 metl=150", "fcap", 0.6).target("maiz=50", "productivity", 0)  </pre>
     */
    public Cge target(String outputs, String by, double foreignShare) {
        if (!(foreignShare >= 0 && foreignShare <= 1)) throw new IllegalArgumentException("foreignShare is between 0 and 1.");
        Cge g = copy();
        int f = by.equalsIgnoreCase("productivity") ? -1 : pick(F, by, "factor")[0];
        if (f >= 0 && fMode[f] != 1) throw new IllegalArgumentException("First hold " + F[f] + " in its activities: specific(\"" + F[f] + "\").");
        for (String p : Cols.words(outputs)) {
            String[] kv = p.split("=");
            if (kv.length != 2) throw new IllegalArgumentException("Write targets like \"mine=150 metl=150\".");
            double v = Double.parseDouble(kv[1]);
            if (!(v > -100)) throw new IllegalArgumentException("Output cannot fall by 100% or more.");
            for (int j : pick(A, kv[0], "activity")) { if (f >= 0 && !(va[f][j] > 0)) throw new IllegalArgumentException(A[j] + " uses no " + F[f] + "."); g.aim[j] = 1 + v / 100; g.aimBy[j] = f; g.abroad[j] = f < 0 ? 0 : foreignShare; }
        }
        StringBuilder t = new StringBuilder();
        for (String p : Cols.words(outputs)) t.append(t.length() > 0 ? ", " : "").append(p, 0, p.indexOf('=')).append(' ').append(sg(Double.parseDouble(p.substring(p.indexOf('=') + 1))));
        return g.say("output of " + t + " by " + by);
    }

    /** The targets set with {@link #target}: activity, output (%), by, and needed: the change in productivity or in the capital stock (%) that reaches it. */
    public Table targetTable() {
        solve();
        StringColumn a = StringColumn.create("activity"), b = StringColumn.create("by");
        DoubleColumn o = DoubleColumn.create("output"), n = DoubleColumn.create("needed");
        for (int j = 0; j < A.length; j++) if (!Double.isNaN(aim[j])) { a.append(A[j]); b.append(aimBy[j] < 0 ? "productivity" : F[aimBy[j]]); o.append(100 * (aim[j] - 1)); n.append(100 * (sol.push[j] - 1)); }
        return Cols.nice(Table.create("Output targets, %", a, o, b, n));
    }

    /** Foreign saving (loans and aid that pay for a trade deficit) changed by an amount, in the units of the SAM. */
    public Cge foreignSaving(double amount) { Cge g = copy(); g.fsav += amount; return g.say("foreign saving " + (amount >= 0 ? "+" : "") + Out.f(amount, 1)); }

    /** All prices measured in another unit: real results must not change. For checking. */
    Cge numeraire(double v) { Cge g = copy(); g.numeraire = v; return g; }

    private static String sg(double p) { return (p > 0 ? "+" : "") + Out.f(p, 1) + "%"; }

    // ------------------------------------------------------------------ the model

    private static final class Sol {
        double[] pd, qa, px, pq, pm, pe, qd, qm, qe, qx, qq, y, eh, ls;
        double[][] w, fd, ch;
        double e, cpi, pinv, iadj, gadj, adj, tax, fsav, gsav, grev, duty, walras, profits;
        double[] tm, push;
    }

    private double ces(double[] th, double[] p, double s) {
        double v = 0;
        if (Math.abs(s - 1) < 1e-9) { for (int k = 0; k < p.length; k++) if (th[k] > 0) v += th[k] * Math.log(p[k]); return Math.exp(v); }
        for (int k = 0; k < p.length; k++) if (th[k] > 0) v += th[k] * Math.pow(p[k], 1 - s);
        return Math.pow(v, 1 / (1 - s));
    }

    private int size() { int k = C.length + A.length + 2 + (balanced ? 2 : 0) + (replace.isEmpty() ? 0 : 1); for (int m : fMode) k += m == 1 ? A.length : 1; for (double q : quota) if (!Double.isNaN(q)) k++; for (double q : aim) if (!Double.isNaN(q)) k++; return k; }

    /** Everything that follows from the unknowns x; r receives what is left over in each market. s moves the shock from 0 to 1. */
    private Sol eval(double[] x, double[] r, Cge from, double s) {
        int nc = C.length, na = A.length, nf = F.length, m = H.length, k = 0, z = 0;
        Sol o = new Sol();
        double[] tmS = mix(from.tm, tm, s), teS = mix(from.te, te, s), tqS = mix(from.tq, tq, s), pm$ = mix(from.pwm, pwm, s), pe$ = mix(from.pwe, pwe, s), pr = mix(from.prod, prod, s), sup = mix(from.fs, fs, s);
        o.pd = new double[nc]; o.qa = new double[na];
        for (int i = 0; i < nc; i++) o.pd[i] = Math.exp(x[k++]);
        for (int j = 0; j < na; j++) o.qa[j] = QA0[j] * Math.exp(x[k++]);
        o.w = new double[nf][na];
        for (int f = 0; f < nf; f++) if (fMode[f] == 1) for (int j = 0; j < na; j++) o.w[f][j] = Math.exp(x[k++]); else { double v = Math.exp(x[k++]); Arrays.fill(o.w[f], v); }
        double fsv = from.fsav + s * (fsav - from.fsav);
        if (fixedRate) { o.e = numeraire; o.fsav = fsv + x[k++]; } else { o.e = Math.exp(x[k++]); o.fsav = fsv; }
        if (saveDriven) o.iadj = x[k++]; else { o.iadj = 1; o.adj = x[k++]; }
        o.gadj = 1;
        if (balanced) { o.iadj = Math.exp(x[k++]); o.gadj = Math.exp(x[k++]); }
        if (!replace.isEmpty()) o.tax = x[k++];
        o.tm = tmS;
        double[] qv = new double[nc];
        for (int i = 0; i < nc; i++) if (!Double.isNaN(quota[i])) o.tm[i] = x[k++];
        o.push = fill(na, 1);
        for (int j = 0; j < na; j++) if (!Double.isNaN(aim[j])) { o.push[j] = Math.exp(x[k++]); if (aimBy[j] < 0) pr[j] *= o.push[j]; }
        // prices of goods
        o.pm = new double[nc]; o.pe = new double[nc]; o.px = new double[nc]; double[] pb = new double[nc]; o.pq = new double[nc];
        for (int i = 0; i < nc; i++) {
            o.pm[i] = pm$[i] * o.e * (1 + o.tm[i]);
            pb[i] = Q0[i] > 0 ? ces(new double[]{D0[i] / Q0[i], M0[i] * (1 + tm0[i]) / Q0[i]}, new double[]{o.pd[i], o.pm[i] / (1 + tm0[i])}, sArm[i]) : 1;
            if ("sales".equals(replace)) tqS[i] += Q0[i] > 0 ? o.tax : 0;
            o.pq[i] = 1;
        }
        for (int it = 0; it < 500; it++) {                                                          // buyers' prices, with margins paid in goods
            double[] n = new double[nc]; double g = 0;
            for (int i = 0; i < nc; i++) { n[i] = pb[i] * (1 + tqS[i]); for (int c = 0; c < nc; c++) n[i] += mg[c][i] * o.pq[c]; n[i] /= up[i]; g = Math.max(g, Math.abs(n[i] - o.pq[i])); }
            o.pq = n; if (g < 1e-15) break;
        }
        for (int i = 0; i < nc; i++) {
            o.pe[i] = 1;
            if (E0[i] > 0) { o.pe[i] = pe$[i] * o.e * (1 - teS[i]); for (int c = 0; c < nc; c++) o.pe[i] -= xm[c][i] * o.pq[c]; o.pe[i] *= E0[i] / Eb[i]; if (o.pe[i] <= 0) o.pe[i] = Double.NaN; }
            o.px[i] = X0[i] > 0 ? cet(new double[]{D0[i] / X0[i], Eb[i] / X0[i]}, new double[]{o.pd[i], o.pe[i]}, sCet[i]) : 1;
        }
        // production
        o.fd = new double[nf][na];
        for (int j = 0; j < na; j++) {
            double v = 0, pa = 0, cost = 0;
            for (int f = 0; f < nf; f++) v += va[f][j];
            double[] th = new double[nf], p = new double[nf];
            for (int f = 0; f < nf; f++) { th[f] = v > 0 ? va[f][j] / v : 0; p[f] = o.w[f][j]; }
            double pv = v > 0 ? ces(th, p, sVa[j]) : 0;
            for (int f = 0; f < nf; f++) if (va[f][j] > 0) o.fd[f][j] = va[f][j] * o.qa[j] / QA0[j] / pr[j] * Math.pow(pv / p[f], sVa[j]);
            double mk = 0;
            for (int i = 0; i < nc; i++) { mk += make[j][i]; pa += make[j][i] * o.px[i]; cost += io[i][j] * o.pq[i]; }
            pa *= QA0[j] / mk;
            double t1 = from.taN[j] + s * (taN[j] - from.taN[j]);
            r[nc + j] = (pa * (1 - t1) - cost - v * pv / pr[j]) / QA0[j];
        }
        // sales at home and abroad
        o.qx = new double[nc]; o.qe = new double[nc]; o.qd = new double[nc];
        for (int i = 0; i < nc; i++) {
            for (int j = 0; j < na; j++) o.qx[i] += make[j][i] * o.qa[j] / QA0[j];
            if (X0[i] <= 0) continue;
            o.qd[i] = D0[i] * o.qx[i] / X0[i] * Math.pow(o.pd[i] / o.px[i], sCet[i]);
            o.qe[i] = E0[i] * o.qx[i] / X0[i] * Math.pow(o.pe[i] / o.px[i], sCet[i]);
        }
        // consumer prices and incomes
        double cq = 0, cv = 0;
        for (int i = 0; i < nc; i++) for (int h = 0; h < m; h++) { cq += cons[i][h]; cv += cons[i][h] * o.pq[i]; }
        o.cpi = cv / cq;
        double pi = 0;
        for (int i = 0; i < nc; i++) pi += I[i] * o.pq[i];
        o.pinv = inv0 != 0 ? pi / inv0 : 1;
        double[] yb = new double[m];
        double[] yf = new double[nf];
        double gov = rGov * o.e;
        double rowOut = 0;
        for (int f = 0; f < nf; f++) {
            for (int j = 0; j < na; j++) {
                yf[f] += o.w[f][j] * o.fd[f][j];
                if (abroad[j] > 0 && aimBy[j] == f && !Double.isNaN(aim[j])) { double out = abroad[j] * o.w[f][j] * o.fd[f][j] * Math.max(0, 1 - 1 / o.push[j]); yf[f] -= out; rowOut += out; o.profits += out; }
            }
            yf[f] += rTf[f] * o.e;
            for (int h = 0; h < m; h++) yb[h] += dist[f][h] * yf[f];
            gov += fGov[f] * yf[f]; rowOut += fRow[f] * yf[f];
        }
        for (int h = 0; h < m; h++) yb[h] += gTr[h] * o.cpi + rTr[h] * o.e;
        o.y = yb.clone();
        for (int it = 0; it < 2000; it++) { double[] y = yb.clone(); double g = 0; for (int h = 0; h < m; h++) { for (int l = 0; l < m; l++) y[h] += pay[l][h] * o.y[l]; g = Math.max(g, Math.abs(y[h] - o.y[h])); } o.y = y; if (g < 1e-12 * (1 + Math.abs(y[0]))) break; }
        // spending
        o.eh = new double[m]; o.ch = new double[nc][m];
        double hs = 0, low = 0, top = 0;
        for (int h = 0; h < nh; h++) { low = Math.min(low, sav[h]); top += sav[h]; }
        boolean prop = low >= 0 && top > 0;                                                       // savers adjust in proportion to their saving
        for (int h = 0; h < m; h++) {
            double d = dtax[h] + (h < nh && "income".equals(replace) ? o.tax : 0), sv = sav[h] + (h < nh ? prop ? o.adj * sav[h] : o.adj : 0), tr = 0;
            for (int l = 0; l < m; l++) tr += pay[h][l];
            gov += (d + hGov[h]) * o.y[h]; hs += sv * o.y[h]; rowOut += hRow[h] * o.y[h];
            double c0 = 0; for (int i = 0; i < nc; i++) c0 += cons[i][h];
            o.eh[h] = c0 > 0 ? o.y[h] * (1 - d - hGov[h] - sv - tr - hRow[h]) : 0;
            if (c0 <= 0) { hs += o.y[h] * (1 - d - hGov[h] - sv - tr - hRow[h]); continue; }
            double[][] l = les(h, c0);
            double sub = 0; for (int i = 0; i < nc; i++) sub += l[0][i] * o.pq[i];
            for (int i = 0; i < nc; i++) o.ch[i][h] = l[0][i] + l[1][i] * (o.eh[h] - sub) / o.pq[i];
        }
        // demand for goods; market for home goods
        o.qq = new double[nc]; o.qm = new double[nc];
        double[] use = new double[nc];
        for (int i = 0; i < nc; i++) {
            use[i] = G[i] * o.gadj + I[i] * o.iadj;
            for (int j = 0; j < na; j++) use[i] += io[i][j] * o.qa[j] / QA0[j];
            for (int h = 0; h < m; h++) use[i] += o.ch[i][h];
            for (int c = 0; c < nc; c++) use[i] += xm[i][c] * o.qe[c] + ms[i] * rm[c] * R0[c];
        }
        for (int i = 0; i < nc; i++) o.qq[i] = use[i] / up[i];
        for (int it = 0; it < 500; it++) { double[] n = use.clone(); double g = 0; for (int i = 0; i < nc; i++) { for (int c = 0; c < nc; c++) n[i] += mg[i][c] * o.qq[c]; n[i] /= up[i]; g = Math.max(g, Math.abs(n[i] - o.qq[i]) / (1 + Math.abs(n[i]))); } o.qq = n; if (g < 1e-15) break; }
        double imp = 0, exp = 0;
        for (int i = 0; i < nc; i++) {
            double qd = 0;
            if (Q0[i] > 0) { qd = D0[i] * o.qq[i] / Q0[i] * Math.pow(pb[i] / o.pd[i], sArm[i]); o.qm[i] = M0[i] * o.qq[i] / Q0[i] * Math.pow(pb[i] * (1 + tm0[i]) / o.pm[i], sArm[i]); }
            r[i] = D0[i] > 0 ? (qd - o.qd[i]) / D0[i] : Math.log(o.pd[i]);
            double du = o.tm[i] * pm$[i] * o.e * o.qm[i];
            o.duty += du;
            gov += du + teS[i] * pe$[i] * o.e * o.qe[i] + tqS[i] * pb[i] * o.qq[i];
            imp += pm$[i] * o.qm[i]; exp += pe$[i] * o.qe[i];
            for (int c = 0; c < nc; c++) exp += ms[c] * rm[i] * R0[i] * o.pq[c] / o.e;               // the services earned on goods passing through
        }
        for (int j = 0; j < na; j++) { double pa = 0, mk = 0; for (int i = 0; i < nc; i++) { mk += make[j][i]; pa += make[j][i] * o.px[i]; } gov += (from.taN[j] + s * (taN[j] - from.taN[j])) * pa / mk * o.qa[j]; }
        o.grev = gov;
        double gs = gov - gRow * o.e;
        for (int i = 0; i < nc; i++) gs -= G[i] * o.gadj * o.pq[i];
        for (int h = 0; h < m; h++) gs -= gTr[h] * o.cpi;
        o.gsav = gs;
        // other markets
        z = nc + na;
        o.ls = new double[nf];
        for (int f = 0; f < nf; f++) {
            double q = 0; for (int j = 0; j < na; j++) q += o.fd[f][j];
            o.ls[f] = q;
            switch (fMode[f]) {
                case 1 -> { for (int j = 0; j < na; j++) r[z++] = va[f][j] > 0 ? o.fd[f][j] / va[f][j] / (aimBy[j] == f && !Double.isNaN(aim[j]) ? o.push[j] : 1) - sup[f] : x[z - 1]; }
                case 2 -> r[z++] = o.w[f][0] / o.cpi - 1;
                case 3 -> r[z++] = o.w[f][0] / o.pinv - 1;
                default -> r[z++] = q / FS[f] - sup[f];
            }
        }
        double in = 0;
        for (double v : rTf) in += v; for (double v : rTr) in += v;
        double gdp = 0; for (double v : FS) gdp += v;
        r[z++] = (imp + gRow + rowOut / o.e - exp - rGov - in - o.fsav) / gdp;
        r[z++] = o.cpi - numeraire;
        if (balanced) {
            double g0 = 0, g1 = 0, c0 = 0, c1 = 0;
            for (int i = 0; i < nc; i++) { g0 += G[i]; g1 += G[i] * o.gadj * o.pq[i]; for (int h = 0; h < m; h++) { c0 += cons[i][h]; c1 += o.ch[i][h] * o.pq[i]; } }
            r[z++] = o.iadj * pi / c1 - inv0 / c0; r[z++] = g1 / c1 - g0 / c0;
        }
        if (!replace.isEmpty()) r[z++] = (o.gsav / o.cpi - gsav0) / gdp;
        for (int i = 0; i < nc; i++) if (!Double.isNaN(quota[i])) r[z++] = (o.qm[i] + R0[i]) / (M0[i] + R0[i]) - (1 + s * (quota[i] - 1));
        for (int j = 0; j < na; j++) if (!Double.isNaN(aim[j])) r[z++] = Math.log(o.qa[j] / QA0[j]) - s * Math.log(aim[j]);
        o.walras = (hs + o.gsav + o.e * o.fsav - o.iadj * pi) / gdp;
        return o;
    }

    private double cet(double[] th, double[] p, double w) { double v = 0; for (int k = 0; k < p.length; k++) if (th[k] > 0) v += th[k] * Math.pow(p[k], 1 + w); return Math.pow(v, 1 / (1 + w)); }
    private static double[] mix(double[] a, double[] b, double s) { double[] r = new double[a.length]; for (int i = 0; i < r.length; i++) r[i] = a[i] + s * (b[i] - a[i]); return r; }

    /** Subsistence quantities and marginal budget shares of a household. */
    private double[][] les(int h, double c0) {
        int nc = C.length;
        double[] g = new double[nc], b = new double[nc];
        double s = 0;
        for (int i = 0; i < nc; i++) s += eta[i] * cons[i][h] / c0;
        for (int i = 0; i < nc; i++) { b[i] = eta[i] / s * cons[i][h] / c0; if (frisch != 0) g[i] = cons[i][h] + b[i] * c0 / frisch; }
        return new double[][]{g, b};
    }

    private Cge start() { Cge g = copy(); g.tm = tm0.clone(); g.te = te0.clone(); g.tq = tq0.clone(); g.taN = ta.clone(); g.pwm = fill(C.length, 1); g.pwe = fill(C.length, 1); g.prod = fill(A.length, 1); g.fs = fill(F.length, 1); g.quota = fill(C.length, Double.NaN); g.aim = fill(A.length, Double.NaN); g.abroad = new double[A.length]; g.fsav = fsav0; return g; }

    private void solve() {
        if (sol != null) return;
        Cge b = start();
        int n = size();
        double[] x = new double[n], r = new double[n];
        int k = C.length + A.length;
        for (int m : fMode) k += m == 1 ? A.length : 1;
        k += 1;
        if (saveDriven) x[k] = 1;
        k += (replace.isEmpty() ? 1 : 2) + (balanced ? 2 : 0);
        for (int i = 0; i < C.length; i++) if (!Double.isNaN(quota[i])) x[k++] = tm0[i];
        base = eval(x, r, b, 0);
        if (numeraire != 1) { double l = Math.log(numeraire); for (int i = 0; i < C.length; i++) if (D0[i] > 0) x[i] = l; int q = C.length + A.length; for (int m : fMode) for (int j = 0; j < (m == 1 ? A.length : 1); j++) x[q++] = l; if (!fixedRate) x[q] = l; }
        double done = 0, step = 1;
        while (done < 1) {
            double[] y = newton(x.clone(), b, Math.min(1, done + step));
            if (y != null) { x = y; done = Math.min(1, done + step); step *= 1.5; }
            else { step /= 2; if (step < 1e-3) throw new IllegalStateException("The model has no solution for this change: " + what + ". Try a smaller one, or other elasticities."); }
        }
        sol = eval(x, r, b, 1);
        if (Math.abs(sol.walras) > 1e-7) throw new IllegalStateException("Saving and investment do not match (" + sol.walras + " of GDP). Check the SAM and the roles of its accounts.");
    }

    private double[] newton(double[] x, Cge b, double s) {
        int n = x.length;
        double[] r = new double[n], q = new double[n];
        eval(x, r, b, s);
        double f = norm(r);
        for (int it = 0; it < 60; it++) {
            if (!(f < 1e300)) return null;
            if (f < 1e-11) return x;
            double[][] J = new double[n][n];
            for (int j = 0; j < n; j++) { double h = 1e-6, o = x[j]; x[j] = o + h; eval(x, q, b, s); double[] u = q.clone(); x[j] = o - h; eval(x, q, b, s); x[j] = o; for (int i = 0; i < n; i++) J[i][j] = (u[i] - q[i]) / (2 * h); }
            double[] d;
            try { d = new LUDecomposition(new Array2DRowRealMatrix(J, false), 1e-14).getSolver().solve(new ArrayRealVector(r, false)).toArray(); } catch (SingularMatrixException e) { return null; }
            double big = 0; for (double v : d) big = Math.max(big, Math.abs(v));
            double a = Math.min(1, 1.5 / big);
            double[] y = null; double g = Double.NaN;
            for (int t = 0; t < 25; t++, a /= 2) { y = new double[n]; for (int i = 0; i < n; i++) y[i] = x[i] - a * d[i]; eval(y, q, b, s); g = norm(q); if (g < f) break; }
            if (!(g < f)) return f < 1e-9 ? x : null;
            x = y; r = q.clone(); f = g;
        }
        return f < 1e-9 ? x : null;
    }

    private static double norm(double[] r) { double m = 0; for (double v : r) { if (Double.isNaN(v)) return Double.POSITIVE_INFINITY; m = Math.max(m, Math.abs(v)); } return m; }

    // ------------------------------------------------------------------ results

    /**
     * One number: change in %, of real_gdp, consumption (real, households), investment, government, exports, imports (volumes), exchange_rate, tariff_revenue,
     * revenue; welfare is the equivalent variation in % of household consumption and welfare_value the same in the units of the SAM;
     * profits_abroad is what {@link #target} sends abroad, in % of base GDP.
     */
    public double get(String what) {
        solve();
        Sol o = sol;
        double c0 = 0, c1 = 0, e0 = 0, e1 = 0, m0 = 0, m1 = 0, g = 0;
        for (int i = 0; i < C.length; i++) { for (int h = 0; h < H.length; h++) { c0 += cons[i][h]; c1 += o.ch[i][h]; } double thru = R0[i] * (1 + rm[i]); e0 += E0[i] + thru; e1 += o.qe[i] + thru; m0 += M0[i] + R0[i]; m1 += o.qm[i] + R0[i]; g += G[i]; }
        double ev = 0; for (int h = 0; h < nh; h++) ev += ev(h);
        return switch (what) {
            case "real_gdp" -> 100 * ((c1 + g * o.gadj + inv0 * o.iadj + e1 - m1) / (c0 + g + inv0 + e0 - m0) - 1);
            case "consumption" -> 100 * (c1 / c0 - 1); case "investment" -> 100 * (o.iadj - 1); case "government" -> 100 * (o.gadj - 1);
            case "exports" -> 100 * (e1 / e0 - 1); case "imports" -> 100 * (m1 / m0 - 1);
            case "exchange_rate" -> 100 * (o.e / o.cpi - 1); case "tariff_revenue" -> base.duty == 0 ? Double.NaN : 100 * (o.duty / o.cpi / base.duty - 1);
            case "revenue" -> 100 * (o.grev / o.cpi / base.grev - 1); case "welfare" -> 100 * ev / c0; case "welfare_value" -> ev; case "walras" -> o.walras; case "profits_abroad" -> 100 * o.profits / o.cpi / (c0 + g + inv0 + e0 - m0);
            default -> throw new IllegalArgumentException("No \"" + what + "\". Choose from: real_gdp consumption investment government exports imports exchange_rate tariff_revenue revenue welfare welfare_value profits_abroad.");
        };
    }

    /** Equivalent variation of a household: the money that would have changed its welfare as much, at base prices. */
    private double ev(int h) {
        double c0 = 0; for (int i = 0; i < C.length; i++) c0 += cons[i][h];
        if (c0 <= 0) return 0;
        double[][] l = les(h, c0);
        double s1 = 0, s0 = 0, d = 0;
        for (int i = 0; i < C.length; i++) { double p = sol.pq[i]; s1 += l[0][i] * p; s0 += l[0][i]; d += l[1][i] * Math.log(p); }
        return (sol.eh[h] - s1) / Math.exp(d) + s0 - c0;
    }

    private static double pc(double a, double b) { return b == 0 ? Double.NaN : 100 * (a / b - 1); }

    /** One row per good, changes in %: output, exports, imports, home_sales, price (paid by buyers), and the tariff now, %. */
    public Table sectorTable() {
        solve();
        int n = C.length;
        double[][] v = new double[6][n];
        for (int i = 0; i < n; i++) { v[0][i] = pc(sol.qx[i], X0[i]); v[1][i] = pc(sol.qe[i] + R0[i] * (1 + rm[i]), E0[i] + R0[i] * (1 + rm[i])); v[2][i] = pc(sol.qm[i] + R0[i], M0[i] + R0[i]); v[3][i] = pc(sol.qd[i], D0[i]); v[4][i] = pc(sol.pq[i] / sol.cpi, 1); v[5][i] = 100 * sol.tm[i]; }
        Table t = Table.create("Changes by good, %", StringColumn.create("good", C));
        String[] h = {"output", "exports", "imports", "home_sales", "price", "tariff"};
        for (int k = 0; k < 6; k++) t.addColumns(DoubleColumn.create(h[k], v[k]));
        return Cols.nice(t);
    }

    /** One row per activity, changes in %: output and value_added (volumes). Activities can make several goods, as when mines make metals. */
    public Table activityTable() {
        solve();
        double[] a = new double[A.length], b = new double[A.length];
        for (int j = 0; j < a.length; j++) { a[j] = pc(sol.qa[j], QA0[j]); double v0 = 0, v1 = 0; for (int f = 0; f < F.length; f++) { v0 += va[f][j]; v1 += sol.fd[f][j]; } b[j] = pc(v1, v0); }
        return Cols.nice(Table.create("Activities, %", StringColumn.create("activity", A), DoubleColumn.create("output", a), DoubleColumn.create("factors_used", b)));
    }

    /**
     * The policy year by year (a recursive dynamic model). Investment builds the stock of capital, workers and productivity grow at given
     * yearly rates in %, and the economy with the policy is compared with the same economy without it. Capital wears out by 5% a year
     * and earns 10% after that in the base year. Uses {@link #balanced()} unless investment follows saving. Columns: year, gdp, capital and
     * consumption (index, base 100, without the policy), and gdp_change, consumption_change, capital_change, welfare_change in %.
     */
    public Table path(String capital, int years, double workersGrowth, double productivityGrowth) {
        int[] k = pick(F, capital, "factor");
        Cge pol = saveDriven || balanced ? this : balanced(), ref = pol.start();
        ref.fMode = fMode.clone();
        double k0 = 0;
        for (int f : k) k0 += FS[f] / 0.15;
        if (k0 <= 0) throw new IllegalArgumentException("No capital income.");
        double ka = k0, kb = k0;
        double[][] v = new double[8][years + 1];
        for (int y = 0; y <= years; y++) {
            Cge a = pol.at(k, ka / k0, Math.pow(1 + workersGrowth / 100, y), Math.pow(1 + productivityGrowth / 100, y)), b = ref.at(k, kb / k0, Math.pow(1 + workersGrowth / 100, y), Math.pow(1 + productivityGrowth / 100, y));
            double[] g = {1 + a.get("real_gdp") / 100, 1 + b.get("real_gdp") / 100, 1 + a.get("consumption") / 100, 1 + b.get("consumption") / 100, 1 + a.get("welfare") / 100, 1 + b.get("welfare") / 100};
            v[0][y] = y; v[1][y] = 100 * g[1]; v[2][y] = 100 * kb / k0; v[3][y] = 100 * g[3]; v[4][y] = 100 * (g[0] / g[1] - 1); v[5][y] = 100 * (g[2] / g[3] - 1); v[6][y] = 100 * (ka / kb - 1); v[7][y] = 100 * (g[4] / g[5] - 1);
            ka = 0.95 * ka + inv0 * a.sol.iadj; kb = 0.95 * kb + inv0 * b.sol.iadj;
        }
        String[] h = {"year", "gdp", "capital", "consumption", "gdp_change", "consumption_change", "capital_change", "welfare_change"};
        Table t = Table.create("Year by year: " + what);
        for (int i = 0; i < h.length; i++) t.addColumns(DoubleColumn.create(h[i], v[i]));
        return Cols.nice(t);
    }

    private Cge at(int[] cap, double kap, double work, double tfp) {
        Cge g = copy();
        Set<Integer> c = new HashSet<>(); for (int f : cap) c.add(f);
        for (int f = 0; f < F.length; f++) g.fs[f] *= c.contains(f) ? kap : work;
        for (int j = 0; j < A.length; j++) g.prod[j] *= tfp;
        g.fsav *= work * tfp;
        return g;
    }

    /** One row per factor, changes in %: its real return (average over activities) and the quantity used. */
    public Table factorTable() {
        solve();
        double[] a = new double[F.length], q = new double[F.length];
        for (int f = 0; f < F.length; f++) { double y = 0; for (int j = 0; j < A.length; j++) y += sol.w[f][j] * sol.fd[f][j]; a[f] = pc(y / sol.ls[f] / sol.cpi, 1); q[f] = pc(sol.ls[f], FS[f]); }
        return Cols.nice(Table.create("Factors, %", StringColumn.create("factor", F), DoubleColumn.create("return", a), DoubleColumn.create("used", q)));
    }

    /** One row per household: real income (%), welfare (equivalent variation, value) and welfare_pct (% of its consumption). */
    public Table householdTable() {
        solve();
        double[] a = new double[nh], b = new double[nh], c = new double[nh];
        for (int h = 0; h < nh; h++) { double c0 = 0; for (int i = 0; i < C.length; i++) c0 += cons[i][h]; a[h] = pc(sol.y[h] / sol.cpi, Y0[h]); b[h] = ev(h); c[h] = 100 * b[h] / c0; }
        return Cols.nice(Table.create("Households", StringColumn.create("household", Arrays.copyOf(H, nh)), DoubleColumn.create("income", a), DoubleColumn.create("welfare", b), DoubleColumn.create("welfare_pct", c)));
    }

    /** Checks that the model repeats the SAM, that every market clears in it, and that only relative prices matter. */
    public boolean check() {
        Cge b = start();
        double[] x = new double[b.size()], r = new double[x.length];
        int k = C.length + A.length;
        for (int m : fMode) k += m == 1 ? A.length : 1;
        if (saveDriven) x[k + 1] = 1;
        Sol s = b.eval(x, r, b, 0);
        double gap = Math.max(norm(r), Math.abs(s.walras));
        Cge one = b.copy(), two = b.numeraire(2);
        one.tm = Arrays.stream(tm0).map(v -> v / 2).toArray(); two.tm = one.tm.clone();
        double d = fixedRate ? 0 : Math.abs(one.get("welfare") - two.get("welfare"));
        boolean ok = gap < 1e-8 && d < 1e-6;
        System.out.println("Base year repeated: largest gap " + String.format(Locale.US, "%.1e", gap) + ". Doubling all prices changes nothing real: difference " + String.format(Locale.US, "%.1e", d) + ". " + (ok ? "The model is consistent." : "The model is NOT consistent."));
        return ok;
    }

    /** The base year by good, %: share of output, exports and imports, the share of output exported, the share of home use imported, and the tariff. */
    public Table structureTable() {
        int n = C.length;
        double x = 0, e = 0, m = 0;
        for (int i = 0; i < n; i++) { x += X0[i]; e += E0[i] + R0[i] * (1 + rm[i]); m += M0[i] + R0[i]; }
        double[][] v = new double[6][n];
        for (int i = 0; i < n; i++) { v[0][i] = 100 * X0[i] / x; v[1][i] = 100 * (E0[i] + R0[i] * (1 + rm[i])) / e; v[2][i] = 100 * (M0[i] + R0[i]) / m; v[3][i] = X0[i] > 0 ? 100 * Eb[i] / X0[i] : Double.NaN; v[4][i] = Q0[i] > 0 ? 100 * M0[i] * (1 + tm0[i]) / Q0[i] : Double.NaN; v[5][i] = 100 * tm0[i]; }
        Table t = Table.create("The base year by good, %", StringColumn.create("good", C));
        String[] h = {"output", "exports", "imports", "exported", "imported", "tariff"};
        for (int k = 0; k < 6; k++) t.addColumns(DoubleColumn.create(h[k], v[k]));
        return Cols.nice(t);
    }

    /** Where households' income comes from, %: one column per factor, then enterprises and transfers (with abroad). */
    public Table incomeTable() {
        Table t = Table.create("Income of households, %", StringColumn.create("household", Arrays.copyOf(H, nh)));
        double[] rest = fill(nh, 100), ent = new double[nh];
        for (int f = 0; f < F.length; f++) { double[] v = new double[nh]; for (int h = 0; h < nh; h++) { v[h] = 100 * dist[f][h] * (FS[f] + rTf[f]) / Y0[h]; rest[h] -= v[h]; } t.addColumns(DoubleColumn.create(F[f], v)); }
        if (H.length > nh) { for (int h = 0; h < nh; h++) { for (int k = nh; k < H.length; k++) ent[h] += 100 * pay[k][h] * Y0[k] / Y0[h]; rest[h] -= ent[h]; } t.addColumns(DoubleColumn.create("enterprises", ent)); }
        t.addColumns(DoubleColumn.create("transfers", rest));
        return Cols.nice(t);
    }

    // for CgePaper
    double[] totals() { double c = 0, g = 0, e = 0, m = 0; for (int i = 0; i < C.length; i++) { e += E0[i] + R0[i] * (1 + rm[i]); m += M0[i] + R0[i]; g += G[i]; for (int h = 0; h < H.length; h++) c += cons[i][h]; } return new double[]{c, inv0, g, e, m, c + inv0 + g + e - m}; }
    int[] sizes() { return new int[]{A.length, C.length, F.length, nh}; }
    String closureText() { return closure; }
    double[][] elasticities() { return new double[][]{range(sArm), range(sCet), range(sVa)}; }
    private static double[] range(double[] v) { return new double[]{Arrays.stream(v).min().orElse(0), Arrays.stream(v).max().orElse(0)}; }
    boolean cobbDouglas() { return frisch == 0; }

    /** Prints the economy of the base year: structure by good, tariffs and the main totals. */
    public void describe() {
        double x = 0, e = 0, m = 0, gdp = 0, c = 0, g = 0, tx = 0;
        for (int i = 0; i < C.length; i++) { x += X0[i]; e += E0[i] + R0[i] * (1 + rm[i]); m += M0[i] + R0[i]; g += G[i]; for (int h = 0; h < H.length; h++) c += cons[i][h]; }
        gdp = c + g + inv0 + e - m;
        String[][] r = new String[C.length][];
        for (int i = 0; i < C.length; i++) r[i] = new String[]{C[i], Out.f(100 * X0[i] / x, 1), Out.f(100 * (E0[i] + R0[i] * (1 + rm[i])) / e, 1), Out.f(100 * (M0[i] + R0[i]) / m, 1), X0[i] > 0 ? Out.f(100 * Eb[i] / X0[i], 1) : "", Q0[i] > 0 ? Out.f(100 * M0[i] * (1 + tm0[i]) / Q0[i], 1) : "", Out.f(100 * tm0[i], 1)};
        StringBuilder o = new StringBuilder(Out.title("CGE model: the base year")).append('\n').append(Out.kv("GDP", Exports.big(gdp), "consumption", Out.f(100 * c / gdp, 1) + "% of GDP")).append('\n').append(Out.kv("investment", Out.f(100 * inv0 / gdp, 1) + "% of GDP", "government", Out.f(100 * g / gdp, 1) + "% of GDP")).append('\n')
                .append(Out.kv("exports", Out.f(100 * e / gdp, 1) + "% of GDP", "imports", Out.f(100 * m / gdp, 1) + "% of GDP")).append('\n').append(Out.kv("factors", String.join(" ", F), "households", String.join(" ", Arrays.copyOf(H, nh)))).append('\n').append(Out.section("Shares, %")).append('\n');
        o.append(Out.block(new String[]{"good", "of output", "of exports", "of imports", "exported", "imported", "tariff"}, r, new boolean[]{false, true, true, true, true, true, true}, 2)).append('\n').append(Out.reading("Exported is the share of a good's output sold abroad, imported the share of home use that comes from abroad."));
        Out.print(o);
    }

    /** Prints the effects on the economy, by good, factor and household. */
    public void summary() {
        solve();
        StringBuilder o = new StringBuilder(Out.title("CGE model: effects of a policy change")).append('\n').append(Out.kv("change", what)).append('\n').append(Out.kv("closure", closure.isEmpty() ? "full employment, fixed investment" : closure)).append('\n').append(Out.section("Economy, change in %")).append('\n');
        String[][] k = {{"real GDP", "real_gdp"}, {"household consumption", "consumption"}, {"investment", "investment"}, {"government spending", "government"}, {"exports, volume", "exports"}, {"imports, volume", "imports"}, {"real exchange rate", "exchange_rate"}, {"tariff revenue", "tariff_revenue"}, {"government revenue", "revenue"}, {"welfare, % of consumption", "welfare"}};
        String[][] r = new String[k.length][];
        for (int i = 0; i < k.length; i++) r[i] = new String[]{k[i][0], two(get(k[i][1]))};
        o.append(Out.block(new String[]{"", "%"}, r, new boolean[]{false, true}, 2)).append('\n').append(Out.section("By good, change in %")).append('\n').append(show(sectorTable(), new String[]{"good", "output", "exports", "imports", "home sales", "price", "tariff now"})).append('\n');
        o.append(Out.section("By factor, change in %")).append('\n').append(show(factorTable(), new String[]{"factor", "real return", "quantity"})).append('\n').append(Out.section("By household")).append('\n').append(show(householdTable(), new String[]{"household", "real income, %", "welfare, value", "welfare, %"})).append('\n');
        if (!replace.isEmpty()) o.append(Out.reading("The " + replace + " tax changes by " + two(100 * sol.tax) + " points to keep the government's saving.")).append('\n');
        for (int i = 0; i < C.length; i++) if (!Double.isNaN(quota[i])) o.append(Out.reading("The limit on imports of " + C[i] + " works like a tariff of " + two(100 * sol.tm[i]) + "%.")).append('\n');
        o.append(Out.reading("Welfare is the equivalent variation: the money that would have done the same at base prices. A rise of the real exchange rate is a depreciation."));
        Out.print(o);
    }

    private static String two(double v) { return Double.isNaN(v) ? "" : Out.f(Math.abs(v) < 0.005 ? 0 : v, 2); }
    private static String show(Table t, String[] head) {
        String[][] r = new String[t.rowCount()][t.columnCount()];
        boolean[] right = new boolean[t.columnCount()];
        for (int c = 0; c < t.columnCount(); c++) { right[c] = c > 0; String[] s = c == 0 ? Cols.text(t, t.columnNames().get(0)) : null; double[] v = c == 0 ? null : Cols.num(t, t.columnNames().get(c)); for (int i = 0; i < r.length; i++) r[i][c] = c == 0 ? s[i] : two(v[i]); }
        return Out.block(head, r, right, 2);
    }

    /** Prints output by activity: not the same as output by good when activities make several goods. */
    public void activities() { Out.print(Out.title("Changes by activity, %") + "\n" + show(activityTable(), new String[]{"activity", "output", "factors used"})); }

    /** Prints the table by household. */
    public void households() { Out.print(Out.title("Effects on households") + "\n" + show(householdTable(), new String[]{"household", "real income, %", "welfare, value", "welfare, %"})); }

    /** Prints the table by good. */
    public void sectors() { Out.print(Out.title("Changes by good, %") + "\n" + show(sectorTable(), new String[]{"good", "output", "exports", "imports", "home sales", "price", "tariff now"})); }

    /** Draws the change in output by good. */
    public void plot() { plot("output"); }

    /** Draws a column of {@link #sectorTable()} by good. */
    public void plot(String column) { Charts.bars(what + ": " + column.replace('_', ' '), "Change, %", C, Cols.num(sectorTable(), column), 15); }

    @Override public String toString() { return "CGE model, " + C.length + " goods, " + F.length + " factors, " + nh + " households: " + what; }
}
