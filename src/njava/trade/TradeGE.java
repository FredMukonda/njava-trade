package njava.trade;

import njava.Out;
import njava.Plot;
import org.knowm.xchart.XYChart;
import org.knowm.xchart.style.Styler;
import tech.tablesaw.api.*;

import java.util.*;

/**
 * General equilibrium effects of a change in trade costs in the structural gravity model (Anderson, Larch and Yotov's GEPPML):
 * trade, factory-gate prices, consumer prices and real GDP of every country when borders, agreements or costs change.
 *
 * <pre>
 *   GravityFit m = g.years(2006).ppml("ln(DIST) CNTG border", "exporter importer");
 *   TradeGE r = m.baseline().sigma(7).reference("DEU").scenario("border=0");
 *   r.summary();   r.plot();
 * </pre>
 *
 * A <b>scenario</b> sets a column of the data to a new value, everywhere or for some countries: "border=0",
 * "RTA=0 within CAN USA MEX" (all pairs of these countries), "RTA=1 from ZMB to KEN EGY" (one direction), "TARIFF*0.5".
 * "cost=-10 within ZMB TZA" cuts trade costs themselves by 10%. Several changes are separated by semicolons.
 * Trade must include each country's trade with itself.
 */
public final class TradeGE {
    private final GravityFit fit;
    private final Gravity g;
    private final int[] at;                         // rows of the data in the baseline year
    private final String[] c;                       // countries
    private final double[][] X, bar;                // trade; log trade costs that no scenario changes (NaN: pair not in the data)
    private final double[] Y, E;
    private final Map<Integer, int[]> cell = new HashMap<>();
    private double sigma = 7, tol = 0;          // tol 0: solve the market-clearing equations; else the published loop
    private int ref;
    private int second;                             // pairs whose costs were predicted

    // results
    private String what;
    private double[] dXc, dXf, dP, dImrF, dG;
    private double[][] XF;
    private int rounds;

    private TradeGE(GravityFit f, int[] at, String[] c) {
        fit = f; g = f.g; this.at = at; this.c = c;
        int n = c.length;
        X = new double[n][n]; bar = new double[n][n]; Y = new double[n]; E = new double[n];
        for (double[] r : bar) Arrays.fill(r, Double.NaN);
    }

    static TradeGE of(GravityFit f, Integer year, String terms) {
        if (!f.method.equals("PPML")) throw new IllegalArgumentException("General equilibrium needs a PPML model: its fixed effects add up to each country's output and spending.");
        Set<String> fx = new HashSet<>(List.of(f.effects.toLowerCase(Locale.ROOT).split("[\\s,;]+")));
        boolean panel = year != null;
        Gravity g = f.g;
        if (!panel && !(fx.contains("exporter") && fx.contains("importer")) && !(fx.contains("exporter-year") && fx.contains("importer-year")))
            throw new IllegalArgumentException("Estimate the model with exporter and importer effects first.");
        if (panel && !(fx.contains("exporter-year") && fx.contains("importer-year") && fx.contains("pair")))
            throw new IllegalArgumentException("baseline(year, terms) needs a panel model with the effects \"exporter-year importer-year pair\".");
        int[] at = java.util.stream.IntStream.range(0, g.from.length).filter(i -> !panel || g.year[i] == year).toArray();
        if (at.length == 0) throw new IllegalArgumentException("The model has no data for " + year + ".");
        TreeSet<String> all = new TreeSet<>(), own = new TreeSet<>();
        for (int i : at) { all.add(g.from[i]); all.add(g.to[i]); if (g.from[i].equals(g.to[i]) && g.trade[i] > 0) own.add(g.from[i]); }
        if (own.size() < all.size()) {
            TreeSet<String> miss = new TreeSet<>(all);
            miss.removeAll(own);
            throw new IllegalArgumentException("General equilibrium needs each country's trade with itself. Missing for: " + String.join(" ", miss) + ". Do not use international(), and see domestic(...) to add it from output.");
        }
        String[] c = all.toArray(new String[0]);
        Map<String, Integer> ix = new HashMap<>();
        for (int i = 0; i < c.length; i++) ix.put(c[i], i);
        GravityFit m = !panel ? f : new GravityFit(g, "PPML", f.spec, f.effects.replaceAll("(?i)\\bpair\\b", "tradecost"), f.cluster);
        TradeGE r = new TradeGE(m, at, c);
        for (int i : at) {
            int a = ix.get(g.from[i]), b = ix.get(g.to[i]);
            r.X[a][b] = Double.isNaN(g.trade[i]) ? 0 : g.trade[i];
            r.bar[a][b] = 0;
            r.cell.put(i, new int[]{a, b});
        }
        if (panel) r.costsFromPairs(terms); else r.otherEffects();
        for (int i = 0; i < c.length; i++) for (int j = 0; j < c.length; j++) { r.Y[i] += r.X[i][j]; r.E[j] += r.X[i][j]; }
        for (int i = 0; i < c.length; i++) if (r.Y[i] > r.Y[r.ref]) r.ref = i;
        return r;
    }

