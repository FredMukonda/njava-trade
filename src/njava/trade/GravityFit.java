package njava.trade;

import njava.Out;
import org.hipparchus.distribution.continuous.ChiSquaredDistribution;
import org.hipparchus.distribution.continuous.NormalDistribution;
import org.hipparchus.distribution.continuous.TDistribution;
import tech.tablesaw.api.*;

import java.util.*;

/** An estimated gravity model. Get one from {@link Gravity#ppml} or {@link Gravity#ols}. */
public final class GravityFit {
    /** The estimator: "PPML", "OLS" (log of trade) or "LINEAR". */
    public final String method;
    /** The regressors that were kept, their coefficients and standard errors. */
    public final String[] names;
    public final double[] b, se;
    /** Covariance matrix of the coefficients. */
    public final double[][] V;
    /** Observations used, clusters, R-squared (for PPML the squared correlation of trade and its fit). */
    public final int n, clusters;
    public final double r2;
    /** Regressors left out because the fixed effects or other regressors already cover them. */
    public final List<String> dropped = new ArrayList<>();

    final Gravity g;
    final String spec, effects, cluster;
    final List<Gravity.Term> terms = new ArrayList<>();
    final int[] rows;                           // rows of the data used
    final double[] y, mu, eta, xb;              // dependent variable, fit, linear index, and the part of it from the regressors
    final Absorb fe;
    final boolean constant;
    final int iterations, separated;

    GravityFit(Gravity g, String method, String spec, String effects, String cluster) { this(g, method, spec, effects, cluster, null, null); }

