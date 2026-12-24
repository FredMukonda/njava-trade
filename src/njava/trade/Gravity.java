package njava.trade;

import njava.Out;
import tech.tablesaw.api.*;

import java.util.*;
import java.util.function.IntPredicate;

/**
 * The gravity model of trade: bilateral trade by exporter, importer and (optionally) year, estimated by least squares in logs
 * or by Poisson pseudo-maximum likelihood (PPML), with any fixed effects and standard errors clustered by country pair.
 *
 * <pre>
 *   Gravity g = Gravity.of(t).every(4);                                       // finds exporter, importer, year, trade
 *   GravityFit m = g.international().ppml("ln(DIST) CNTG LANG CLNY", "exporter-year importer-year");
 *   m.summary();   m.reset();
 *   GravityFit r = g.ppml("RTA RTA_LAG4", "exporter-year importer-year pair");
 * </pre>
 *
 * <b>Terms</b> are separated by spaces: a column (RTA), its log (ln(DIST)), ln(1+TARIFF), a square (sq(X)), products
 * (ln(DIST)*border), and one coefficient per year (ln(DIST)@year). Two columns are always there: border (1 between countries,
 * 0 inside a country) and intra (the opposite).
 * <b>Fixed effects</b>: exporter, importer, year, exporter-year, importer-year, pair (both directions together), direction (each
 * direction apart), intra (one per country, for trade with itself), or any column.
 */
public final class Gravity {
    final Table t;
    final String ex, im, yr, tr;                // column names; yr may be null
    final String[] from, to;
    final int[] year;
    final double[] trade;

    private Gravity(Table t, String ex, String im, String yr, String tr) {
        this.t = t; this.ex = ex; this.im = im; this.yr = yr; this.tr = tr;
        from = Cols.text(t, ex); to = Cols.text(t, im); year = Cols.years(t, yr); trade = Cols.num(t, tr);
        if (Cols.find(t, "border") == null || Cols.find(t, "intra") == null) {
            double[] b = new double[from.length], d = new double[from.length];
            for (int i = 0; i < b.length; i++) { b[i] = from[i].equals(to[i]) ? 0 : 1; d[i] = 1 - b[i]; }
            Cols.put(t, "border", b); Cols.put(t, "intra", d);
        }
    }

    /** Bilateral trade from a table. The columns are found by their usual names; otherwise use {@link #of(Table, String, String, String, String)}. */
    public static Gravity of(Table t) {
        return of(t, Cols.need(t, "exporter", Cols.EXPORTER), Cols.need(t, "importer", Cols.IMPORTER), Cols.find(t, Cols.YEAR), Cols.need(t, "value of trade", Cols.TRADE));
    }

    /** Bilateral trade from a table with these columns; year may be null for one year of data. */
    public static Gravity of(Table t, String exporter, String importer, String year, String trade) {
        for (String c : new String[]{exporter, importer, trade}) Cols.need(t, "gravity data", c);
        return new Gravity(t.copy(), Cols.find(t, exporter), Cols.find(t, importer), year == null || year.isBlank() ? null : Cols.need(t, "year", year), Cols.find(t, trade));
    }

    // ------------------------------------------------------------------ choosing data

    private Gravity keep(IntPredicate p) {
        var s = tech.tablesaw.selection.Selection.with();
        for (int i = 0; i < from.length; i++) if (p.test(i)) s.add(i);
        if (s.isEmpty()) throw new IllegalArgumentException("No rows are left after this choice. " + describeShort());
        return new Gravity(t.where(s), ex, im, yr, tr);
    }

    /** Only these years: years(1986, 1990, 1994). */
    public Gravity years(int... ys) {
        needYear();
        Set<Integer> s = new HashSet<>();
        for (int y : ys) s.add(y);
        return keep(i -> s.contains(year[i]));
    }

    /** Years from a to b. */
    public Gravity between(int a, int b) { needYear(); return keep(i -> year[i] >= a && year[i] <= b); }

    /** Every k-th year, counted back from the last: panels with gaps let trade adjust to a policy. */
    public Gravity every(int k) {
        needYear();
        int last = Arrays.stream(year).max().orElse(0);
        return keep(i -> (last - year[i]) % k == 0);
    }

