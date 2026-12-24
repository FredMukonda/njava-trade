package njava.trade;

import njava.Out;
import tech.tablesaw.api.*;

import java.util.*;

/**
 * A computable general equilibrium model of many countries and sectors, linked by trade. Every good is made with labour and inputs from all
 * sectors, buyers combine the varieties of all countries, tariffs pay into national income, and wages adjust until all markets clear.
 *
 * <pre>
 *   WorldCge w = WorldCge.of(trade, gdp).elasticity("all", 5).valueAdded("all", 0.4);
 *   w.describe();
 *   WorldCge r = w.tariffs("ZMB ZWE MWI", "ZMB ZWE MWI", 0);      // free trade among three countries
 *   r.summary();   r.country("ZMB");   r.plot();
 * </pre>
 *
 * trade has the columns exporter, importer, trade (value without the tariff), and if known sector and tariff (%); it needs each country's
 * sales to itself. The model is solved in changes, so trade costs need not be known (Dekle, Eaton and Kortum 2008; Caliendo and Parro 2015).
 * Trade deficits stay constant as shares of world income. Perfect competition unless {@link #increasingReturns} is used.
 */
public final class WorldCge {
    private String[] N, S;
    private double[][][] X, T0;                    // [sector][exporter][importer] value without tariff, tariff
    private double[] gdp;                          // or null
    private double[] theta, beta;                  // trade elasticity (sigma - 1), value added share
    private double[][] in;                         // inputs [from][to], columns add to 1; null: like the use of goods
    private boolean[] irs;
    private double[][][] T1, cost;
    private double[][] prod;                       // [sector][country]
    private String what = "base year";
    // results
    private double[] w, real, inc, price, va0, inc0;
    private double[][] y0, y1, alpha;
    private double[][][] x1;

    private WorldCge() {}

    /** From trade by exporter, importer and sector, with each country's sales to itself. */
    public static WorldCge of(Table trade) { return of(trade, null); }

    /** The same with GDP (columns country and gdp, in the units of trade): what the sectors do not explain becomes the sector "other", not traded. */
    public static WorldCge of(Table trade, Table gdp) {
        String[] e = Cols.text(trade, Cols.need(trade, "the exporter", "exporter", "origin", "reporter")), m = Cols.text(trade, Cols.need(trade, "the importer", "importer", "destination", "partner"));
        double[] v = Cols.num(trade, Cols.need(trade, "the value of trade", "trade", "value", "exports", "imports"));
        String sc = Cols.find(trade, "sector", "product", "good", "industry"), tc = Cols.find(trade, "tariff", "duty", "rate");
        String[] s = sc == null ? null : Cols.text(trade, sc);
        double[] t = tc == null ? null : Cols.num(trade, tc);
        WorldCge g = new WorldCge();
        TreeSet<String> n = new TreeSet<>(Arrays.asList(m)); n.retainAll(new HashSet<>(Arrays.asList(e))); g.N = n.toArray(new String[0]);
        LinkedHashSet<String> ss = new LinkedHashSet<>(); if (s == null) ss.add("goods"); else ss.addAll(Arrays.asList(s));
        if (gdp != null) ss.add("other");
        g.S = ss.toArray(new String[0]);
        Map<String, Integer> at = new HashMap<>(), as = new HashMap<>();
        for (int i = 0; i < g.N.length; i++) at.put(g.N[i], i);
        for (int i = 0; i < g.S.length; i++) as.put(g.S[i], i);
        int nn = g.N.length, ns = g.S.length;
        g.X = new double[ns][nn][nn]; g.T0 = new double[ns][nn][nn];
        for (int r = 0; r < v.length; r++) {
            Integer i = at.get(e[r]), j = at.get(m[r]); int k = s == null ? 0 : as.get(s[r]);
            if (i == null || j == null) continue;
            g.X[k][i][j] += Measures.nz(v[r]); if (t != null && !i.equals(j)) g.T0[k][i][j] = Measures.nz(t[r]) / 100;
        }
        for (int k = 0; k < (gdp == null ? ns : ns - 1); k++) for (int i = 0; i < nn; i++) if (!(g.X[k][i][i] > 0)) throw new IllegalArgumentException("Sales of " + g.S[k] + " by " + g.N[i] + " to itself are missing: add rows with the same exporter and importer (output less exports).");
        if (gdp != null) {
            String[] c = Cols.text(gdp, Cols.need(gdp, "the country", "iso3", "iso", "country", "exporter")); double[] q = Cols.num(gdp, Cols.need(gdp, "GDP", "gdp", "value"));
            g.gdp = new double[nn];
            for (int r = 0; r < c.length; r++) if (at.containsKey(c[r])) g.gdp[at.get(c[r])] = q[r];
            for (int i = 0; i < nn; i++) if (!(g.gdp[i] > 0)) throw new IllegalArgumentException("GDP is missing for " + g.N[i] + ".");
        }
        g.theta = new double[ns]; Arrays.fill(g.theta, 5); g.beta = new double[ns]; Arrays.fill(g.beta, 0.5); if (gdp != null) g.beta[ns - 1] = 0.6;
        g.irs = new boolean[ns]; g.T1 = deep(g.T0); g.cost = new double[ns][nn][nn]; for (double[][] a : g.cost) for (double[] b : a) Arrays.fill(b, 1);
        g.prod = new double[ns][nn]; for (double[] a : g.prod) Arrays.fill(a, 1);
        return g;
    }