    /** extra: one more regressor given by its values (for RESET). */
    GravityFit(Gravity g, String method, String spec, String effects, String cluster, String extraName, double[] extra) {
        this.g = g; this.method = method; this.spec = spec; this.effects = effects == null ? "" : effects.strip(); this.cluster = cluster == null ? "" : cluster.strip();
        boolean ppml = method.equals("PPML"), logs = method.equals("OLS");
        List<Gravity.Term> all = g.terms(spec);
        List<double[]> xs = new ArrayList<>();
        List<String> nm = new ArrayList<>();
        for (Gravity.Term t : all) { xs.add(t.values(g, null)); nm.add(t.name()); }
        if (extra != null) { xs.add(extra); nm.add(extraName); }
        String[] fx = Cols.words(this.effects);
        List<int[]> ids = new ArrayList<>();
        for (String f : fx) ids.add(g.groups(f));
        constant = fx.length == 0;
        if (constant) { xs.add(ones(g.from.length)); nm.add("constant"); }

        boolean[] use = new boolean[g.from.length];
        for (int i = 0; i < use.length; i++) {
            use[i] = !Double.isNaN(g.trade[i]) && (logs ? g.trade[i] > 0 : !ppml || g.trade[i] >= 0);
            for (double[] x : xs) if (Double.isNaN(x[i]) || Double.isInfinite(x[i])) use[i] = false;
        }
        int sep = 0;
        if (ppml) for (boolean again = true; again; ) {         // effects whose trade is all zero have no finite estimate
            again = false;
            for (int[] id : ids) {
                Map<Integer, Double> s = new HashMap<>();
                for (int i = 0; i < use.length; i++) if (use[i]) s.merge(id[i], g.trade[i], Double::sum);
                for (int i = 0; i < use.length; i++) if (use[i] && s.get(id[i]) == 0) { use[i] = false; sep++; again = true; }
            }
        }
        separated = sep;
        rows = java.util.stream.IntStream.range(0, use.length).filter(i -> use[i]).toArray();
        n = rows.length;
        if (n <= xs.size()) throw new IllegalArgumentException("Only " + n + " usable observations for " + xs.size() + " regressors. Check for missing values in: " + spec + ".");
        y = new double[n];
        for (int i = 0; i < n; i++) y[i] = logs ? Math.log(g.trade[rows[i]]) : g.trade[rows[i]];
        List<int[]> sub = new ArrayList<>();
        for (int[] id : ids) sub.add(pick(id));
        fe = new Absorb(n, sub);
        double[][] X = new double[xs.size()][];
        for (int j = 0; j < X.length; j++) { X[j] = new double[n]; for (int i = 0; i < n; i++) X[j][i] = xs.get(j)[rows[i]]; }

        // which regressors are identified
        double[] w = ones(n);
        fe.weights(w);
        double[][] R = new double[X.length][];
        for (int j = 0; j < X.length; j++) R[j] = fe.residual(X[j], 1e-10);
        List<Integer> keep = new ArrayList<>();
        List<double[]> basis = new ArrayList<>();
        for (int j : order(nm)) {
            double[] r = R[j].clone();
            double norm = dot(X[j], X[j], null);
            for (int pass = 0; pass < 2; pass++) for (double[] q : basis) { double c = dot(r, q, null); for (int i = 0; i < n; i++) r[i] -= c * q[i]; }
            double s = dot(r, r, null);
            if (s <= 1e-12 * Math.max(norm, 1e-300) || norm == 0) { dropped.add(nm.get(j)); continue; }
            for (int i = 0; i < n; i++) r[i] /= Math.sqrt(s);
            basis.add(r); keep.add(j);
        }
        Collections.sort(keep);
        int k = keep.size();
        if (k == 0 && !nm.isEmpty()) throw new IllegalArgumentException("The fixed effects (" + effects + ") already explain every regressor: " + String.join(", ", nm) + ". Use fewer fixed effects or regressors that vary within them.");
        names = new String[k];
        double[][] Z = new double[k][];
        for (int a = 0; a < k; a++) { int j = keep.get(a); names[a] = nm.get(j); Z[a] = X[j]; if (j < all.size()) terms.add(all.get(j)); }

        double[] beta = new double[k], e = new double[n], m = new double[n], res;
        double[][] D = new double[k][];
        int it = 0;
        if (!ppml) {
            for (int a = 0; a < k; a++) D[a] = fe.residual(Z[a], 1e-12);
            double[] yd = fe.residual(y, 1e-12);
            beta = solve(cross(D, null), times(D, yd, null));
            res = yd.clone();
            for (int a = 0; a < k; a++) for (int i = 0; i < n; i++) res[i] -= beta[a] * D[a][i];
            for (int i = 0; i < n; i++) { e[i] = y[i] - res[i]; m[i] = e[i]; }
        } else {
            double mean = Arrays.stream(y).average().orElse(1);
            for (int i = 0; i < n; i++) { m[i] = (y[i] + mean) / 2; e[i] = Math.log(m[i]); }
            double dev = Double.MAX_VALUE;
            for (it = 1; it <= 500; it++) {
                fe.weights(m);
                double[] z = new double[n];
                for (int i = 0; i < n; i++) z[i] = e[i] + (y[i] - m[i]) / m[i];
                double tol = it < 6 ? 1e-8 : 1e-11;
                double[] zd = fe.residual(z, tol);
                for (int a = 0; a < k; a++) D[a] = fe.residual(Z[a], tol);
                beta = solve(cross(D, m), times(D, zd, m));
                double nd = 0;
                for (int i = 0; i < n; i++) {
                    double r = zd[i];
                    for (int a = 0; a < k; a++) r -= beta[a] * D[a][i];
                    e[i] = Math.max(-300, Math.min(300, z[i] - r));
                    m[i] = Math.max(Math.exp(e[i]), 1e-290);
                    nd += 2 * ((y[i] > 0 ? y[i] * Math.log(y[i] / m[i]) : 0) - (y[i] - m[i]));
                }
                boolean done = it > 6 && Math.abs(nd - dev) <= 1e-11 * (Math.abs(nd) + 0.1);
                dev = nd;
                if (done) break;
            }
            if (it > 500) System.out.println("Warning: PPML has not settled after 500 rounds. A regressor may predict zero trade perfectly.");
            res = new double[n];
            for (int i = 0; i < n; i++) res[i] = y[i] - m[i];
            fe.weights(m);
            for (int a = 0; a < k; a++) D[a] = fe.residual(Z[a], 1e-11);
        }
        iterations = it;
        b = beta; eta = e; mu = m;
        xb = new double[n];
        for (int a = 0; a < k; a++) for (int i = 0; i < n; i++) xb[i] += b[a] * Z[a][i];

        // sandwich covariance; Stata's small-sample factors
        double[][] A = inverse(cross(D, ppml ? m : null));
        int[] cl = this.cluster.isEmpty() ? null : renumber(pick(g.groups(this.cluster)));
        int G = cl == null ? n : Arrays.stream(cl).max().orElse(0) + 1;
        double[][] S = new double[G][k];
        for (int i = 0; i < n; i++) for (int a = 0; a < k; a++) S[cl == null ? i : cl[i]][a] += D[a][i] * res[i];
        double[][] B = new double[k][k];
        for (double[] s : S) for (int a = 0; a < k; a++) for (int c = 0; c < k; c++) B[a][c] += s[a] * s[c];
        double adj = (double) G / (G - 1);
        if (!ppml) { int K = k + fe.rank(); adj = cl == null ? (double) n / (n - K) : adj * (n - 1) / (n - K); }
        V = new double[k][k];
        for (int a = 0; a < k; a++) for (int c = 0; c < k; c++) { double s = 0; for (int p = 0; p < k; p++) for (int q = 0; q < k; q++) s += A[a][p] * B[p][q] * A[q][c]; V[a][c] = adj * s; }
        se = new double[k];
        for (int a = 0; a < k; a++) se[a] = Math.sqrt(V[a][a]);
        clusters = cl == null ? 0 : G;
        double my = 0, mm = 0;
        for (int i = 0; i < n; i++) { my += y[i] / n; mm += m[i] / n; }
        double sy = 0, sm = 0, sc = 0;
        for (int i = 0; i < n; i++) { sy += (y[i] - my) * (y[i] - my); sm += (m[i] - mm) * (m[i] - mm); sc += (y[i] - my) * (m[i] - mm); }
        r2 = sc * sc / (sy * sm);
    }