    /** In a model of one year, fixed effects beyond exporter and importer (own trade of each country, groups) are trade costs too. */
    private void otherEffects() {
        String[] fx = Cols.words(fit.effects);
        Set<String> size = Set.of("exporter", "importer", "exporter-year", "importer-year", "year");
        if (Arrays.stream(fx).allMatch(k -> size.contains(k.toLowerCase(Locale.ROOT)))) return;
        double[] d = new double[fit.n];
        for (int i = 0; i < d.length; i++) d[i] = fit.eta[i] - fit.xb[i];
        double[][] a = fit.fe.effects(d);
        for (int[] ij : cell.values()) bar[ij[0]][ij[1]] = Double.NaN;
        for (int i = 0; i < fit.n; i++) {
            double v = 0;
            for (int p = 0; p < fx.length; p++) if (!size.contains(fx[p].toLowerCase(Locale.ROOT))) v += a[p][fit.fe.id[p][i]];
            int[] ij = cell.get(fit.rows[i]);
            bar[ij[0]][ij[1]] = v;
        }
    }

    /** Trade costs from the pair effects; second stage for the pairs without one. */
    private void costsFromPairs(String terms) {
        String[] fx = Cols.words(fit.effects);
        int p = Arrays.asList(fx).indexOf("tradecost");
        double[] d = new double[fit.n];
        for (int i = 0; i < d.length; i++) d[i] = fit.eta[i] - fit.xb[i];
        double[] a = fit.fe.effects(d)[p];
        Map<String, Double> gamma = new HashMap<>();
        double own = Double.NaN;
        for (int i = 0; i < fit.n; i++) {
            int r = fit.rows[i];
            double v = a[fit.fe.id[p][i]];
            if (g.from[r].equals(g.to[r])) own = v; else gamma.put(key(g.from[r], g.to[r]), v);
        }
        double[] tc = new double[g.from.length];
        boolean gaps = false;
        for (int i : at) {
            boolean d0 = g.from[i].equals(g.to[i]);
            Double v = gamma.get(key(g.from[i], g.to[i]));
            tc[i] = v == null || d0 ? Double.NaN : Math.exp(v - own);
            int[] ij = cell.get(i);
            bar[ij[0]][ij[1]] = d0 ? 0 : v == null ? Double.NaN : v - own;
            if (!d0 && v == null) { gaps = true; second++; }
        }
        if (!gaps || terms == null || terms.isBlank()) return;
        int y0 = g.year[at[0]];
        for (int i = 0; i < tc.length; i++) if (g.year[i] != y0) tc[i] = Double.NaN;
        Gravity h = Gravity.of(g.with("cost_from_pairs", tc).table(), g.ex, g.im, g.yr, "cost_from_pairs");
        GravityFit s = h.ppml(terms, "exporter importer");
        // predict: terms times coefficients plus the country effects
        double[] e = new double[s.n];
        for (int i = 0; i < e.length; i++) e[i] = s.eta[i] - s.xb[i];
        double[][] ce = s.fe.effects(e);
        Map<String, Double> o = new HashMap<>(), m = new HashMap<>();
        for (int i = 0; i < s.n; i++) { o.put(g.from[s.rows[i]], ce[0][s.fe.id[0][i]]); m.put(g.to[s.rows[i]], ce[1][s.fe.id[1][i]]); }
        double[] x = index(s, null);
        for (int i : at) {
            int[] ij = cell.get(i);
            if (Double.isNaN(bar[ij[0]][ij[1]])) bar[ij[0]][ij[1]] = x[i] + o.getOrDefault(g.from[i], Double.NaN) + m.getOrDefault(g.to[i], Double.NaN);
        }
    }

    private static String key(String a, String b) { return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a; }

    /** Terms times coefficients for every row of the data. */
    private static double[] index(GravityFit f, Map<String, double[]> change) {
        double[] v = new double[f.g.from.length];
        for (Gravity.Term t : f.terms) {
            double b = f.coef(t.name());
            double[] x = t.values(f.g, change);
            for (int i = 0; i < v.length; i++) v[i] += b * x[i];
        }
        return v;
    }