    private static double[][][] deep(double[][][] a) { double[][][] r = new double[a.length][][]; for (int i = 0; i < a.length; i++) { r[i] = new double[a[i].length][]; for (int j = 0; j < a[i].length; j++) r[i][j] = a[i][j].clone(); } return r; }

    private WorldCge copy() {
        WorldCge g = new WorldCge();
        g.N = N; g.S = S; g.X = X; g.T0 = T0; g.gdp = gdp; g.theta = theta.clone(); g.beta = beta.clone(); g.in = in == null ? null : Arrays.stream(in).map(double[]::clone).toArray(double[][]::new); g.irs = irs.clone();
        g.T1 = deep(T1); g.cost = deep(cost); g.prod = Arrays.stream(prod).map(double[]::clone).toArray(double[][]::new); g.what = what;
        return g;
    }

    // ------------------------------------------------------------------ choices

    private int[] sectors(String names) { return pick(S, names, "sector"); }
    private static int[] pick(String[] all, String names, String what) {
        if (names.strip().equalsIgnoreCase("all")) { int[] r = new int[all.length]; for (int i = 0; i < r.length; i++) r[i] = i; return r; }
        List<Integer> l = new ArrayList<>();
        for (String w : Cols.words(names)) { int k = -1; for (int i = 0; i < all.length; i++) if (all[i].equalsIgnoreCase(w)) k = i; if (k < 0) throw new IllegalArgumentException("No " + what + " \"" + w + "\" in the model. It has: " + String.join(" ", all) + "."); l.add(k); }
        return l.stream().mapToInt(i -> i).toArray();
    }

    /** The trade elasticity of some sectors ("all" for all): the elasticity of substitution between countries less 1. It is 5 unless set. */
    public WorldCge elasticity(String sectors, double v) { if (!(v > 0)) throw new IllegalArgumentException("The trade elasticity is above 0."); WorldCge g = copy(); for (int k : sectors(sectors)) g.theta[k] = v; return g; }

    /** The share of value added in output, between 0 and 1: 0.5 unless set (0.6 for the sector other). With 1 there are no inputs. */
    public WorldCge valueAdded(String sectors, double share) { if (!(share > 0 && share <= 1)) throw new IllegalArgumentException("The share is above 0 and at most 1."); WorldCge g = copy(); for (int k : sectors(sectors)) g.beta[k] = share; return g; }

    /** What a sector buys as inputs, as shares: inputs("cars", "steel=0.6 other=0.4"). Without it, inputs come from each sector in line with its size. */
    public WorldCge inputs(String sector, String shares) {
        WorldCge g = copy();
        if (g.in == null) { g.in = new double[S.length][S.length]; double[] z = size(); for (int k = 0; k < S.length; k++) for (int q = 0; q < S.length; q++) g.in[q][k] = z[q]; }
        int k = sectors(sector)[0];
        double s = 0; double[] v = new double[S.length];
        for (String p : Cols.words(shares)) { String[] kv = p.split("="); double x = Double.parseDouble(kv[1]); v[sectors(kv[0])[0]] = x; s += x; }
        if (!(s > 0)) throw new IllegalArgumentException("Give shares like \"steel=0.6 other=0.4\".");
        for (int q = 0; q < S.length; q++) g.in[q][k] = v[q] / s;
        return g;
    }