    // ------------------------------------------------------------------ small linear algebra

    private static double[] ones(int n) { double[] v = new double[n]; Arrays.fill(v, 1); return v; }
    private int[] pick(int[] v) { int[] r = new int[rows.length]; for (int i = 0; i < r.length; i++) r[i] = v[rows[i]]; return r; }
    private static int[] renumber(int[] v) { Map<Integer, Integer> m = new HashMap<>(); int[] r = new int[v.length]; for (int i = 0; i < r.length; i++) { Integer c = m.get(v[i]); if (c == null) { c = m.size(); m.put(v[i], c); } r[i] = c; } return r; }
    /** The constant is considered first, so that it is not the one dropped. */
    private static int[] order(List<String> nm) { int k = nm.size(); int[] o = new int[k]; boolean c = k > 0 && nm.get(k - 1).equals("constant"); for (int i = 0; i < k; i++) o[i] = c ? (i == 0 ? k - 1 : i - 1) : i; return o; }
    private static double dot(double[] a, double[] b, double[] w) { double s = 0; for (int i = 0; i < a.length; i++) s += (w == null ? 1 : w[i]) * a[i] * b[i]; return s; }
    private static double[][] cross(double[][] D, double[] w) { int k = D.length; double[][] A = new double[k][k]; for (int a = 0; a < k; a++) for (int c = 0; c <= a; c++) A[a][c] = A[c][a] = dot(D[a], D[c], w); return A; }
    private static double[] times(double[][] D, double[] z, double[] w) { double[] v = new double[D.length]; for (int a = 0; a < v.length; a++) v[a] = dot(D[a], z, w); return v; }

    static double[][] inverse(double[][] A) {
        int k = A.length;
        if (k == 0) return new double[0][0];
        double[] d = new double[k];                             // scaled, so that units do not matter
        for (int i = 0; i < k; i++) d[i] = Math.sqrt(A[i][i]);
        double[][] C = new double[k][k];
        for (int i = 0; i < k; i++) for (int j = 0; j < k; j++) C[i][j] = A[i][j] / d[i] / d[j];
        double[][] I = new org.hipparchus.linear.LUDecomposition(new org.hipparchus.linear.Array2DRowRealMatrix(C, false)).getSolver().getInverse().getData();
        for (int i = 0; i < k; i++) for (int j = 0; j < k; j++) I[i][j] /= d[i] * d[j];
        return I;
    }

