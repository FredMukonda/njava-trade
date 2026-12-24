package njava.trade;

import njava.Out;
import org.apache.commons.math3.linear.*;
import tech.tablesaw.api.*;

import java.util.*;

/**
 * One product, many countries: how tariff changes move world prices, trade and welfare in all of them (the GSIM model of
 * Francois and Hall). Goods from different countries are imperfect substitutes and every exporter's market clears.
 *
 * <pre>
 *   Gsim g = Gsim.of(t).elasticities(-1.25, 1.5, 5);     // columns exporter, importer, trade, tariff (in %)
 *   Gsim r = g.free("EU CHN");                           // no tariffs between the two
 *   r.summary();   r.table();   r.trade();
 * </pre>
 *
 * Trade is valued at world prices. Leave out trade inside countries, or give it with a tariff of 0 to let home producers and
 * buyers react as well. The model is linear, so very large changes are approximations.
 */
public final class Gsim {
    private final String[] c;
    private final double[][] x, t0, t1;                      // [exporter][importer]
    private final double[] em, ex, es;                       // demand and substitution by importer, supply by exporter
    private String what = "no change";
    private double[] p, dq, cs, ps, tr;
    private double[][] dx;

    private Gsim(String[] c, double[][] x, double[][] t0, double[][] t1, double[] em, double[] ex, double[] es) { this.c = c; this.x = x; this.t0 = t0; this.t1 = t1; this.em = em; this.ex = ex; this.es = es; }

    /** Trade between countries in one product: exporter, importer, trade and tariff in %; new_tariff holds the rates after a reform, if there. */
    public static Gsim of(Table t) {
        String[] a = Cols.text(t, Cols.need(t, "exporter", Cols.EXPORTER)), b = Cols.text(t, Cols.need(t, "importer", Cols.IMPORTER));
        double[] v = Cols.num(t, Cols.need(t, "value of trade", Cols.TRADE)), r = Cols.num(t, Cols.need(t, "tariff", "tariff", "rate", "applied", "ahs", "mfn"));
        String n = Cols.find(t, "new_tariff", "tariff_new", "new_rate");
        double[] w = n == null ? r : Cols.num(t, n);
        Set<String> s = new LinkedHashSet<>();
        for (int i = 0; i < a.length; i++) { s.add(a[i]); }
        for (String k : b) s.add(k);
        String[] c = s.toArray(new String[0]);
        int k = c.length;
        double[][] x = new double[k][k], t0 = new double[k][k], t1 = new double[k][k];
        List<String> l = List.of(c);
        for (int i = 0; i < a.length; i++) {
            int e = l.indexOf(a[i]), m = l.indexOf(b[i]);
            x[e][m] += Measures.nz(v[i]);
            if (x[e][m] > 0 && (Double.isNaN(r[i]) || Double.isNaN(w[i]))) throw new IllegalArgumentException("No tariff for " + a[i] + " to " + b[i] + ".");
            t0[e][m] = Measures.nz(r[i]) / 100; t1[e][m] = Measures.nz(w[i]) / 100;
        }
        double[] em = new double[k], ex = new double[k], es = new double[k];
        Arrays.fill(em, -1.25); Arrays.fill(ex, 1.5); Arrays.fill(es, 5);
        Gsim g = new Gsim(c, x, t0, t1, em, ex, es);
        if (n != null) { g.what = "rates in the column " + n; g.solve(); }
        return g;
    }

    private Gsim copy() {
        Gsim g = new Gsim(c, x, t0, Arrays.stream(t1).map(double[]::clone).toArray(double[][]::new), em.clone(), ex.clone(), es.clone());
        g.what = what;
        return g;
    }

    /** The three elasticities, for all countries: demand for all imports together (-1.25 unless set), export supply (1.5) and substitution between sources (5). */
    public Gsim elasticities(double demand, double supply, double substitution) { Gsim g = this; for (String k : c) g = g.elasticities(k, demand, supply, substitution); return g; }

