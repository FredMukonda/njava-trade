package njava.trade;

import njava.Out;
import tech.tablesaw.api.*;

import java.util.*;

/**
 * A tariff schedule: averages, peaks, dispersion, bound rates, and cuts. All rates are in %.
 *
 * <pre>
 *   Tariffs s = Tariffs.of(t);          // columns product and tariff; imports, bound and a grouping are optional
 *   s.summary();                        // simple and weighted average, peaks, duty-free lines
 *   s.by("chapter");                    // the same by group
 *   s.swiss(25).summary();              // after a Swiss-formula cut
 *   Tariffs.effectiveProtection(15, new double[]{10}, new double[]{0.6});     // 22.5
 * </pre>
 */
public final class Tariffs {
    private final Table t;
    private final String col;
    private final double[] rate, imports, bound;

    private Tariffs(Table t, String col) {
        this.t = t; this.col = col;
        rate = Cols.num(t, col);
        String m = Cols.find(t, "imports", "import", "trade", "value"), b = Cols.find(t, "bound", "bound_rate", "bound_tariff");
        imports = m == null || m.equals(col) ? null : Cols.num(t, m);
        bound = b == null ? null : Cols.num(t, b);
    }

    /** A schedule from a table with a column tariff (also: rate, mfn, applied, duty, ahs) and one row per product. */
    public static Tariffs of(Table t) { return new Tariffs(t, Cols.need(t, "tariff", "tariff", "rate", "mfn", "applied", "ahs", "duty", "tariff_rate")); }

    /** A schedule whose rates are in this column. */
    public static Tariffs of(Table t, String column) { return new Tariffs(t, Cols.need(t, "tariff", column)); }

    /** The table. */
    public Table table() { return t; }

    private Tariffs with(double[] r) { Table c = t.copy(); Cols.put(c, col, r); return new Tariffs(c, col); }

    // ------------------------------------------------------------------ formulas

    /** Simple average. */
    public static double average(double... rates) { double s = 0; int n = 0; for (double r : rates) if (!Double.isNaN(r)) { s += r; n++; } return s / n; }

    /** Average weighted by imports. High tariffs keep imports out, so this understates protection. */
    public static double weighted(double[] rates, double[] imports) {
        if (rates.length != imports.length) throw new IllegalArgumentException("Rates and imports need the same length.");
        double s = 0, w = 0;
        for (int i = 0; i < rates.length; i++) if (!Double.isNaN(rates[i]) && !Double.isNaN(imports[i])) { s += rates[i] * imports[i]; w += imports[i]; }
        return s / w;
    }

    /** The % rate equal to a specific tariff (money per unit), at a unit price before the tariff. */
    public static double adValorem(double perUnit, double price) { return 100 * perUnit / price; }

    /**
     * Effective protection, %: the rise in value added that tariffs on a product and on its inputs bring. inputShares are the
     * shares of each input in the product's value at world prices. For an exporter without protection, the first rate is 0.
     */
    public static double effectiveProtection(double tariff, double[] inputTariffs, double[] inputShares) {
        double c = 0, a = 0;
        for (int i = 0; i < inputShares.length; i++) { c += inputShares[i] * inputTariffs[i]; a += inputShares[i]; }
        if (a >= 1) throw new IllegalArgumentException("Input shares add up to " + Out.f(a, 2) + ". They must stay below 1, or there is no value added.");
        return (tariff - c) / (1 - a);
    }

    /** The tariff equivalent of non-tariff measures from prices, %: what is left of the gap between domestic and world price after tariff and transport (both in %). */
    public static double priceGap(double domesticPrice, double worldPrice, double tariff, double transport) { return 100 * (domesticPrice / worldPrice - 1) - tariff - transport; }

    /** Share of products with a non-tariff measure, %. */
    public static double frequency(boolean... affected) { int n = 0; for (boolean b : affected) if (b) n++; return 100.0 * n / affected.length; }

    /** Share of imports under a non-tariff measure, %. */
    public static double coverage(boolean[] affected, double[] imports) { double s = 0; for (int i = 0; i < affected.length; i++) if (affected[i]) s += imports[i]; return 100 * s / Cols.sum(imports); }

