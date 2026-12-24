package njava.trade;

import njava.Out;
import njava.Plot;
import org.knowm.xchart.*;
import tech.tablesaw.api.*;

import java.util.*;

/**
 * Poverty and inequality before and after a policy: a population of many persons, whose living standards change with economic
 * growth, with the results of a {@link Cge} model for their household group, and with cash transfers.
 *
 * <pre>
 *   // from published figures: people (any unit), poverty rate, poverty gap and Gini, all in %
 *   Poverty now = Poverty.area("Rural", 60, 78.8, 37.5, 44.4).and("Urban", 40, 31.9, 10.6, 44.0);
 *   // or from a survey with one row per household or person
 *   Poverty now = Poverty.of(survey, "consumption", 517.6, "weight", "region");
 *
 *   Poverty then = now.grow(19).with(cge, "Rural=hhd-r1 hhd-r2 hhd-r3 hhd-r4 hhd-r5; Urban=hhd-u1 hhd-u2 hhd-u3 hhd-u4 hhd-u5");
 *   then.summary();   Poverty.compare("Now", now, "Then", then);
 * </pre>
 *
 * <b>From published figures.</b> Each area gets a Singh-Maddala distribution, whose three parameters are chosen so that the area
 * has exactly the published poverty rate, poverty gap and Gini. What was not used, such as national figures, is then a test.
 * <b>From groups to persons.</b> Persons belong to a fifth of the national population, by living standard before any change, and
 * get the change that the model finds for the household group of their area and fifth. Differences within a group stay as they are.
 */
public final class Poverty {
    private static final int N = 4000;                       // persons drawn for each area
    private final double[] y, w;                             // living standard as a multiple of the poverty line; people
    private final int[] area, fifth;
    private final String[] areas;
    private final String what;

    private Poverty(double[] y, double[] w, int[] area, int[] fifth, String[] areas, String what) { this.y = y; this.w = w; this.area = area; this.fifth = fifth; this.areas = areas; this.what = what; }

    // ------------------------------------------------------------------ the population

    /** An area from its published figures: number of people (any unit), poverty rate, poverty gap and Gini coefficient, all in %. Add others with {@link #and}. */
    public static Poverty area(String name, double people, double headcount, double gap, double gini) {
        if (!(people > 0)) throw new IllegalArgumentException("The number of people must be above 0.");
        if (!(headcount > gap && gap > 0 && headcount < 100 && gini > 0 && gini < 100)) throw new IllegalArgumentException("Give poverty rate, poverty gap and Gini in %, with the gap below the rate: area(\"Rural\", 60, 78.8, 37.5, 44.4).");
        double[] v = fit(headcount / 100, gap / 100, gini / 100), p = new double[N];
        Arrays.fill(p, people / N);
        return new Poverty(v, p, new int[N], fifths(v, p), new String[]{name}, "base year");
    }

    /** Adds another area. */
    public Poverty and(String name, double people, double headcount, double gap, double gini) {
        if (Arrays.asList(areas).contains(name)) throw new IllegalArgumentException("There is already an area " + name + ".");
        Poverty o = area(name, people, headcount, gap, gini);
        double[] v = join(y, o.y), p = join(w, o.w);
        int[] a = Arrays.copyOf(area, v.length);
        Arrays.fill(a, y.length, a.length, areas.length);
        String[] n = Arrays.copyOf(areas, areas.length + 1);
        n[areas.length] = name;
        return new Poverty(v, p, a, fifths(v, p), n, what);
    }