    /** Only trade between countries, without each country's trade with itself. */
    public Gravity international() { return keep(i -> !from[i].equals(to[i])); }

    /** Only these countries, as exporters and as importers: countries("ZMB ZAF TZA"). */
    public Gravity countries(String codes) {
        Set<String> s = new HashSet<>(Countries.codes(codes));
        return keep(i -> s.contains(from[i]) && s.contains(to[i]));
    }

    /** Leaves these countries out. */
    public Gravity without(String codes) {
        Set<String> s = new HashSet<>(Countries.codes(codes));
        return keep(i -> !s.contains(from[i]) && !s.contains(to[i]));
    }

    /** Only countries whose trade with themselves is in the data in every year they appear, as general equilibrium needs. */
    public Gravity withOwnTrade() {
        Set<String> have = new HashSet<>(), out = new TreeSet<>();
        for (int i = 0; i < from.length; i++) if (from[i].equals(to[i]) && trade[i] > 0) have.add(from[i] + "|" + year[i]);
        for (int i = 0; i < from.length; i++) { if (!have.contains(from[i] + "|" + year[i])) out.add(from[i]); if (!have.contains(to[i] + "|" + year[i])) out.add(to[i]); }
        if (!out.isEmpty()) System.out.println("Left out, without trade inside the country: " + String.join(" ", out) + ".");
        return out.isEmpty() ? this : without(String.join(" ", out));
    }

    private void needYear() { if (yr == null) throw new IllegalArgumentException("These data have no year column."); }

    // ------------------------------------------------------------------ adding variables

    /** Adds a column of your own, one value per row of {@link #table()}. */
    public Gravity with(String name, double[] values) {
        if (values.length != from.length) throw new IllegalArgumentException("\"" + name + "\" has " + values.length + " values, but the data have " + from.length + " rows.");
        Table c = t.copy();
        Cols.put(c, name, values);
        return new Gravity(c, ex, im, yr, tr);
    }

    /**
     * Adds a 0/1 column that is 1 between two different members of a group from a year on: an agreement, a customs union or a
     * currency. agreement("SADC", "ZMB ZAF MOZ", 2008). Members may be a group that {@link Countries#members} knows. Several calls with one name add up to one column.
     */
    public Gravity agreement(String name, String members, int from) { return agreement(name, members, from, Integer.MAX_VALUE); }

    /** The same, for the years from first to last. */
    public Gravity agreement(String name, String members, int first, int last) {
        Set<String> s = new HashSet<>(Countries.codes(members));
        double[] v = Cols.find(t, name) == null ? new double[from.length] : Cols.num(t, name).clone();
        int hit = 0;
        for (int i = 0; i < v.length; i++)
            if (s.contains(from[i]) && s.contains(to[i]) && !from[i].equals(to[i]) && (yr == null || year[i] >= first && year[i] <= last)) { v[i] = 1; hit++; }
        if (hit == 0) throw new IllegalArgumentException("No row of the data has two members of " + name + " in those years. Countries in the data: " + String.join(" ", countryList()) + ".");
        return with(name, v);
    }

    /** Adds the size of each country in the data: Y, all sales of the exporter, and E, all purchases of the importer (each year). */
    public Gravity size() {
        Map<String, Double> y = new HashMap<>(), e = new HashMap<>();
        for (int i = 0; i < from.length; i++) if (!Double.isNaN(trade[i])) { y.merge(from[i] + "|" + year[i], trade[i], Double::sum); e.merge(to[i] + "|" + year[i], trade[i], Double::sum); }
        double[] a = new double[from.length], b = new double[from.length];
        for (int i = 0; i < a.length; i++) { a[i] = y.getOrDefault(from[i] + "|" + year[i], 0.0); b[i] = e.getOrDefault(to[i] + "|" + year[i], 0.0); }
        return with("Y", a).with("E", b);
    }