    private static double[] solve(double[][] A, double[] v) {
        double[][] I = inverse(A);
        double[] x = new double[v.length];
        for (int i = 0; i < x.length; i++) for (int j = 0; j < x.length; j++) x[i] += I[i][j] * v[j];
        return x;
    }

    // ------------------------------------------------------------------ reading the results

    int index(String name) {
        for (int i = 0; i < names.length; i++) if (names[i].equalsIgnoreCase(name)) return i;
        throw new IllegalArgumentException("The model has no coefficient \"" + name + "\". It has: " + String.join(", ", names) + (dropped.isEmpty() ? "" : " (dropped: " + String.join(", ", dropped) + ")") + ".");
    }

    /** One coefficient, by name: coef("RTA"). */
    public double coef(String name) { return b[index(name)]; }

    /** Its standard error. */
    public double stdErr(String name) { return se[index(name)]; }

    /** Its two-sided p-value: normal for PPML, Student t for least squares. */
    public double pValue(String name) { int i = index(name); return p(b[i] / se[i]); }

    private double p(double t) {
        if (Double.isNaN(t)) return Double.NaN;
        double a = Math.abs(t);
        return 2 * (1 - (method.equals("PPML") ? new NormalDistribution().cumulativeProbability(a) : new TDistribution(clusters > 0 ? clusters - 1 : n - names.length).cumulativeProbability(a)));
    }

    /** An estimate made from coefficients, with its standard error by the delta method. */
    public record Estimate(String name, double value, double se, double p) {
        @Override public String toString() { return name + " = " + Out.f(value, 5) + "  (" + (Double.isNaN(se) ? "" : "s.e. " + Out.f(se, 5) + ", ") + "prob. " + Out.f(p, 4) + ")"; }
    }

    private Estimate estimate(String name, double v, double[] d) {
        double s = 0;
        for (int i = 0; i < d.length; i++) for (int j = 0; j < d.length; j++) s += d[i] * V[i][j] * d[j];
        s = Math.sqrt(s);
        return new Estimate(name, v, s, p(v / s));
    }

    /** The sum of some coefficients: sum("RTA RTA_LAG4 RTA_LAG8") is the whole effect of an agreement that phases in. */
    public Estimate sum(String coefs) {
        double[] d = new double[b.length];
        double v = 0;
        for (String c : Cols.words(coefs)) { int i = index(c); d[i] += 1; v += b[i]; }
        return estimate("sum of " + coefs.strip(), v, d);
    }

    /** The change from one coefficient to another in percent: change("ln(DIST)@1986", "ln(DIST)@2006"). */
    public Estimate change(String first, String last) {
        int i = index(first), j = index(last);
        double[] d = new double[b.length];
        d[j] = 100 / b[i]; d[i] = -100 * b[j] / (b[i] * b[i]);
        return estimate("% change, " + first + " to " + last, 100 * (b[j] - b[i]) / b[i], d);
    }

    /** What a coefficient, or the sum of several, does to trade in percent: 100 (exp(b) - 1). For 0/1 variables. */
    public Estimate percent(String coefs) {
        Estimate s = sum(coefs);
        double k = 100 * Math.exp(s.value);
        return new Estimate("% effect on trade of " + coefs.strip(), 100 * (Math.exp(s.value) - 1), k * s.se, s.p);
    }

    /** The tariff, in percent, that would move trade as much as a coefficient does, given the elasticity of substitution. */
    public Estimate tariffEquivalent(String coefs, double sigma) {
        if (!(sigma > 1)) throw new IllegalArgumentException("sigma, the elasticity of substitution, must be above 1.");
        Estimate s = sum(coefs);
        double x = Math.exp(s.value / -sigma);
        return new Estimate("tariff equivalent of " + coefs.strip() + ", %", 100 * (x - 1), 100 * x / sigma * s.se, s.p);
    }