    /** The elasticity of substitution between countries' goods (7 unless set; estimates usually lie between 2 and 12). */
    public TradeGE sigma(double s) { if (!(s > 1)) throw new IllegalArgumentException("sigma must be above 1."); sigma = s; return this; }

    /** The country whose consumer prices are held still, against which prices are measured (the largest unless set). */
    public TradeGE reference(String iso) { ref = find(iso); return this; }

    /**
     * Repeats the published Stata procedure (estimate, update prices, estimate again) with its stopping rule of 0.01, to compare
     * with results in print. Without it the package solves the market-clearing equations of the same model to full precision.
     * The two are close, but not equal: the published loop stops early and lets world spending drift a little from world output.
     */
    public TradeGE asPublished() { tol = 0.01; return this; }

    private int find(String iso) {
        for (int i = 0; i < c.length; i++) if (c[i].equalsIgnoreCase(iso.strip())) return i;
        throw new IllegalArgumentException("There is no country " + iso + " in the model. It has: " + String.join(" ", c) + ".");
    }

    // ------------------------------------------------------------------ the scenario

    /** Solves the model for a scenario; see the class description for how to write one. */
    public TradeGE scenario(String changes) {
        what = changes.strip();
        int n = c.length;
        Map<String, double[]> col = new HashMap<>();
        double[][] cost = new double[n][n];
        for (String part : changes.split(";")) {
            var m = java.util.regex.Pattern.compile("(?i)\\s*([A-Za-z_][\\w.]*)\\s*([=*])\\s*(-?[0-9.]+)%?\\s*(?:(within|between)\\s+(.+)|(?:from\\s+(.+?))?\\s*(?:to\\s+(.+))?)\\s*").matcher(part);
            if (!m.matches()) throw new IllegalArgumentException("I cannot read the scenario \"" + part.strip() + "\". Write it like \"RTA=1 within ZMB KEN\", \"border=0\", \"TARIFF*0.5 from CHN to ZMB\" or \"cost=-10 within ZMB TZA\".");
            Set<String> a = list(m.group(4) != null ? m.group(5) : m.group(6)), b = list(m.group(4) != null ? m.group(5) : m.group(7));
            String name = m.group(1);
            double v = Double.parseDouble(m.group(3));
            boolean mult = m.group(2).equals("*"), isCost = name.equalsIgnoreCase("cost");
            if (isCost && (mult || v <= -100)) throw new IllegalArgumentException("Write a change of costs in percent, above -100: \"cost=-10\".");
            double[] x = null;
            if (!isCost) {
                boolean used = false;
                for (Gravity.Term t : fit.terms) for (String f : t.factors()) if (f.toLowerCase(Locale.ROOT).replaceAll("^(ln|log|sq)\\(|\\)$|1\\+|\\+1", "").equals(name.toLowerCase(Locale.ROOT))) used = true;
                if (!used) throw new IllegalArgumentException("The model has no \"" + name + "\". A scenario can change: " + String.join(", ", fit.names) + ", or cost.");
                String cn = Cols.find(g.t, name);
                x = col.containsKey(cn) ? col.get(cn) : Cols.num(g.t, cn).clone();
                col.put(cn, x);
            }
            int hit = 0;
            for (int i : at) {
                if (g.from[i].equals(g.to[i]) || a != null && !a.contains(g.from[i]) || b != null && !b.contains(g.to[i])) continue;
                hit++;
                if (isCost) { int[] ij = cell.get(i); cost[ij[0]][ij[1]] += Math.log(1 + v / 100); }
                else x[i] = mult ? x[i] * v : v;
            }
            if (hit == 0) throw new IllegalArgumentException("No pair of countries fits \"" + part.strip() + "\".");
        }
        double[] x0 = index(fit, null), x1 = index(fit, col);
        double[][] T0 = new double[n][n], T1 = new double[n][n];
        for (int i : at) {
            int[] q = cell.get(i);
            double base = bar[q[0]][q[1]];
            if (Double.isNaN(base) || Double.isNaN(x0[i])) continue;             // no cost known: the pair stays without trade
            T0[q[0]][q[1]] = Math.exp(base + x0[i]);
            T1[q[0]][q[1]] = Math.exp(base + x1[i] + (1 - sigma) * cost[q[0]][q[1]]);
        }
        solve(T0, T1);
        return this;
    }