    /**
     * Adds the remoteness of each exporter and importer (REM_EXP, REM_IMP), sums of distance over the partner's share of the
     * world, as used in regressions before fixed effects became the rule. Needs a distance column.
     */
    public Gravity remoteness(String distance) {
        Gravity g = Cols.find(t, "Y") == null || Cols.find(t, "E") == null ? size() : this;
        double[] d = Cols.num(g.t, distance), y = Cols.num(g.t, "Y"), e = Cols.num(g.t, "E");
        Map<Integer, Map<String, Double>> ty = new HashMap<>(), te = new HashMap<>();
        for (int i = 0; i < d.length; i++) { ty.computeIfAbsent(year[i], k -> new HashMap<>()).put(from[i], y[i]); te.computeIfAbsent(year[i], k -> new HashMap<>()).put(to[i], e[i]); }
        Map<Integer, Double> wy = new HashMap<>(), we = new HashMap<>();
        ty.forEach((k, m) -> wy.put(k, m.values().stream().mapToDouble(x -> x).sum()));
        te.forEach((k, m) -> we.put(k, m.values().stream().mapToDouble(x -> x).sum()));
        Map<String, Double> rx = new HashMap<>(), rm = new HashMap<>();
        for (int i = 0; i < d.length; i++) {
            if (e[i] > 0) rx.merge(from[i] + "|" + year[i], d[i] / (e[i] / we.get(year[i])), Double::sum);
            if (y[i] > 0) rm.merge(to[i] + "|" + year[i], d[i] / (y[i] / wy.get(year[i])), Double::sum);
        }
        double[] a = new double[d.length], b = new double[d.length];
        for (int i = 0; i < a.length; i++) { a[i] = rx.getOrDefault(from[i] + "|" + year[i], Double.NaN); b[i] = rm.getOrDefault(to[i] + "|" + year[i], Double.NaN); }
        return g.with("REM_EXP", a).with("REM_IMP", b);
    }

    /** Adds NAME_LAGk, the value of a column k years before (missing where the data do not go back that far). */
    public Gravity lag(String column, int k) { return shift(column, -k, "_LAG" + k); }

    /** Adds NAME_LEADk, the value of a column k years later: a test of whether trade moves before the policy does. */
    public Gravity lead(String column, int k) { return shift(column, k, "_LEAD" + k); }

    private Gravity shift(String column, int k, String suffix) {
        needYear();
        double[] x = Cols.num(t, column), v = new double[x.length];
        Map<String, Double> m = new HashMap<>();
        for (int i = 0; i < x.length; i++) m.put(from[i] + "|" + to[i] + "|" + year[i], x[i]);
        for (int i = 0; i < x.length; i++) v[i] = m.getOrDefault(from[i] + "|" + to[i] + "|" + (year[i] + k), Double.NaN);
        return with(column + suffix, v);
    }

    /**
     * Adds each country's trade with itself, as its output less its exports to the countries in the data. output has one row per
     * country (iso3) and year, in the units of trade. Gross output is the right measure; GDP overstates the size of trade
     * costs, because it leaves out inputs and includes services. The other columns of the new rows are 0, except the distance:
     * 0.67 times the square root of area over pi, when the table has a column area (km2).
     */
    public Gravity domestic(Table output, String column, String distance) {
        String c = Cols.need(output, "country", Cols.COUNTRY), y = Cols.find(output, "time", "year", "period"), ar = Cols.find(output, "area");
        String[] oc = Cols.text(output, c);
        int[] oy = Cols.years(output, y);
        double[] ov = Cols.num(output, column), area = ar == null ? null : Cols.num(output, ar), exports = new double[oc.length];
        Set<String> have = new HashSet<>(), inData = new HashSet<>();
        for (int i = 0; i < from.length; i++) { inData.add(from[i] + "|" + year[i]); if (from[i].equals(to[i])) have.add(from[i] + "|" + year[i]); }
        Map<String, Double> sum = new HashMap<>();
        for (int i = 0; i < from.length; i++) if (!from[i].equals(to[i]) && !Double.isNaN(trade[i])) sum.merge(from[i] + "|" + year[i], trade[i], Double::sum);
        Table add = t.emptyCopy();
        List<String> bad = new ArrayList<>();
        for (int i = 0; i < oc.length; i++) {
            String k = oc[i] + "|" + (yr == null ? 0 : oy[i]);
            if (!inData.contains(k) || have.contains(k) || Double.isNaN(ov[i])) continue;
            double v = ov[i] - sum.getOrDefault(k, 0.0);
            if (v <= 0) { bad.add(oc[i] + (yr == null ? "" : " " + oy[i])); continue; }
            have.add(k);
            Row r = add.appendRow();
            for (var col : t.columns()) {
                String n = col.name();
                if (n.equals(ex) || n.equals(im)) { r.setString(n, oc[i]); continue; }
                double z = n.equals(tr) ? v : n.equals(yr) ? oy[i] : n.equals("intra") ? 1 : n.equalsIgnoreCase(distance) ? area == null ? Double.NaN : 0.67 * Math.sqrt(area[i] / Math.PI) : 0;
                if (col instanceof DoubleColumn) r.setDouble(n, z);
                else if (col instanceof IntColumn) r.setInt(n, (int) z);
                else if (col instanceof StringColumn) r.setString(n, n.equals(yr) ? String.valueOf(oy[i]) : "");
            }
        }
        if (!bad.isEmpty()) System.out.println("Left out, because exports exceed output: " + String.join(", ", bad.subList(0, Math.min(12, bad.size()))) + (bad.size() > 12 ? " and " + (bad.size() - 12) + " more" : "") + ".");
        return new Gravity(t.copy().append(add), ex, im, yr, tr);
    }