    /**
     * Trade restrictiveness: the one rate that, put on all products, would leave total imports as they are now. Weights are
     * imports times their demand elasticities (in size).
     */
    public static double restrictiveness(double[] rates, double[] imports, double[] elasticities) {
        double s = 0, w = 0;
        for (int i = 0; i < rates.length; i++) { double e = Math.abs(elasticities[i]) * imports[i]; if (Double.isNaN(e) || Double.isNaN(rates[i])) continue; s += e * rates[i]; w += e; }
        return s / w;
    }

    /**
     * Relative preference margin, %: how much better a country's exports are treated than those of its competitors. For each of
     * its products: its exports, the tariff its competitors face on average, and its own tariff.
     */
    public static double preferenceMargin(double[] exports, double[] competitors, double[] own) {
        double s = 0;
        for (int i = 0; i < exports.length; i++) s += exports[i] * ((1 + competitors[i] / 100) / (1 + own[i] / 100) - 1);
        return 100 * s / Cols.sum(exports);
    }

    // ------------------------------------------------------------------ cuts

    /** All rates cut by a percentage: cut(30) leaves 70% of each. */
    public Tariffs cut(double percent) { return with(Arrays.stream(rate).map(r -> r * (1 - percent / 100)).toArray()); }

    /** No rate above a ceiling. */
    public Tariffs cap(double ceiling) { return with(Arrays.stream(rate).map(r -> Math.min(r, ceiling)).toArray()); }

    /** The Swiss formula, a*t/(a + t): high rates fall most and none stays above a. Bound rates are cut when the table has them, and applied rates follow only where they would exceed the new bound. */
    public Tariffs swiss(double a) {
        double[] r = new double[rate.length], b = bound == null ? null : new double[rate.length];
        for (int i = 0; i < r.length; i++) {
            double base = b == null || Double.isNaN(bound[i]) ? rate[i] : bound[i], cut = a * base / (a + base);
            r[i] = b == null || Double.isNaN(bound[i]) ? cut : Math.min(rate[i], cut);
            if (b != null) b[i] = Double.isNaN(bound[i]) ? Double.NaN : cut;
        }
        Tariffs n = with(r);
        if (b == null) return n;
        Cols.put(n.t, Cols.find(t, "bound", "bound_rate", "bound_tariff"), b);
        return new Tariffs(n.t, col);
    }

    // ------------------------------------------------------------------ profile

    private static final String[] WHAT = {"lines", "average", "weighted", "std_dev", "minimum", "maximum", "duty_free", "peaks_15", "peaks_3x", "bound", "bound_average", "water", "revenue"};

    private double[] profile(List<Integer> at) {
        double[] r = at.stream().mapToDouble(i -> rate[i]).filter(v -> !Double.isNaN(v)).toArray();
        double m = average(r), v = 0, free = 0, p15 = 0, p3 = 0, n = r.length;
        for (double x : r) { v += (x - m) * (x - m); if (x == 0) free++; if (x > 15) p15++; if (x > 3 * m) p3++; }
        double w = imports == null ? Double.NaN : weighted(at.stream().mapToDouble(i -> rate[i]).toArray(), at.stream().mapToDouble(i -> imports[i]).toArray());
        double rev = 0, nb = 0, sb = 0, wat = 0;
        for (int i : at) {
            if (imports != null && !Double.isNaN(rate[i]) && !Double.isNaN(imports[i])) rev += rate[i] / 100 * imports[i];
            if (bound != null && !Double.isNaN(bound[i])) { nb++; sb += bound[i]; if (!Double.isNaN(rate[i])) wat += bound[i] - rate[i]; }
        }
        return new double[]{n, m, w, Math.sqrt(v / n), Arrays.stream(r).min().orElse(Double.NaN), Arrays.stream(r).max().orElse(Double.NaN), 100 * free / n, 100 * p15 / n, 100 * p3 / n,
                bound == null ? Double.NaN : 100 * nb / at.size(), nb == 0 ? Double.NaN : sb / nb, nb == 0 ? Double.NaN : wat / nb, imports == null ? Double.NaN : rev};
    }

    private List<Integer> rows() { List<Integer> l = new ArrayList<>(); for (int i = 0; i < rate.length; i++) if (!Double.isNaN(rate[i])) l.add(i); if (l.isEmpty()) throw new IllegalArgumentException("No tariffs in the column " + col + "."); return l; }