    /** Sectors with many firms, each with its own variety and a fixed cost, that enter and leave (monopolistic competition): gains from larger markets come in. */
    public WorldCge increasingReturns(String sectors) { WorldCge g = copy(); for (int k : sectors(sectors)) g.irs[k] = true; return g; }

    private WorldCge say(String s) { what = what.equals("base year") ? s : what + "; " + s; return this; }
    /** Codes, "all", or groups such as SADC, of which the members in the model are taken. */
    private int[] countries(String names) {
        StringBuilder b = new StringBuilder();
        for (String x : Cols.words(names)) {
            if (x.equalsIgnoreCase("all") || Arrays.stream(N).anyMatch(x::equalsIgnoreCase)) { b.append(' ').append(x); continue; }
            List<String> m = Countries.codes(x);
            if (m.size() == 1) b.append(' ').append(x); else for (String c : m) if (Arrays.asList(N).contains(c)) b.append(' ').append(c);
        }
        return pick(N, b.toString(), "country");
    }

    /** New tariffs, in %, of some importers on goods from some exporters: codes, groups such as SADC, or "all". */
    public WorldCge tariffs(String importers, String exporters, double rate) { return tariffs(importers, exporters, "all", rate); }

    /** The same for some sectors. */
    public WorldCge tariffs(String importers, String exporters, String sectors, double rate) { WorldCge g = copy(); for (int k : g.traded(sectors)) for (int j : countries(importers)) for (int i : countries(exporters)) if (i != j) g.T1[k][i][j] = rate / 100; return g.say("tariffs of " + brief(importers) + " on " + brief(exporters) + " " + Out.f(rate, 1) + "%"); }

    /** Costs of trade between some countries, in both directions, changed by a percentage of the price: tradeCosts("ZMB MOZ", -10). */
    public WorldCge tradeCosts(String among, double percent) { WorldCge g = copy(); int[] c = countries(among); for (int k : g.traded("all")) for (int j : c) for (int i : c) if (i != j) g.cost[k][i][j] *= 1 + percent / 100; return g.say("trade costs within " + brief(among) + " " + Out.f(percent, 1) + "%"); }

    /** Productivity of some countries in some sectors changed by a percentage. */
    public WorldCge productivity(String countries, String sectors, double percent) { WorldCge g = copy(); for (int k : sectors(sectors)) for (int i : countries(countries)) g.prod[k][i] *= 1 + percent / 100; return g.say("productivity of " + brief(countries) + " in " + sectors + " " + Out.f(percent, 1) + "%"); }

    private int[] traded(String s) { return Arrays.stream(sectors(s)).filter(k -> gdp == null || k < S.length - 1).toArray(); }
    private static String brief(String s) { String[] w = Cols.words(s); return w.length <= 6 ? String.join(" ", w) : w.length + " countries"; }

    // ------------------------------------------------------------------ the model

    private double[] size() { double[] z = new double[S.length]; double t = 0; for (int k = 0; k < z.length; k++) { for (double[] r : X[k]) z[k] += Cols.sum(r); t += z[k]; } if (gdp != null) { double v = 0, y = 0; for (int k = 0; k + 1 < z.length; k++) y += beta[k] * z[k]; for (double q : gdp) v += q; z[z.length - 1] = Math.max(0, v - y) / beta[z.length - 1]; t += z[z.length - 1]; } for (int k = 0; k < z.length; k++) z[k] /= t; return z; }