    // ------------------------------------------------------------------ measures from the data themselves

    /**
     * Adds the distance between capitals and dummies for a common border, language and colonial tie: DIST CNTG LANG CLNY
     * (see {@link Countries#addTo}).
     */
    public Gravity geography() { return new Gravity(Countries.addTo(t), ex, im, yr, tr); }

    /**
     * Trade costs from the trade flows alone (Head and Ries, Novy): how much dearer trade between two countries is than trade
     * inside them, as a percentage, (XiiXjj/(XijXji))^(1/(2(sigma-1))) - 1. Needs each country's trade with itself. One row per
     * pair and year: country, partner, year, cost.
     */
    public Table tradeCosts(double sigma) {
        if (sigma <= 1) throw new IllegalArgumentException("The elasticity of substitution must be above 1 (values of 5 to 10 are usual).");
        Map<String, Double> x = new HashMap<>();
        for (int i = 0; i < from.length; i++) x.put(from[i] + "|" + to[i] + "|" + year[i], trade[i]);
        StringColumn a = StringColumn.create("country"), b = StringColumn.create("partner");
        IntColumn y = IntColumn.create("year");
        DoubleColumn c = DoubleColumn.create("cost");
        for (int i = 0; i < from.length; i++) {
            if (from[i].compareTo(to[i]) >= 0) continue;
            double v = tradeCost(trade[i], x.getOrDefault(to[i] + "|" + from[i] + "|" + year[i], Double.NaN), x.getOrDefault(from[i] + "|" + from[i] + "|" + year[i], Double.NaN),
                    x.getOrDefault(to[i] + "|" + to[i] + "|" + year[i], Double.NaN), sigma);
            if (Double.isNaN(v)) continue;
            a.append(from[i]); b.append(to[i]); y.append(year[i]); c.append(v);
        }
        if (a.isEmpty()) throw new IllegalArgumentException("No pair has trade in both directions and trade inside both countries (see domestic).");
        return Cols.nice(Table.create("Trade costs, %", a, b, y, c));
    }

    /** The same for one pair: exports a to b, exports b to a, trade inside a, trade inside b. Missing if a flow is zero. */
    public static double tradeCost(double ab, double ba, double aa, double bb, double sigma) {
        return ab > 0 && ba > 0 && aa > 0 && bb > 0 ? 100 * (Math.pow(aa * bb / (ab * ba), 1 / (2 * (sigma - 1))) - 1) : Double.NaN;
    }