    private Set<String> list(String s) {
        if (s == null || s.isBlank()) return null;
        Set<String> r = new HashSet<>();
        for (String w : Cols.words(s)) {
            List<String> m = Countries.codes(w);
            if (m.size() == 1) r.add(c[find(w)]); else for (String k : m) if (Arrays.asList(c).contains(k)) r.add(k);      // a group: its members in the data
        }
        if (r.isEmpty()) throw new IllegalArgumentException("None of " + s + " is in the model.");
        return r;
    }

    /** Country effects a, b with a_i b_j T_ij adding to the given totals: what PPML with these costs as offset gives. */
    private double[][] balance(double[][] T, double[] out, double[] in, double[] startB) {
        int n = c.length;
        double[] a = new double[n], b = startB == null ? new double[n] : startB.clone();
        if (startB == null) Arrays.fill(b, 1);
        for (int it = 0; it < 200000; it++) {
            double gap = 0;
            for (int i = 0; i < n; i++) { double s = 0; for (int j = 0; j < n; j++) s += T[i][j] * b[j]; a[i] = out[i] / s; }
            for (int j = 0; j < n; j++) { double s = 0; for (int i = 0; i < n; i++) s += T[i][j] * a[i]; double nb = in[j] / s; gap = Math.max(gap, Math.abs(nb / b[j] - 1)); b[j] = nb; }
            if (gap < 1e-13) break;
        }
        double k = b[ref];
        for (int i = 0; i < n; i++) { a[i] *= k; b[i] /= k; }
        return new double[][]{a, b};
    }