    /** The elasticities of one country: its demand and substitution as a buyer, its supply as a seller. */
    public Gsim elasticities(String country, double demand, double supply, double substitution) {
        if (supply <= 0 || substitution <= 0) throw new IllegalArgumentException("Supply and substitution elasticities must be above 0.");
        Gsim g = copy();
        int i = at(country);
        g.em[i] = -Math.abs(demand); g.ex[i] = supply; g.es[i] = substitution;
        g.solve();
        return g;
    }

    private int at(String k) { for (int i = 0; i < c.length; i++) if (c[i].equalsIgnoreCase(k)) return i; throw new IllegalArgumentException("No country \"" + k + "\". The data have: " + String.join(" ", c) + "."); }

    /** The importer's new tariff, in %, on goods from the exporter ("all" for every exporter). */
    public Gsim tariff(String importer, String exporter, double rate) {
        Gsim g = copy();
        int m = at(importer);
        if (exporter.equalsIgnoreCase("all")) { for (int e = 0; e < c.length; e++) if (e != m) g.t1[e][m] = rate / 100; }
        else g.t1[at(exporter)][m] = rate / 100;
        String how = importer + " tariff on " + exporter + " " + Out.f(rate, 1) + "%";
        g.what = what.equals("no change") ? how : what + "; " + how;
        g.solve();
        return g;
    }

    /** Free trade among these countries. */
    public Gsim free(String countries) {
        Gsim g = copy();
        String[] w = Cols.words(countries);
        if (w.length < 2) throw new IllegalArgumentException("Name at least two countries.");
        for (String a : w) for (String b : w) g.t1[at(a)][at(b)] = 0;
        String how = "free trade among " + String.join(" ", w);
        g.what = what.equals("no change") ? how : what + "; " + how;
        g.solve();
        return g;
    }

    private void solve() {
        int n = c.length;
        double[][] th = new double[n][n], T = new double[n][n];                                  // spending shares at internal prices; change in 1 + tariff
        double[] sp = new double[n], xs = new double[n];
        for (int m = 0; m < n; m++) for (int r = 0; r < n; r++) { sp[m] += x[r][m] * (1 + t0[r][m]); xs[r] += x[r][m]; T[r][m] = (1 + t1[r][m]) / (1 + t0[r][m]) - 1; }
        for (int m = 0; m < n; m++) for (int r = 0; r < n; r++) th[r][m] = sp[m] > 0 ? x[r][m] * (1 + t0[r][m]) / sp[m] : 0;
        // demand for r in m: sum over s of N * (p_s + T_sm), N = share_s*(Em + Es), less Es on the own price
        double[][] A = new double[n][n];
        double[] B = new double[n];
        for (int r = 0; r < n; r++) {
            if (xs[r] <= 0) { A[r][r] = 1; continue; }
            A[r][r] = ex[r];
            for (int m = 0; m < n; m++) {
                double w = x[r][m] / xs[r];
                if (w == 0) continue;
                for (int s = 0; s < n; s++) { double N = th[s][m] * (em[m] + es[m]) - (s == r ? es[m] : 0); A[r][s] -= w * N; B[r] += w * N * T[s][m]; }
            }
        }
        p = new LUDecomposition(new Array2DRowRealMatrix(A, false)).getSolver().solve(new ArrayRealVector(B, false)).toArray();
        dx = new double[n][n]; dq = new double[n]; cs = new double[n]; ps = new double[n]; tr = new double[n];
        for (int m = 0; m < n; m++) {
            double P = 0;
            for (int s = 0; s < n; s++) P += th[s][m] * (p[s] + T[s][m]);
            for (int r = 0; r < n; r++) {
                double q = (em[m] + es[m]) * P - es[m] * (p[r] + T[r][m]);
                dx[r][m] = q;
                tr[m] += x[r][m] * ((1 + p[r]) * (1 + q) * t1[r][m] - t0[r][m]);
            }
            cs[m] = -sp[m] * (P + 0.5 * em[m] * P * P);             // the area under demand; the printed formula has the wrong sign on the triangle when P rises
        }
        for (int r = 0; r < n; r++) { dq[r] = ex[r] * p[r]; ps[r] = xs[r] * p[r] * (1 + ex[r] * p[r] / 2); }
    }