    /** RESET test: adds the squared fit to the model. A low p-value says the form of the model is wrong. */
    public Estimate reset() {
        double[] q = new double[g.from.length];
        Arrays.fill(q, Double.NaN);
        for (int i = 0; i < n; i++) q[rows[i]] = eta[i] * eta[i];
        GravityFit f = new GravityFit(g, method, spec, effects, cluster, "fit^2", q);
        int i = f.index("fit^2");
        double w = f.b[i] * f.b[i] / f.V[i][i];
        return new Estimate("RESET, chi2(1)", w, Double.NaN, method.equals("PPML") ? 1 - new ChiSquaredDistribution(1).cumulativeProbability(w) : f.p(Math.sqrt(w)));
    }

    /** The coefficients as a table: name, coef, se, t, p. */
    public Table table() {
        double[] t = new double[b.length], p = new double[b.length];
        for (int i = 0; i < t.length; i++) { t[i] = b[i] / se[i]; p[i] = p(t[i]); }
        return Table.create(method, StringColumn.create("name", names), DoubleColumn.create("coef", b), DoubleColumn.create("se", se), DoubleColumn.create("t", t), DoubleColumn.create("p", p));
    }

    /** The data used with the fitted trade: exporter, importer, year, trade, fitted. */
    public Table fitted() {
        StringColumn a = StringColumn.create("exporter"), c = StringColumn.create("importer");
        double[] yv = new double[n], tv = new double[n], fv = new double[n];
        for (int i = 0; i < n; i++) { int r = rows[i]; a.append(g.from[r]); c.append(g.to[r]); yv[i] = g.year[r]; tv[i] = g.trade[r]; fv[i] = method.equals("OLS") ? Math.exp(mu[i]) : mu[i]; }
        return Table.create("Fitted trade", a, c, DoubleColumn.create("year", yv), DoubleColumn.create("trade", tv), DoubleColumn.create("fitted", fv));
    }

    private String title() { return switch (method) { case "PPML" -> "Gravity model, PPML"; case "OLS" -> "Gravity model, least squares in logs"; default -> "Gravity model, least squares"; }; }

    @Override public String toString() { return method + " gravity model, " + n + " observations, " + names.length + " coefficients (type m.summary() for details)"; }

    /** Prints the estimates. */
    public void summary() {
        StringBuilder o = new StringBuilder(Out.title(title())).append('\n');
        o.append(Out.kv("dependent", (method.equals("OLS") ? "ln(" + g.tr + ")" : g.tr), "observations", "" + n)).append('\n');
        o.append(Out.kv("std. errors", cluster.isEmpty() ? "robust" : "clustered by " + cluster, cluster.isEmpty() ? "" : "clusters", cluster.isEmpty() ? "" : "" + clusters)).append('\n');
        o.append(Out.kv("fixed effects", effects.isEmpty() ? "none" : effects.replaceAll("[\\s,;]+", ", "))).append('\n');
        o.append(Out.section("Coefficients")).append('\n');
        String[][] c = new String[b.length][];
        for (int i = 0; i < c.length; i++) c[i] = new String[]{names[i], Out.f(b[i], 5), Out.f(se[i], 5), Out.f(b[i] / se[i], 3), Out.f(p(b[i] / se[i]), 4), Out.stars(p(b[i] / se[i]))};
        o.append(Out.block(new String[]{"", "Coef.", "Std.Err.", method.equals("PPML") ? "z-ratio" : "t-ratio", "Prob.", ""}, c, new boolean[]{false, true, true, true, true, false}, 1));
        o.append(Out.kv("R-sq", Out.f(r2, 4), method.equals("PPML") ? "rounds" : "", method.equals("PPML") ? "" + iterations : "")).append('\n');
        if (!dropped.isEmpty()) o.append(Out.reading("Left out, because the fixed effects or other regressors cover them: " + String.join(", ", dropped) + ".")).append('\n');
        if (separated > 0) o.append(Out.reading(separated + " observations left out: their pair or country never trades, so its effect has no estimate.")).append('\n');
        for (int i = 0; i < b.length; i++) if (names[i].matches("(?i)ln\\([A-Za-z_0-9]*dist[A-Za-z_0-9]*\\)") && p(b[i] / se[i]) < 0.1)
            o.append(Out.reading("10% more distance goes with " + String.format(Locale.US, "%.1f%% %s", Math.abs(100 * (Math.pow(1.1, b[i]) - 1)), b[i] < 0 ? "less" : "more") + " trade.")).append('\n');
        o.append(Out.end()).append('\n').append(Out.starsKey());
        Out.print(o);
    }