    private void solve() {
        if (w != null) return;
        int n = N.length, ns = S.length;
        double[][][] X = deep(this.X);
        double[][] g = in;
        if (g == null) { double[] z = size(); g = new double[ns][ns]; for (int k = 0; k < ns; k++) for (int q = 0; q < ns; q++) g[q][k] = z[q]; }
        if (gdp != null) for (int i = 0; i < n; i++) {
            double v = gdp[i];
            for (int k = 0; k < ns - 1; k++) v -= beta[k] * Cols.sum(X[k][i]);
            if (v < 0.02 * gdp[i]) throw new IllegalArgumentException("The sectors of " + N[i] + " use up all its GDP. Lower their share of value added, or check the units.");
            X[ns - 1][i][i] = v / beta[ns - 1];
        }
        double[][] y = new double[ns][n], ex = new double[ns][n], fin = new double[ns][n];
        double[][][] pi = new double[ns][n][n];
        va0 = new double[n]; inc0 = new double[n]; double[] def = new double[n], tar0 = new double[n];
        for (int k = 0; k < ns; k++) for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) { y[k][i] += X[k][i][j]; double v = X[k][i][j] * (1 + T0[k][i][j]); ex[k][j] += v; pi[k][i][j] = v; tar0[j] += X[k][i][j] * T0[k][i][j]; }
            for (int i = 0; i < n; i++) pi[k][i][j] /= ex[k][j];
        }
        StringBuilder neg = new StringBuilder();
        for (int j = 0; j < n; j++) {
            for (int k = 0; k < ns; k++) { fin[k][j] = ex[k][j]; for (int q = 0; q < ns; q++) fin[k][j] -= (1 - beta[q]) * g[k][q] * y[q][j]; va0[j] += beta[k] * y[k][j]; if (fin[k][j] < 0) { neg.append(' ').append(N[j]).append('/').append(S[k]); } inc0[j] += fin[k][j]; }
            def[j] = inc0[j] - va0[j] - tar0[j];
        }
        if (neg.length() > 0) throw new IllegalArgumentException("Firms would use more than the country has:" + (neg.length() > 200 ? neg.substring(0, 200) + " ..." : neg) + ". Raise valueAdded, or change inputs.");
        alpha = new double[ns][n];
        for (int k = 0; k < ns; k++) for (int j = 0; j < n; j++) alpha[k][j] = fin[k][j] / inc0[j];
        double world = Cols.sum(va0);
        double[] wh = new double[n]; Arrays.fill(wh, 1);
        double[][] p = new double[ns][n], c = new double[ns][n], yy = Arrays.stream(y).map(double[]::clone).toArray(double[][]::new), nv = new double[ns][n];
        for (double[] a : p) Arrays.fill(a, 1); for (double[] a : nv) Arrays.fill(a, 1);
        double[][][] sh = new double[ns][n][n];
        double[] in1 = inc0.clone();
        boolean any = false; for (boolean b : irs) any |= b;
        int it = 0;
        for (double gap = 1; gap > 1e-11; it++) {
            if (it > 60000) throw new IllegalStateException("No solution was found (gap " + gap + "). With increasing returns whole sectors can leave a country: try a smaller change or a higher elasticity.");
            // prices, given wages and the number of firms
            for (int r = 0; r < 400; r++) {
                double d = 0;
                for (int k = 0; k < ns; k++) for (int i = 0; i < n; i++) { double l = beta[k] * Math.log(wh[i]); for (int q = 0; q < ns; q++) l += (1 - beta[k]) * g[q][k] * Math.log(p[q][i]); c[k][i] = Math.exp(l) / prod[k][i]; }
                for (int k = 0; k < ns; k++) for (int j = 0; j < n; j++) {
                    double s = 0;
                    for (int i = 0; i < n; i++) { double v = pi[k][i][j]; if (v > 0) { v *= nv[k][i] * Math.pow(c[k][i] * cost[k][i][j] * (1 + T1[k][i][j]) / (1 + T0[k][i][j]), -theta[k]); s += v; } sh[k][i][j] = v; }
                    for (int i = 0; i < n; i++) sh[k][i][j] /= s;
                    double q = Math.pow(s, -1 / theta[k]); d = Math.max(d, Math.abs(q / p[k][j] - 1)); p[k][j] = q;
                }
                if (d < 1e-13) break;
            }
            // sales, given prices
            for (int r = 0; r < 400; r++) {
                double d = 0; double[][] e = new double[ns][n]; double[] tr = new double[n];
                for (int k = 0; k < ns; k++) for (int j = 0; j < n; j++) { e[k][j] = alpha[k][j] * in1[j]; for (int q = 0; q < ns; q++) e[k][j] += (1 - beta[q]) * g[k][q] * yy[q][j]; }
                for (int k = 0; k < ns; k++) for (int i = 0; i < n; i++) { double s = 0; for (int j = 0; j < n; j++) { double v = sh[k][i][j] * e[k][j] / (1 + T1[k][i][j]); s += v; tr[j] += v * T1[k][i][j]; } d = Math.max(d, Math.abs(s - yy[k][i]) / va0[i]); yy[k][i] = s; }
                for (int j = 0; j < n; j++) in1[j] = wh[j] * va0[j] + tr[j] + def[j];
                if (d < 1e-13) break;
            }
            // labour markets and entry
            gap = 0; double tot = 0;
            for (int i = 0; i < n; i++) { double l = 0; for (int k = 0; k < ns; k++) l += beta[k] * yy[k][i]; double z = l / (wh[i] * va0[i]); gap = Math.max(gap, Math.abs(z - 1)); wh[i] *= Math.pow(z, 0.3); tot += wh[i] * va0[i]; }
            for (int i = 0; i < n; i++) wh[i] *= world / tot;
            if (any) for (int k = 0; k < ns; k++) if (irs[k]) for (int i = 0; i < n; i++) if (y[k][i] > 0) { double t = Math.max(1e-12, yy[k][i] / y[k][i] / (c[k][i] * prod[k][i])); if (t > 1e-9) gap = Math.max(gap, Math.abs(t / nv[k][i] - 1)); nv[k][i] *= Math.pow(t / nv[k][i], 0.2); }
        }
        w = wh; inc = in1; y0 = y; y1 = yy; price = new double[n]; real = new double[n];
        for (int j = 0; j < n; j++) { double l = 0; for (int k = 0; k < ns; k++) l += alpha[k][j] * Math.log(p[k][j]); price[j] = Math.exp(l); real[j] = in1[j] / inc0[j] / price[j]; }
        x1 = new double[ns][n][n];
        for (int k = 0; k < ns; k++) for (int j = 0; j < n; j++) { double e = alpha[k][j] * in1[j]; for (int q = 0; q < ns; q++) e += (1 - beta[q]) * g[k][q] * yy[q][j]; for (int i = 0; i < n; i++) x1[k][i][j] = sh[k][i][j] * e / (1 + T1[k][i][j]); }
        this.X0 = X;
    }
    private double[][][] X0;

    // ------------------------------------------------------------------ results

    private static double pc(double a, double b) { return b == 0 ? Double.NaN : 100 * (a / b - 1); }
    private double out(double[][][] x, int i, int k) { double s = 0; for (int j = 0; j < N.length; j++) if (j != i) s += x[k][i][j]; return s; }
    private double into(double[][][] x, int j, int k) { double s = 0; for (int i = 0; i < N.length; i++) if (i != j) s += x[k][i][j]; return s; }

    /** One row per country, changes in %: welfare (real income), real_wage, exports and imports (value against world income), and share of trade in income before, %. */
    public Table table() {
        solve();
        int n = N.length;
        double[][] v = new double[5][n];
        for (int i = 0; i < n; i++) {
            double a0 = 0, a1 = 0, b0 = 0, b1 = 0;
            for (int k = 0; k < S.length; k++) { a0 += out(X0, i, k); a1 += out(x1, i, k); b0 += into(X0, i, k); b1 += into(x1, i, k); }
            v[0][i] = 100 * (real[i] - 1); v[1][i] = 100 * (w[i] / price[i] - 1); v[2][i] = pc(a1, a0); v[3][i] = pc(b1, b0); v[4][i] = 100 * (a0 + b0) / inc0[i];
        }
        Table t = Table.create("World model, %", StringColumn.create("country", N));
        String[] h = {"welfare", "real_wage", "exports", "imports", "openness"};
        for (int k = 0; k < h.length; k++) t.addColumns(DoubleColumn.create(h[k], v[k]));
        return Cols.nice(t);
    }

    /** One row per sector for a country, changes in %: output (against world income), workers, exports, imports. */
    public Table sectorTable(String country) {
        solve();
        int i = countries(country)[0], ns = S.length;
        double[][] v = new double[4][ns];
        for (int k = 0; k < ns; k++) { v[0][k] = pc(y1[k][i], y0[k][i]); v[1][k] = pc(y1[k][i] / w[i], y0[k][i]); v[2][k] = pc(out(x1, i, k), out(X0, i, k)); v[3][k] = pc(into(x1, i, k), into(X0, i, k)); }
        Table t = Table.create(N[i] + " by sector, %", StringColumn.create("sector", S));
        String[] h = {"output", "workers", "exports", "imports"};
        for (int k = 0; k < 4; k++) t.addColumns(DoubleColumn.create(h[k], v[k]));
        return Cols.nice(t);
    }

    /** The change in welfare of a country, %. */
    public double welfare(String country) { solve(); return 100 * (real[countries(country)[0]] - 1); }

    /** Prints the base year. */
    public void describe() {
        solve();
        String[][] r = new String[S.length][];
        double all = 0; for (double[] a : y0) all += Cols.sum(a);
        for (int k = 0; k < S.length; k++) { double x = 0, t = 0; for (int i = 0; i < N.length; i++) { x += out(X0, i, k); for (int j = 0; j < N.length; j++) if (i != j) t += X0[k][i][j] * T0[k][i][j]; } r[k] = new String[]{S[k], Out.f(100 * Cols.sum(y0[k]) / all, 1), Out.f(100 * x / Cols.sum(y0[k]), 1), x > 0 ? Out.f(100 * t / x, 1) : "", x > 0 ? Out.f(theta[k], 1) : "", Out.f(beta[k], 2), irs[k] ? "increasing" : "constant"}; }
        Out.print(Out.title("World CGE model: the base year") + "\n" + Out.kv("countries", String.valueOf(N.length), "sectors", String.valueOf(S.length)) + "\n" + Out.kv("world income", Exports.big(Cols.sum(inc0))) + "\n"
                + Out.block(new String[]{"sector", "% of output", "% traded", "mean tariff", "elasticity", "value added", "returns"}, r, new boolean[]{false, true, true, true, true, true, false}, 2));
    }

    /** Prints the countries with the largest gains and losses. */
    public void summary() { summary(12); }

    /** The same with a number of rows. */
    public void summary(int rows) {
        Table t = table().sortDescendingOn("welfare");
        int n = t.rowCount(), top = n <= rows ? n : (rows + 1) / 2;
        List<String[]> r = new ArrayList<>();
        for (int i = 0; i < n; i++) { if (i >= top && i < n - (rows - top)) { if (i == top) r.add(new String[]{"...", "", "", "", ""}); continue; } r.add(new String[]{t.getString(i, 0), f(t, i, "welfare"), f(t, i, "real_wage"), f(t, i, "exports"), f(t, i, "imports")}); }
        double g = 0; for (int i = 0; i < N.length; i++) g += (real[i] - 1) * inc0[i];
        Out.print(Out.title("World CGE model: effects of a policy change") + "\n" + Out.kv("change", what) + "\n" + Out.kv("countries", String.valueOf(n), "sectors", String.join(" ", S)) + "\n" + Out.kv("world welfare", String.format(Locale.US, "%.3f%%", 100 * g / Cols.sum(inc0))) + "\n" + Out.section("Changes in %") + "\n"
                + Out.block(new String[]{"country", "welfare", "real wage", "exports", "imports"}, r.toArray(new String[0][]), new boolean[]{false, true, true, true, true}, 2) + "\n" + Out.reading("Welfare is real income. Exports and imports are values against world income."));
    }
    private static String f(Table t, int i, String c) { double v = t.doubleColumn(c).getDouble(i); return Double.isNaN(v) ? "" : String.format(Locale.US, "%.3f", Math.abs(v) < 5e-4 ? 0 : v); }

    /** Prints one country by sector. */
    public void country(String country) {
        Table t = sectorTable(country);
        String[][] r = new String[S.length][];
        for (int k = 0; k < r.length; k++) r[k] = new String[]{S[k], f(t, k, "output"), f(t, k, "workers"), f(t, k, "exports"), f(t, k, "imports")};
        int i = countries(country)[0];
        Out.print(Out.title(N[i] + ": effects of a policy change") + "\n" + Out.kv("change", what) + "\n" + Out.kv("welfare", String.format(Locale.US, "%.3f%%", 100 * (real[i] - 1)), "real wage", String.format(Locale.US, "%.3f%%", 100 * (w[i] / price[i] - 1))) + "\n" + Out.section("By sector, change in %") + "\n" + Out.block(new String[]{"sector", "output", "workers", "exports", "imports"}, r, new boolean[]{false, true, true, true, true}, 2));
    }

    /** Draws the change in welfare of the countries that gain and lose most. */
    public void plot() { plot("welfare", 15); }

    /** Draws a column of {@link #table()}. */
    public void plot(String column, int countries) {
        Table t = table().sortDescendingOn(column);
        Charts.bars(what + ": " + column.replace('_', ' '), "Change, %", Cols.text(t, "country"), Cols.num(t, column), countries);
    }

    @Override public String toString() { return "World CGE model, " + N.length + " countries, " + S.length + " sectors: " + what; }
}