    private void solve(double[][] T0, double[][] T1) {
        int n = c.length;
        double q = 1 / (1 - sigma);
        double[] phi = new double[n];
        for (int i = 0; i < n; i++) phi[i] = E[i] / Y[i];
        double[][] f0 = balance(T0, Y, E, null), f1 = balance(T1, Y, E, f0[1]);
        double ER0 = E[ref];
        double[] xi0 = exports(f0, T0), xi1 = exports(f1, T1);
        double[] pi = f1[0], chi = f1[1], Es = E.clone();
        double ER = ER0;
        double[] dp = new double[n], omr = new double[n], imr = new double[n], dO = new double[n], dI = new double[n], old = new double[n];
        for (int i = 0; i < n; i++) { dp[i] = Math.pow(pi[i] / f0[0][i], q); omr[i] = Y[i] * ER / pi[i]; imr[i] = E[i] / (chi[i] * ER); dO[i] = dI[i] = 1; }
        if (tol == 0) {                                         // prices that clear every market, found by raising what is in excess demand
            double[] p = new double[n], P1 = new double[n], D = new double[n], ye = new double[n];
            Arrays.fill(p, 1);
            double P0 = E[ref] / f0[1][ref], k = 1;
            for (rounds = 1; rounds <= 100000; rounds++) {
                double[] w = new double[n];
                Arrays.fill(P1, 0); Arrays.fill(D, 0);
                double sy = 0, se = 0;
                for (int i = 0; i < n; i++) { w[i] = f0[0][i] * Math.pow(p[i], 1 - sigma); ye[i] = p[i] * Y[i]; sy += ye[i]; se += phi[i] * ye[i]; }
                k = sy / se;                                    // imbalances keep their size relative to world output
                for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) P1[j] += w[i] * T1[i][j];
                for (int j = 0; j < n; j++) { double z = k * phi[j] * ye[j] / P1[j]; for (int i = 0; i < n; i++) D[i] += w[i] * T1[i][j] * z; }
                double gap = 0;
                for (int i = 0; i < n; i++) { double z = D[i] / ye[i]; gap = Math.max(gap, Math.abs(z - 1)); p[i] *= Math.pow(z, 1 / sigma); }
                double m = Math.pow(P1[ref] / P0, q);
                for (int i = 0; i < n; i++) p[i] /= m;          // the reference country's consumer price does not move
                if (gap < 1e-11) break;
            }
            if (rounds > 100000) System.out.println("Warning: prices have not settled.");
            dXc = new double[n]; dXf = new double[n]; dP = new double[n]; dImrF = new double[n]; dG = new double[n];
            XF = new double[n][n];
            Arrays.fill(P1, 0);
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) P1[j] += f0[0][i] * Math.pow(p[i], 1 - sigma) * T1[i][j];
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) XF[i][j] = f0[0][i] * Math.pow(p[i], 1 - sigma) * T1[i][j] / P1[j] * k * phi[j] * p[j] * Y[j];
            for (int i = 0; i < n; i++) {
                double x = 0, i0 = E[i] / f0[1][i];
                for (int j = 0; j < n; j++) if (j != i) x += XF[i][j];
                dXc[i] = 100 * (xi1[i] / xi0[i] - 1); dXf[i] = 100 * (x / xi0[i] - 1);
                double c1 = Math.pow(P1[i] / i0, q);
                dP[i] = 100 * (p[i] - 1); dImrF[i] = 100 * (c1 - 1); dG[i] = 100 * (p[i] / c1 - 1);
            }
            return;
        }
        double[][] fit = trade(f1, T1);
        for (rounds = 1; rounds <= 5000; rounds++) {
            double[] out = new double[n], in = new double[n];
            for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) { double v = fit[i][j] * dp[i] * dp[j] / (dO[i] * dI[j]); out[i] += v; in[j] += v; }
            double[][] f = balance(T1, out, in, chi);
            fit = trade(f, T1);
            double[] Es1 = new double[n], ndp = new double[n];
            for (int i = 0; i < n; i++) Es1[i] = phi[i] * out[i];
            double ER1 = Es1[ref], top = Double.NEGATIVE_INFINITY, m = 0, s = 0;
            for (int i = 0; i < n; i++) {
                ndp[i] = Math.pow(f[0][i] / pi[i] / (ER1 / ER), q);
                double o = out[i] * ER1 / f[0][i], im = Es1[i] / (f[1][i] * ER1);
                dO[i] = o / omr[i]; dI[i] = im / imr[i]; omr[i] = o; imr[i] = im;
                double d = dp[i] - old[i];
                top = Math.max(top, d);
                m += d / n; s += d * d;
            }
            old = dp; dp = ndp; pi = f[0]; chi = f[1]; ER = ER1; Es = Es1;
            if (Math.sqrt(Math.max(0, (s - n * m * m) / (n - 1))) <= tol && Math.abs(top) <= tol) break;
        }
        if (rounds > 5000) System.out.println("Warning: prices have not settled; try a larger sigma or a smaller change.");
        dXc = new double[n]; dXf = new double[n]; dP = new double[n]; dImrF = new double[n]; dG = new double[n];
        XF = new double[n][n];
        double[] Yf = new double[n], Of = new double[n];
        for (int i = 0; i < n; i++) { dP[i] = Math.pow(pi[i] / f0[0][i] / (ER / ER0), q); Yf[i] = dP[i] * Y[i]; Of[i] = Yf[i] * ER / pi[i]; }
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) XF[i][j] = Yf[i] * phi[j] * Yf[j] * T1[i][j] / (imr[j] * Of[i]);
        for (int i = 0; i < n; i++) {
            double x = 0, i0 = E[i] / (f0[1][i] * ER0);
            for (int j = 0; j < n; j++) if (j != i) x += XF[i][j];
            dXc[i] = 100 * (xi1[i] / xi0[i] - 1);
            dXf[i] = 100 * (x / xi0[i] - 1);
            dImrF[i] = 100 * (Math.pow(imr[i] / i0, q) - 1);
            dG[i] = 100 * (dP[i] / Math.pow(imr[i] / i0, q) - 1);
            dP[i] = 100 * (dP[i] - 1);
        }
    }

    private double[][] trade(double[][] f, double[][] T) { int n = c.length; double[][] x = new double[n][n]; for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) x[i][j] = f[0][i] * f[1][j] * T[i][j]; return x; }
    private double[] exports(double[][] f, double[][] T) { double[][] x = trade(f, T); double[] s = new double[c.length]; for (int i = 0; i < s.length; i++) for (int j = 0; j < s.length; j++) if (i != j) s[i] += x[i][j]; return s; }

    // ------------------------------------------------------------------ results

    private void need() { if (what == null) throw new IllegalStateException("Choose a scenario first, for example .scenario(\"border=0\")."); }

    /**
     * The effects on each country, in percent of the baseline: exports_conditional (output held fixed), exports, factory_price,
     * consumer_price, real_gdp; output is the value in the baseline.
     */
    public Table table() {
        need();
        return Table.create(what, StringColumn.create("country", c), DoubleColumn.create("exports_conditional", dXc), DoubleColumn.create("exports", dXf),
                DoubleColumn.create("factory_price", dP), DoubleColumn.create("consumer_price", dImrF), DoubleColumn.create("real_gdp", dG), DoubleColumn.create("output", Y));
    }

    /** One effect for one country, by the names in {@link #table()}: effect("ZMB", "real_gdp"). */
    public double effect(String country, String column) { return Cols.num(table(), column)[find(country)]; }

    /** Trade between every two countries in the baseline and in the scenario: exporter, importer, before, after, change (%). */
    public Table flows() {
        need();
        int n = c.length;
        StringColumn a = StringColumn.create("exporter"), b = StringColumn.create("importer");
        DoubleColumn u = DoubleColumn.create("before"), v = DoubleColumn.create("after"), w = DoubleColumn.create("change");
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (!Double.isNaN(bar[i][j])) { a.append(c[i]); b.append(c[j]); u.append(X[i][j]); v.append(XF[i][j]); w.append(X[i][j] > 0 ? 100 * (XF[i][j] / X[i][j] - 1) : Double.NaN); }
        return Cols.nice(Table.create("Trade flows", a, b, u, v, w));
    }

    /** Prints the countries that gain and lose most. */
    public void summary() { summary(8); }

    /** Prints the first and last k countries by real GDP; summary(1000) prints all. */
    public void summary(int k) {
        need();
        int n = c.length;
        Integer[] o = new Integer[n];
        for (int i = 0; i < n; i++) o[i] = i;
        Arrays.sort(o, (i, j) -> Double.compare(dG[j], dG[i]));
        List<String[]> r = new ArrayList<>();
        double w = 0, y = 0;
        for (int i = 0; i < n; i++) { w += dG[i] * Y[i]; y += Y[i]; }
        for (int i = 0; i < n; i++) {
            if (n > 2 * k + 1 && i == k) r.add(new String[]{"...", "", "", "", "", ""});
            if (n > 2 * k + 1 && i >= k && i < n - k) continue;
            int j = o[i];
            r.add(new String[]{c[j], two(dXc[j]), two(dXf[j]), two(dP[j]), two(dImrF[j]), two(dG[j])});
        }
        StringBuilder s = new StringBuilder(Out.title("General equilibrium effects of trade costs")).append('\n');
        s.append(Out.kv("scenario", what)).append('\n');
        s.append(Out.kv("countries", "" + n, "sigma", Out.f(sigma, 2))).append('\n');
        s.append(Out.kv("reference", c[ref], "solution", tol == 0 ? "exact" : "as published, " + rounds + " rounds")).append('\n');
        s.append(Out.section("Change from the baseline, %")).append('\n');
        s.append(Out.block(new String[]{"", "exports,", "exports", "factory", "consumer", "real"}, prepend(r), new boolean[]{false, true, true, true, true, true}, 1));
        s.append(Out.reading("Conditional exports hold output fixed; the other columns let output, spending and prices adjust.")).append('\n');
        s.append(Out.reading(c[o[0]] + " gains most (real GDP " + signed(dG[o[0]]) + "%) and " + c[o[n - 1]] + " " + (dG[o[n - 1]] < 0 ? "loses most" : "gains least") + " (" + signed(dG[o[n - 1]]) + "%). Weighted by output, the average is " + signed(w / y) + "%.")).append('\n');
        if (second > 0) s.append(Out.reading(second + " trade costs come from the second regression, because those pairs never traded.")).append('\n');
        Out.print(s);
    }

    private static String[][] prepend(List<String[]> r) { r.add(0, new String[]{"", "conditional", "", "price", "price", "GDP"}); return r.toArray(new String[0][]); }
    private static String two(double v) { return Out.f(Math.abs(v) < 0.005 ? 0 : v, 2); }
    private static String signed(double v) { return String.format(Locale.US, "%+.2f", v); }

    /** Draws real GDP, factory-gate prices and consumer prices against the size of each country. */
    public void plot() {
        need();
        double[] x = new double[c.length];
        for (int i = 0; i < x.length; i++) x[i] = Math.log(Y[i]);
        XYChart h = Charts.base("Effects of " + what + ", by size of country", "Log of output", "Change, %");
        Charts.points(h, "Real GDP", x, dG, Plot.BLUE);
        Charts.points(h, "Factory-gate price", x, dP, Plot.ORANGE);
        Charts.points(h, "Consumer price", x, dImrF, Plot.GREEN);
        Plot.compactLegend(h, Styler.LegendPosition.OutsideS);
        Plot.show(h);
    }

    /** Draws the k countries whose value in a column of {@link #table()} changes most: plot("real_gdp", 15). */
    public void plot(String column, int k) { Charts.bars(what + ": " + column.replace('_', ' '), "Change, %", c, Cols.num(table(), column), k); }
}