    /** Several fits side by side: coefficient over (standard error). */
    static void compare(String headings, GravityFit... fits) {
        LinkedHashSet<String> all = new LinkedHashSet<>();
        for (GravityFit f : fits) for (String s : f.names) if (!s.equals("constant")) all.add(s);
        for (GravityFit f : fits) if (f.constant) all.add("constant");
        String[] h = headings == null ? null : headings.split("\\s*,\\s*");
        if (h != null && h.length != fits.length) throw new IllegalArgumentException("Give " + fits.length + " headings separated by commas, one for each model.");
        String[] head = new String[fits.length + 1];
        boolean[] right = new boolean[head.length];
        head[0] = "";
        for (int j = 0; j < fits.length; j++) { head[j + 1] = "(" + (j + 1) + ") " + (h == null ? fits[j].method : h[j]); right[j + 1] = true; }
        List<String[]> r = new ArrayList<>();
        for (String s : all) {
            String[] a = new String[head.length], c = new String[head.length];
            a[0] = s; c[0] = "";
            for (int j = 0; j < fits.length; j++) {
                int i = Arrays.asList(fits[j].names).indexOf(s);
                a[j + 1] = i < 0 ? "" : Out.f(fits[j].b[i], 3) + " " + Out.pad(Out.stars(fits[j].p(fits[j].b[i] / fits[j].se[i])), 3, false);
                c[j + 1] = i < 0 ? "" : "(" + Out.f(fits[j].se[i], 3) + ")   ";
            }
            r.add(a); r.add(c);
        }
        String[] nn = new String[head.length], rr = new String[head.length];
        nn[0] = "observations"; rr[0] = "R-sq";
        for (int j = 0; j < fits.length; j++) { nn[j + 1] = fits[j].n + "    "; rr[j + 1] = Out.f(fits[j].r2, 3) + "    "; }
        r.add(nn); r.add(rr);
        StringBuilder o = new StringBuilder(Out.title("Gravity models side by side")).append('\n');
        o.append(Out.block(head, r.toArray(new String[0][]), right, 1));
        for (int j = 0; j < fits.length; j++)
            o.append("(" + (j + 1) + ") " + fits[j].method + "; effects: " + (fits[j].effects.isEmpty() ? "none" : fits[j].effects.replaceAll("[\\s,;]+", ", "))).append('\n');
        o.append(Out.end()).append('\n').append("standard errors in brackets; ").append(Out.starsKey());
        Out.print(o);
    }

    // ------------------------------------------------------------------ general equilibrium

    /** The baseline for a general equilibrium experiment, from a model of one year with exporter and importer effects. */
    public TradeGE baseline() {
        if (Arrays.stream(rows).map(i -> g.year[i]).distinct().count() > 1) throw new IllegalArgumentException("This model covers several years: use baseline(year, terms), for example baseline(1994, \"ln(DIST) CNTG LANG CLNY\").");
        return TradeGE.of(this, null, null);
    }

    /**
     * The baseline for a general equilibrium experiment in one year, from a panel with exporter-year, importer-year and pair
     * effects. The pair effects are the trade costs; for pairs that never trade they are filled in by a second regression of
     * trade costs on these terms, as in Anderson and Yotov.
     */
    public TradeGE baseline(int year, String terms) { return TradeGE.of(this, year, terms); }
}