    /**
     * From a survey: the column with consumption (or income) per person, the poverty line in the same unit, the column with the number of
     * people a row stands for (survey weight times household size; null for one each), and the column that names the area (null for one area).
     */
    public static Poverty of(Table survey, String consumption, double line, String people, String areaColumn) {
        if (!(line > 0)) throw new IllegalArgumentException("The poverty line must be above 0.");
        double[] c = Cols.num(survey, consumption), p = people == null ? null : Cols.num(survey, people);
        String[] a = null;
        if (areaColumn != null) { String q = Cols.find(survey, areaColumn); if (q == null) throw new IllegalArgumentException("The table has no column \"" + areaColumn + "\". It has: " + String.join(", ", survey.columnNames()) + "."); a = Cols.text(survey, q); }
        List<Integer> k = new ArrayList<>();
        for (int i = 0; i < c.length; i++) if (!Double.isNaN(c[i]) && c[i] >= 0 && (p == null || p[i] > 0) && (a == null || !a[i].isBlank())) k.add(i);
        if (k.isEmpty()) throw new IllegalArgumentException("No row has both consumption and people.");
        if (k.size() < c.length) System.out.println((c.length - k.size()) + " rows with missing or negative values are left out.");
        List<String> n = new ArrayList<>();
        double[] v = new double[k.size()], q = new double[v.length];
        int[] r = new int[v.length];
        for (int i = 0; i < v.length; i++) { int j = k.get(i); v[i] = c[j] / line; q[i] = p == null ? 1 : p[j]; String s = a == null ? "All" : a[j]; if (!n.contains(s)) n.add(s); r[i] = n.indexOf(s); }
        return new Poverty(v, q, r, fifths(v, q), n.toArray(new String[0]), "base year");
    }