    private void need() { if (p == null) throw new IllegalStateException("Change a tariff first: free(\"" + c[0] + " " + c[Math.min(1, c.length - 1)] + "\")."); }

    /** One row per country: price of its exports (% change), exports (volume, %), producers, consumers, duties and welfare in the units of trade. */
    public Table table() {
        need();
        int n = c.length;
        double[] w = new double[n], P = new double[n], Q = new double[n];
        for (int i = 0; i < n; i++) { w[i] = ps[i] + cs[i] + tr[i]; P[i] = 100 * p[i]; Q[i] = 100 * dq[i]; }
        return Cols.nice(Table.create("GSIM", StringColumn.create("country", c), DoubleColumn.create("price", P), DoubleColumn.create("exports", Q), DoubleColumn.create("producers", ps), DoubleColumn.create("consumers", cs), DoubleColumn.create("duties", tr), DoubleColumn.create("welfare", w)));
    }

    /** One row per flow: exporter, importer, trade, tariff, new_tariff, volume (% change) and value (% change, at world prices). */
    public Table trade() {
        need();
        StringColumn a = StringColumn.create("exporter"), b = StringColumn.create("importer");
        DoubleColumn v = DoubleColumn.create("trade"), r = DoubleColumn.create("tariff"), s = DoubleColumn.create("new_tariff"), q = DoubleColumn.create("volume"), w = DoubleColumn.create("value");
        for (int i = 0; i < c.length; i++) for (int j = 0; j < c.length; j++) if (x[i][j] > 0) {
            a.append(c[i]); b.append(c[j]); v.append(x[i][j]); r.append(100 * t0[i][j]); s.append(100 * t1[i][j]); q.append(100 * dx[i][j]); w.append(100 * ((1 + dx[i][j]) * (1 + p[i]) - 1));
        }
        return Cols.nice(Table.create("Trade after the change", a, b, v, r, s, q, w));
    }

    /** One number for a country: get("ZMB", "welfare"). Columns as in {@link #table()}. */
    public double get(String country, String column) { return Cols.num(table(), column)[at(country)]; }

    /** Prints prices, exports and welfare by country. */
    public void summary() {
        need();
        int n = c.length;
        String[][] r = new String[n + 1][];
        double[] s = new double[4];
        for (int i = 0; i < n; i++) {
            double w = ps[i] + cs[i] + tr[i];
            r[i] = new String[]{c[i], Out.f(100 * p[i], 2), Out.f(100 * dq[i], 2), Exports.big(ps[i]), Exports.big(cs[i]), Exports.big(tr[i]), Exports.big(w)};
            s[0] += ps[i]; s[1] += cs[i]; s[2] += tr[i]; s[3] += w;
        }
        r[n] = new String[]{"all", "", "", Exports.big(s[0]), Exports.big(s[1]), Exports.big(s[2]), Exports.big(s[3])};
        StringBuilder o = new StringBuilder(Out.title("Tariff changes in a world market (GSIM)")).append('\n').append(Out.kv("reform", what)).append('\n').append(Out.kv("elasticities", span("demand", em) + ", " + span("supply", ex) + ", " + span("substitution", es))).append('\n');
        o.append(Out.block(new String[]{"country", "price, %", "exports, %", "producers", "consumers", "duties", "welfare"}, r, new boolean[]{false, true, true, true, true, true, true}, 2)).append('\n');
        o.append(Out.reading("Price is the world price of the country's product and exports are its volume. Welfare adds the gains of producers and buyers and the change in duties."));
        Out.print(o);
    }

    private static String span(String n, double[] v) { double a = Arrays.stream(v).min().orElse(0), b = Arrays.stream(v).max().orElse(0); return n + " " + (a == b ? Out.f(a, 2) : Out.f(a, 2) + " to " + Out.f(b, 2)); }
}