    /**
     * Trade intensity: the share of the importer in the exporter's exports, over the importer's share in all exports of the
     * other countries in the data. Above 1, the two trade more than their sizes suggest. Adds a column INTENSITY.
     */
    public Gravity intensity() {
        Map<String, Double> x = new HashMap<>(), m = new HashMap<>(), w = new HashMap<>();
        for (int i = 0; i < from.length; i++) if (!from[i].equals(to[i]) && !Double.isNaN(trade[i])) {
            x.merge(from[i] + "|" + year[i], trade[i], Double::sum); m.merge(to[i] + "|" + year[i], trade[i], Double::sum); w.merge("" + year[i], trade[i], Double::sum);
        }
        double[] v = new double[from.length];
        for (int i = 0; i < v.length; i++) {
            Double a = x.get(from[i] + "|" + year[i]), b = m.get(to[i] + "|" + year[i]);
            v[i] = from[i].equals(to[i]) || a == null || b == null || a == 0 || b == 0 ? Double.NaN : trade[i] / a / (b / (w.get("" + year[i]) - x.getOrDefault(from[i] + "|" + year[i], 0.0)));
        }
        return with("INTENSITY", v);
    }

    // ------------------------------------------------------------------ looking at the data

    /** The data, with any columns added. */
    public Table table() { return t; }

    /** The countries, in alphabetical order. */
    public List<String> countryList() { TreeSet<String> s = new TreeSet<>(List.of(from)); s.addAll(List.of(to)); return new ArrayList<>(s); }

    private String describeShort() { return "The data have " + from.length + " rows, " + countryList().size() + " countries" + (yr == null ? "" : ", years " + Arrays.stream(year).min().orElse(0) + " to " + Arrays.stream(year).max().orElse(0)) + "."; }

    @Override public String toString() { return "Gravity data: " + describeShort(); }

    /** Prints what the data cover: rows, countries, years, zero flows and trade inside countries. */
    public void describe() {
        int zero = 0, miss = 0, own = 0;
        double inter = 0, intra = 0;
        for (int i = 0; i < from.length; i++) {
            boolean d = from[i].equals(to[i]);
            if (d) own++;
            if (Double.isNaN(trade[i])) miss++; else { if (trade[i] == 0) zero++; if (d) intra += trade[i]; else inter += trade[i]; }
        }
        TreeSet<Integer> ys = new TreeSet<>();
        for (int y : year) ys.add(y);
        StringBuilder o = new StringBuilder(Out.title("Gravity data")).append('\n');
        o.append(Out.kv("rows", "" + from.length, "countries", "" + countryList().size())).append('\n');
        if (yr != null) o.append(Out.kv("years", ys.size() <= 8 ? ys.toString().replaceAll("[\\[\\],]", "") : ys.first() + " to " + ys.last() + " (" + ys.size() + ")")).append('\n');
        o.append(Out.kv("zero flows", String.format(Locale.US, "%d (%.1f%%)", zero, 100.0 * zero / from.length), "missing", "" + miss)).append('\n');
        o.append(Out.kv("own trade", own == 0 ? "not in the data" : own + " rows", own == 0 ? "" : "share", own == 0 ? "" : String.format(Locale.US, "%.1f%% of all", 100 * intra / (intra + inter)))).append('\n');
        o.append(Out.kv("columns", String.join(", ", t.columnNames()))).append('\n');
        if (zero > 0) o.append(Out.reading("Least squares in logs drops the zero flows; PPML keeps them.")).append('\n');
        Out.print(o);
    }

    // ------------------------------------------------------------------ terms and effects

    /** One regressor: its name and its values, given the data and any columns changed by a scenario. */
    record Term(String name, String[] factors, Integer only) {
        double[] values(Gravity g, Map<String, double[]> change) {
            double[] v = new double[g.from.length];
            Arrays.fill(v, 1);
            for (String f : factors) {
                double[] x = g.factor(f, change);
                for (int i = 0; i < v.length; i++) v[i] = v[i] == 0 || x[i] == 0 ? 0 : v[i] * x[i];     // 0 times missing is 0
            }
            if (only != null) for (int i = 0; i < v.length; i++) if (g.year[i] != only) v[i] = 0;
            return v;
        }
    }