    private static double[] join(double[] a, double[] b) { double[] r = Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, r, a.length, b.length); return r; }

    private static double[] draw(double[] q) {                // logs of scale, a and q of a Singh-Maddala distribution
        double[] v = new double[N];
        double b = Math.exp(q[0]), a = Math.exp(q[1]), c = Math.exp(q[2]);
        for (int i = 0; i < N; i++) v[i] = b * Math.pow(Math.pow(1 - (i + 0.5) / N, -1 / c) - 1, 1 / a);
        return v;
    }

    private static double[] fit(double h, double g, double gini) {
        double[] one = new double[N];
        Arrays.fill(one, 1);
        for (double[] s : new double[][]{{-0.4, 0.9, -0.3}, {0, 0.7, 0}, {0.5, 0.5, 0.5}, {1, 0.4, 1}, {-0.8, 1.3, -0.6}, {2, 0.2, 2}}) {
            double[] x = s.clone();
            double[] r = miss(x, h, g, gini, one);
            double f = size(r);
            for (int it = 0; it < 200 && f > 1e-10; it++) {
                double[][] J = new double[3][3];
                for (int j = 0; j < 3; j++) { double[] z = x.clone(); z[j] += 1e-4; double[] u = miss(z, h, g, gini, one); z[j] -= 2e-4; double[] d = miss(z, h, g, gini, one); for (int i = 0; i < 3; i++) J[i][j] = (u[i] - d[i]) / 2e-4; }
                double[] step;
                try { step = new org.apache.commons.math3.linear.LUDecomposition(org.apache.commons.math3.linear.MatrixUtils.createRealMatrix(J)).getSolver().solve(org.apache.commons.math3.linear.MatrixUtils.createRealVector(r)).toArray(); }
                catch (org.apache.commons.math3.linear.SingularMatrixException e) { break; }
                double a = Math.min(1, 0.7 / Math.max(1e-12, size(step)));
                boolean better = false;
                for (int t = 0; t < 20 && !better; t++, a /= 2) {
                    double[] z = new double[3];
                    for (int i = 0; i < 3; i++) z[i] = x[i] - a * step[i];
                    if (z[1] + z[2] < 0.05 || size(z) > 6) continue;                             // the mean must exist
                    double[] u = miss(z, h, g, gini, one);
                    if (size(u) < f) { x = z; r = u; f = size(u); better = true; }
                }
                if (!better) break;
            }
            if (f < 1e-6) return draw(x);
        }
        throw new IllegalArgumentException("No distribution has a poverty rate of " + Out.f(100 * h, 1) + "%, a gap of " + Out.f(100 * g, 1) + "% and a Gini of " + Out.f(100 * gini, 1) + "%. Check the three figures.");
    }

    private static double size(double[] v) { double m = 0; for (double x : v) m = Math.max(m, Double.isNaN(x) ? 1e9 : Math.abs(x)); return m; }

    /** The rate is taken from the formula, so that it changes smoothly. */
    private static double[] miss(double[] q, double h, double g, double gini, double[] one) {
        double[] v = draw(q);
        double gap = 0;
        for (double x : v) gap += Math.max(0, 1 - x) / N;
        return new double[]{1 - Math.pow(1 + Math.pow(Math.exp(-q[0]), Math.exp(q[1])), -Math.exp(q[2])) - h, gap - g, gini(v, one) - gini};
    }

    private static int[] order(double[] v) { return java.util.stream.IntStream.range(0, v.length).boxed().sorted(Comparator.comparingDouble(i -> v[i])).mapToInt(i -> i).toArray(); }

    private static int[] fifths(double[] v, double[] w) {
        int[] r = new int[v.length];
        double all = Arrays.stream(w).sum(), c = 0;
        for (int i : order(v)) { r[i] = (int) Math.min(4, Math.floor(5 * (c + w[i] / 2) / all)); c += w[i]; }
        return r;
    }

    // ------------------------------------------------------------------ changes

    private Poverty next(double[] v, String s) { return new Poverty(v, w, area, fifth, areas, what.equals("base year") ? s : what + "; " + s); }

    /** Everybody's living standard changes by the same percentage. */
    public Poverty grow(double percent) { double[] v = y.clone(); for (int i = 0; i < v.length; i++) v[i] *= 1 + percent / 100; return next(v, "growth of " + Out.f(percent, 1) + "% per person"); }

    /**
     * Living standards change with the welfare effect that the model finds for each household group. groups names the model's
     * households of each area from the poorest to the richest fifth: "Rural=r1 r2 r3 r4 r5; Urban=u1 u2 u3 u4 u5". One name stands for the whole area.
     */
    public Poverty with(Cge model, String groups) {
        Table t = model.householdTable();
        Map<String, Double> e = new HashMap<>();
        String[] n = Cols.text(t, "household");
        double[] p = Cols.num(t, "welfare_pct");
        for (int i = 0; i < n.length; i++) e.put(n[i].toLowerCase(Locale.ROOT), p[i]);
        double[][] c = new double[areas.length][];
        for (String g : groups.split(";")) {
            if (g.isBlank()) continue;
            int q = g.indexOf('=');
            int a = q < 0 ? -1 : Arrays.asList(areas).indexOf(g.substring(0, q).strip());
            if (a < 0) throw new IllegalArgumentException("Write groups like \"" + areas[0] + "=poorest ... richest\". The areas are: " + String.join(", ", areas) + ".");
            String[] h = Cols.words(g.substring(q + 1));
            if (h.length != 5 && h.length != 1) throw new IllegalArgumentException("Name one household group, or five from the poorest to the richest fifth, for " + areas[a] + ".");
            c[a] = new double[5];
            for (int k = 0; k < 5; k++) { Double v = e.get(h[h.length == 1 ? 0 : k].toLowerCase(Locale.ROOT)); if (v == null) throw new IllegalArgumentException("The model has no household " + h[h.length == 1 ? 0 : k] + ". It has: " + String.join(" ", n) + "."); c[a][k] = v; }
        }
        for (int a = 0; a < c.length; a++) if (c[a] == null) throw new IllegalArgumentException("Name the household groups of " + areas[a] + ".");
        double[] v = y.clone();
        for (int i = 0; i < v.length; i++) v[i] = Math.max(0, v[i] * (1 + c[area[i]][fifth[i]] / 100));
        return next(v, "the model's effects");
    }

    /**
     * A cash transfer. amount is per person in the receiving households, in % of the poverty line. coverage is the share of people reached in each
     * fifth of the population from the poorest to the richest, in % (one number: the same everywhere). paidByRichest: the richest
     * fifth pays for it, in proportion to its living standard; otherwise the money comes from outside, such as aid or mining revenue.
     */
    public Poverty transfer(double amount, boolean paidByRichest, double... coverage) {
        if (coverage.length != 1 && coverage.length != 5) throw new IllegalArgumentException("Give one coverage, or five from the poorest to the richest fifth.");
        for (double c : coverage) if (!(c >= 0 && c <= 100)) throw new IllegalArgumentException("Coverage is between 0 and 100%.");
        int n = y.length;
        double[] v = join(y, y), p = join(w, w);
        int[] a = Arrays.copyOf(area, 2 * n), f = Arrays.copyOf(fifth, 2 * n);
        System.arraycopy(area, 0, a, n, n); System.arraycopy(fifth, 0, f, n, n);
        double cost = 0, rich = 0;
        for (int i = 0; i < n; i++) {
            double c = coverage[coverage.length == 1 ? 0 : fifth[i]] / 100;
            p[i] = w[i] * (1 - c); p[n + i] = w[i] * c; v[n + i] += amount / 100;
            cost += p[n + i] * amount / 100; if (fifth[i] == 4) rich += w[i] * y[i];
        }
        if (paidByRichest) { if (cost > rich) throw new IllegalArgumentException("The richest fifth cannot pay for this transfer."); for (int i = 0; i < 2 * n; i++) if (f[i] == 4) v[i] -= y[i % n] * cost / rich; }
        return new Poverty(v, p, a, f, areas, (what.equals("base year") ? "" : what + "; ") + "transfer of " + Out.f(amount, 1) + "% of the poverty line");
    }

    // ------------------------------------------------------------------ measures

    private static double gini(double[] v, double[] w) { double c = 0, s = 0, m = 0; for (int i : order(v)) { s += w[i] * v[i] * (c + w[i] / 2); c += w[i]; m += w[i] * v[i]; } return 2 * s / (m * c) - 1; }

    /** Poverty rate, gap and severity (Foster, Greer and Thorbecke), Gini and Theil of plain numbers with weights (null: one each), in %, for a poverty line. */
    public static double[] measures(double[] values, double[] weights, double line) {
        double[] p = weights == null ? new double[values.length] : weights;
        if (weights == null) Arrays.fill(p, 1);
        double n = 0, h = 0, g = 0, s = 0, m = 0, t = 0;
        for (int i = 0; i < p.length; i++) { double d = 1 - values[i] / line; n += p[i]; m += p[i] * values[i]; if (d > 0) { h += p[i]; g += p[i] * d; s += p[i] * d * d; } }
        for (int i = 0; i < p.length; i++) if (values[i] > 0) t += p[i] * values[i] / m * Math.log(values[i] / (m / n));
        return new double[]{100 * h / n, 100 * g / n, 100 * s / n, 100 * gini(values, p), 100 * t};
    }

    /** A measure for the whole population: headcount, gap, severity, gini, theil, poor (people), mean (in % of the poverty line), share1 to share5 (of the fifths now, %). */
    public double get(String measure) { return get(measure, null); }

    /** The same for one area. */
    public double get(String measure, String inArea) {
        int a = inArea == null ? -1 : Arrays.asList(areas).indexOf(inArea);
        if (inArea != null && a < 0) throw new IllegalArgumentException("No area " + inArea + ". There are: " + String.join(", ", areas) + ".");
        int[] k = java.util.stream.IntStream.range(0, y.length).filter(i -> (a < 0 || area[i] == a) && w[i] > 0).toArray();
        double[] v = Arrays.stream(k).mapToDouble(i -> y[i]).toArray(), p = Arrays.stream(k).mapToDouble(i -> w[i]).toArray();
        double n = Arrays.stream(p).sum();
        int j = List.of("headcount", "gap", "severity", "gini", "theil").indexOf(measure);
        if (j >= 0) return measures(v, p, 1)[j];
        if (measure.equals("poor")) return n * measures(v, p, 1)[0] / 100;
        double m = 0;
        for (int i = 0; i < v.length; i++) m += p[i] * v[i];
        if (measure.equals("mean")) return 100 * m / n;
        if (measure.matches("share[1-5]")) { int q = measure.charAt(5) - '1'; int[] f = fifths(v, p); double s = 0; for (int i = 0; i < v.length; i++) if (f[i] == q) s += p[i] * v[i]; return 100 * s / m; }
        throw new IllegalArgumentException("No \"" + measure + "\". Choose from: headcount gap severity gini theil poor mean share1 share2 share3 share4 share5.");
    }

    /** One row per area and the total: people (share, %), headcount, gap, severity, gini (all %). */
    public Table table() {
        String[] n = Arrays.copyOf(areas, areas.length + (areas.length > 1 ? 1 : 0));
        if (areas.length > 1) n[areas.length] = "All";
        Table t = Table.create("Poverty and inequality, %", StringColumn.create("area", n));
        double all = Arrays.stream(w).sum();
        t.addColumns(DoubleColumn.create("people", java.util.stream.IntStream.range(0, n.length).mapToDouble(j -> { double s = 0; for (int i = 0; i < w.length; i++) if (j == areas.length || area[i] == j) s += w[i]; return 100 * s / all; }).toArray()));
        for (String m : new String[]{"headcount", "gap", "severity", "gini"}) t.addColumns(DoubleColumn.create(m, java.util.stream.IntStream.range(0, n.length).mapToDouble(j -> get(m, j == areas.length ? null : n[j])).toArray()));
        return Cols.nice(t);
    }

    /** Several situations side by side, one row each: compare("Now", now, "Then", then). Columns: scenario, headcount, the headcount of each area, gap, severity, gini. */
    public static Table compare(Object... namesAndPopulations) {
        if (namesAndPopulations.length < 2 || namesAndPopulations.length % 2 != 0) throw new IllegalArgumentException("Give names and populations in turn: compare(\"Now\", now, \"Then\", then).");
        List<String> n = new ArrayList<>(); List<Poverty> p = new ArrayList<>();
        for (int i = 0; i < namesAndPopulations.length; i += 2) { n.add(String.valueOf(namesAndPopulations[i])); if (!(namesAndPopulations[i + 1] instanceof Poverty q)) throw new IllegalArgumentException("After the name \"" + n.get(n.size() - 1) + "\" comes a Poverty."); p.add(q); }
        Table t = Table.create("Poverty and inequality, %", StringColumn.create("scenario", n));
        t.addColumns(DoubleColumn.create("headcount", p.stream().mapToDouble(q -> q.get("headcount")).toArray()));
        String[] a = p.get(0).areas;
        if (a.length > 1) for (String s : a) t.addColumns(DoubleColumn.create(s.toLowerCase(Locale.ROOT), p.stream().mapToDouble(q -> q.get("headcount", s)).toArray()));
        for (String m : new String[]{"gap", "severity", "gini"}) t.addColumns(DoubleColumn.create(m, p.stream().mapToDouble(q -> q.get(m)).toArray()));
        return Cols.nice(t);
    }

    /** Prints the measures by area. */
    public void summary() {
        Table t = table();
        String[] n = Cols.text(t, "area");
        String[][] r = new String[n.length][6];
        for (int i = 0; i < n.length; i++) { r[i][0] = n[i]; for (int j = 1; j < 6; j++) r[i][j] = Out.f(Cols.num(t, t.columnNames().get(j))[i], 1); }
        Out.print(Out.title("Poverty and inequality") + "\n" + Out.kv("situation", what) + "\n" + Out.block(new String[]{"area", "people", "poverty rate", "poverty gap", "severity", "Gini"}, r, new boolean[]{false, true, true, true, true, true}, 2)
                + "\n" + Out.reading("All in %. People is the share of the population. The gap is the average distance below the poverty line, counting those above it as zero."));
    }

    /** Draws the poverty rate or another measure for several situations. */
    public static void plot(String measure, Object... namesAndPopulations) { Plot.show(chart(measure, namesAndPopulations)); }

    /** The chart itself, for a paper or a file. */
    public static CategoryChart chart(String measure, Object... namesAndPopulations) {
        String[] n = new String[namesAndPopulations.length / 2];
        double[] v = new double[n.length];
        for (int i = 0; i < n.length; i++) { n[i] = String.valueOf(namesAndPopulations[2 * i]); v[i] = Math.round(10 * ((Poverty) namesAndPopulations[2 * i + 1]).get(measure)) / 10.0; }
        String title = measure.equals("headcount") ? "Poverty rate" : measure.equals("gini") ? "Gini coefficient" : measure.substring(0, 1).toUpperCase(Locale.ROOT) + measure.substring(1);
        CategoryChart c = Plot.bar(title, "", "%", n, v);
        c.getStyler().setLabelsVisible(true);
        c.getStyler().setXAxisMaxLabelCount(n.length);
        return c;
    }

    @Override public String toString() { return "Poverty rate " + Out.f(get("headcount"), 1) + "%, Gini " + Out.f(get("gini"), 1) + "%: " + what; }
}