    /** One number of the summary: get("average"), get("weighted"), get("peaks_15"), get("duty_free"), get("water"), get("revenue") ... */
    public double get(String what) {
        int k = List.of(WHAT).indexOf(what);
        if (k < 0) throw new IllegalArgumentException("No \"" + what + "\". Choose from: " + String.join(" ", WHAT) + ".");
        return profile(rows())[k];
    }

    /** Prints the profile of the schedule. */
    public void summary() {
        double[] p = profile(rows());
        StringBuilder o = new StringBuilder(Out.title("Tariff profile")).append('\n');
        o.append(Out.kv("tariff lines", Out.f(p[0], 0), "duty free", Out.f(p[6], 1) + "%")).append('\n');
        o.append(Out.kv("simple average", Out.f(p[1], 2) + "%", "weighted average", Double.isNaN(p[2]) ? "needs imports" : Out.f(p[2], 2) + "%")).append('\n');
        o.append(Out.kv("lowest, highest", Out.f(p[4], 1) + ", " + Out.f(p[5], 1), "std. deviation", Out.f(p[3], 2))).append('\n');
        o.append(Out.kv("above 15%", Out.f(p[7], 1) + "% of lines", "above 3 averages", Out.f(p[8], 1) + "% of lines")).append('\n');
        if (!Double.isNaN(p[10])) o.append(Out.kv("bound lines", Out.f(p[9], 1) + "%", "average bound", Out.f(p[10], 2) + "%")).append('\n').append(Out.kv("bound - applied", Out.f(p[11], 2) + " points")).append('\n');
        if (!Double.isNaN(p[12])) o.append(Out.kv("duties at full rate", Exports.big(p[12]))).append('\n');
        if (p[2] < p[1] - 0.05) o.append(Out.reading("The weighted average is below the simple one: products with high tariffs are imported less."));
        else if (p[2] > p[1] + 0.05) o.append(Out.reading("The weighted average is above the simple one: more is imported of the products with high tariffs."));
        Out.print(o);
    }

    /** The same numbers for each value of a column, highest average first, as a table. */
    public Table byTable(String column) {
        String c = Cols.need(t, "group", column);
        String[] g = Cols.text(t, c);
        Map<String, List<Integer>> m = new TreeMap<>();
        for (int i : rows()) m.computeIfAbsent(g[i], k -> new ArrayList<>()).add(i);
        Table r = Table.create("Tariffs by " + c, StringColumn.create(c, m.keySet()));
        double[][] v = new double[WHAT.length][m.size()];
        int j = 0;
        for (List<Integer> l : m.values()) { double[] p = profile(l); for (int k = 0; k < p.length; k++) v[k][j] = p[k]; j++; }
        for (int k = 0; k < WHAT.length; k++) if (!(Arrays.stream(v[k]).allMatch(Double::isNaN))) r.addColumns(DoubleColumn.create(WHAT[k], v[k]));
        return Cols.nice(r.sortDescendingOn("average"));
    }

    /** Prints averages, peaks and duty-free lines for each value of a column. */
    public void by(String column) {
        Table b = byTable(column);
        String[] n = Cols.text(b, b.columnNames().get(0));
        List<String> h = new ArrayList<>(List.of(column, "lines", "average, %"));
        List<String> k = new ArrayList<>(List.of("lines", "average"));
        if (imports != null) { h.add("weighted, %"); k.add("weighted"); }
        h.addAll(List.of("highest, %", "duty free, %", "above 15%, %")); k.addAll(List.of("maximum", "duty_free", "peaks_15"));
        String[][] r = new String[n.length][h.size()];
        boolean[] right = new boolean[h.size()];
        for (int i = 0; i < n.length; i++) { r[i][0] = n[i]; for (int q = 0; q < k.size(); q++) { r[i][q + 1] = Out.f(Cols.num(b, k.get(q))[i], q == 0 ? 0 : 1); right[q + 1] = true; } }
        Out.print(new StringBuilder(Out.title("Tariffs by " + column)).append('\n').append(Out.block(h.toArray(new String[0]), r, right, 2)));
    }
}