    double[] factor(String f, Map<String, double[]> change) {
        String inner = f, how = "";
        double add = 0;
        var m = java.util.regex.Pattern.compile("(?i)(ln|log|sq)\\((.+)\\)").matcher(f);
        if (m.matches()) {
            how = m.group(1).toLowerCase(Locale.ROOT); inner = m.group(2);
            var p = java.util.regex.Pattern.compile("1\\+(.+)|(.+)\\+1").matcher(inner);
            if (p.matches()) { add = 1; inner = p.group(1) != null ? p.group(1) : p.group(2); }
        }
        double[] x = null;
        if (change != null) for (var e : change.entrySet()) if (e.getKey().equalsIgnoreCase(inner)) x = e.getValue();
        if (x == null) x = Cols.num(t, inner);
        if (how.isEmpty()) return x;
        double[] v = new double[x.length];
        for (int i = 0; i < v.length; i++) v[i] = how.equals("sq") ? x[i] * x[i] : x[i] + add > 0 ? Math.log(x[i] + add) : Double.NaN;
        return v;
    }

    List<Term> terms(String spec) {
        List<Term> l = new ArrayList<>();
        TreeSet<Integer> ys = new TreeSet<>();
        for (int y : year) ys.add(y);
        for (String w : Cols.words(spec)) {
            boolean by = w.toLowerCase(Locale.ROOT).endsWith("@year");
            String base = by ? w.substring(0, w.length() - 5) : w;
            String[] f = base.split("\\*");
            if (by) { needYear(); for (int y : ys) l.add(new Term(base + "@" + y, f, y)); }
            else l.add(new Term(base, f, null));
        }
        return l;
    }

    /** Group numbers of one set of fixed effects (or clusters). */
    int[] groups(String name) {
        Map<String, Integer> m = new HashMap<>();
        int[] g = new int[from.length];
        String n = name.toLowerCase(Locale.ROOT);
        String[] own = switch (n) { case "exporter", "importer", "year", "exporter-year", "importer-year", "pair", "direction", "intra", "tradecost" -> null;
            default -> { if (Cols.find(t, name) == null) throw new IllegalArgumentException("Unknown fixed effect \"" + name + "\". Use exporter, importer, year, exporter-year, importer-year, pair, direction, intra, or a column of the data."); yield Cols.text(t, Cols.find(t, name)); } };
        if (n.contains("year")) needYear();
        for (int i = 0; i < g.length; i++) {
            boolean d = from[i].equals(to[i]);
            String both = from[i].compareTo(to[i]) <= 0 ? from[i] + "|" + to[i] : to[i] + "|" + from[i];
            String k = switch (n) {
                case "exporter" -> from[i]; case "importer" -> to[i]; case "year" -> "" + year[i];
                case "exporter-year" -> from[i] + "|" + year[i]; case "importer-year" -> to[i] + "|" + year[i];
                case "pair" -> both; case "direction" -> from[i] + "|" + to[i];
                case "intra" -> d ? from[i] : "";
                case "tradecost" -> d ? "" : both;              // one effect for all trade inside countries
                default -> own[i];
            };
            Integer c = m.get(k);
            if (c == null) { c = m.size(); m.put(k, c); }
            g[i] = c;
        }
        return g;
    }

    // ------------------------------------------------------------------ estimation

    /** Least squares on the log of trade; zero flows drop out. Standard errors are clustered by country pair. */
    public GravityFit ols(String terms, String effects) { return ols(terms, effects, "pair"); }

    /** The same, clustered by another group: a column, or exporter, importer, direction; "" gives robust errors without clusters. */
    public GravityFit ols(String terms, String effects, String cluster) { return new GravityFit(this, "OLS", terms, effects, cluster); }

    /** Least squares on trade itself, not its log. Rarely a good idea; it is here to repeat published exercises. */
    public GravityFit linear(String terms, String effects) { return new GravityFit(this, "LINEAR", terms, effects, "pair"); }

    /** Poisson pseudo-maximum likelihood on trade, zeros included. Standard errors are clustered by country pair. */
    public GravityFit ppml(String terms, String effects) { return ppml(terms, effects, "pair"); }

    /** The same, clustered by another group; "" gives robust errors without clusters. */
    public GravityFit ppml(String terms, String effects, String cluster) { return new GravityFit(this, "PPML", terms, effects, cluster); }

    /** Puts several fits side by side in one table. */
    public static void compare(GravityFit... fits) { GravityFit.compare(null, fits); }

    /** The same, with a heading for each column: compare("OLS, PPML", m1, m2). */
    public static void compare(String headings, GravityFit... fits) { GravityFit.compare(headings, fits); }
}
