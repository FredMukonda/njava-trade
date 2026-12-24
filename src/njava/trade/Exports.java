package njava.trade;

import njava.Out;
import njava.Plot;
import org.knowm.xchart.*;
import tech.tablesaw.api.*;

import java.util.*;

/**
 * What countries export, product by product: comparative advantage, concentration, new products, sophistication and the match
 * with other countries' imports.
 *
 * <pre>
 *   Exports x = Exports.of(t);                // columns country, product, value and perhaps year
 *   x.advantage("ZMB");                       // products by revealed comparative advantage
 *   x.concentration();                        // Herfindahl, Theil and number of products, by country
 *   x.growth("ZMB", 2015, 2023);              // old, new and lost products
 *   x.sophistication(gdpPerHead);             // PRODY and EXPY (Hausmann, Hwang and Rodrik)
 * </pre>
 *
 * The world is the row WLD, World or 0000 when the data have one, and otherwise the sum of the countries in the data. With
 * several years, the last year is used unless {@link #year} chooses another.
 */
public final class Exports {
    private final Map<Integer, Map<String, Map<String, Double>>> all;      // year, country, product
    private final Map<String, String> label;
    private final int year;

    private Exports(Map<Integer, Map<String, Map<String, Double>>> all, Map<String, String> label, int year) { this.all = all; this.label = label; this.year = year; }

    private static boolean world(String c) { return c.equalsIgnoreCase("WLD") || c.equalsIgnoreCase("World") || c.equals("0000"); }

    /** Exports by country and product. Columns are found by their usual names. */
    public static Exports of(Table t) {
        return of(t, Cols.need(t, "country", Cols.COUNTRY), Cols.need(t, "product", Cols.PRODUCT), Cols.need(t, "value", Cols.VALUE), Cols.find(t, Cols.YEAR));
    }

    /** The same with the names of the columns; year may be null. A column with the product's name plus _label holds descriptions. */
    public static Exports of(Table t, String country, String product, String value, String year) {
        String[] c = Cols.text(t, Cols.need(t, "country", country)), p = Cols.text(t, Cols.need(t, "product", product));
        double[] v = Cols.num(t, value);
        int[] y = Cols.years(t, year);
        String lc = Cols.find(t, product + "_label", "product_name", "description");
        String[] l = lc == null ? null : Cols.text(t, lc);
        Map<Integer, Map<String, Map<String, Double>>> m = new TreeMap<>();
        Map<String, String> lab = new HashMap<>();
        for (int i = 0; i < v.length; i++) {
            if (l != null) lab.putIfAbsent(p[i], l[i]);
            if (!Double.isNaN(v[i])) m.computeIfAbsent(y[i], k -> new TreeMap<>()).computeIfAbsent(world(c[i]) ? "WLD" : c[i], k -> new TreeMap<>()).merge(p[i], v[i], Double::sum);
        }
        if (m.isEmpty()) throw new IllegalArgumentException("The table has no values.");
        return new Exports(m, lab, ((TreeMap<Integer, ?>) m).lastKey());
    }

    /** The same data, looking at another year. */
    public Exports year(int y) { if (!all.containsKey(y)) throw new IllegalArgumentException("No data for " + y + ". Years: " + all.keySet() + "."); return new Exports(all, label, y); }

    /** The year in use (0 when the data have none). */
    public int year() { return year; }

    /** The countries, without the world. */
    public List<String> countries() { List<String> l = new ArrayList<>(all.get(year).keySet()); l.remove("WLD"); return l; }

    private Map<String, Double> of(String c, int y) {
        Map<String, Map<String, Double>> m = all.get(y);
        if (m == null) throw new IllegalArgumentException("No data for " + y + ". Years: " + all.keySet() + ".");
        Map<String, Double> r = world(c) ? world(y) : m.get(c);
        if (r == null) throw new IllegalArgumentException("No exports of " + c + " in " + (y == 0 ? "the data" : "" + y) + ". Countries: " + String.join(" ", m.keySet()) + ".");
        return r;
    }

    private Map<String, Double> world(int y) {
        Map<String, Double> w = all.get(y).get("WLD");
        if (w != null) return w;
        w = new TreeMap<>();
        for (Map<String, Double> m : all.get(y).values()) for (var e : m.entrySet()) w.merge(e.getKey(), e.getValue(), Double::sum);
        return w;
    }

    private static double total(Map<String, Double> m) { double s = 0; for (double v : m.values()) s += v; return s; }
    private String when() { return year == 0 ? "" : ", " + year; }
    private String lab(String p) { String l = label.getOrDefault(p, ""); return l.isBlank() || l.equals(p) ? p : p + " " + (l.length() > 34 ? l.substring(0, 32).strip() + ".." : l); }

    // ------------------------------------------------------------------ comparative advantage

    /** Revealed comparative advantage of one country: product, value, share, world_share, rca, nrca (from -1 to 1), highest first. */
    public Table rca(String country) {
        Map<String, Double> x = of(country, year), w = world(year);
        double sx = total(x), sw = total(w);
        List<String> p = new ArrayList<>(w.keySet());
        p.removeIf(k -> !(w.get(k) > 0));
        double[] r = new double[p.size()];
        Integer[] o = new Integer[r.length];
        for (int i = 0; i < r.length; i++) { r[i] = Measures.rca(x.getOrDefault(p.get(i), 0.0), sx, w.get(p.get(i)), sw); o[i] = i; }
        Arrays.sort(o, Comparator.comparingDouble(i -> -r[i]));
        StringColumn a = StringColumn.create("product"), l = StringColumn.create("label");
        DoubleColumn v = DoubleColumn.create("value"), s = DoubleColumn.create("share"), ws = DoubleColumn.create("world_share"), rc = DoubleColumn.create("rca"), nr = DoubleColumn.create("nrca");
        for (int i : o) {
            String k = p.get(i);
            a.append(k); l.append(label.getOrDefault(k, "")); double z = x.getOrDefault(k, 0.0);
            v.append(z); s.append(100 * z / sx); ws.append(100 * w.get(k) / sw); rc.append(r[i]); nr.append(Measures.rcaNormalised(r[i]));
        }
        return Cols.nice(Table.create("RCA " + country, a, l, v, s, ws, rc, nr));
    }

    /** Prints a country's 15 products with the largest revealed comparative advantage. */
    public void advantage(String country) { advantage(country, 15); }

    /** Prints the k products with the largest revealed comparative advantage among those with at least 0.1% of the country's exports. */
    public void advantage(String country, int k) {
        Table t = rca(country);
        double[] s = Cols.num(t, "share"), w = Cols.num(t, "world_share"), r = Cols.num(t, "rca"), v = Cols.num(t, "value");
        String[] p = Cols.text(t, "product");
        List<String[]> rows = new ArrayList<>();
        int above = 0;
        for (int i = 0; i < r.length; i++) {
            if (r[i] > 1) above++;
            if (s[i] >= 0.1 && rows.size() < k) rows.add(new String[]{lab(p[i]), Out.f(s[i], 2), Out.f(w[i], 2), Out.f(r[i], 2), Out.f(Measures.rcaNormalised(r[i]), 2)});
        }
        StringBuilder o = new StringBuilder(Out.title("Revealed comparative advantage of " + country + when())).append('\n');
        o.append(Out.kv("products", "" + r.length, "RCA above 1", "" + above)).append('\n').append(Out.section("Highest, products with at least 0.1% of exports")).append('\n');
        o.append(Out.block(new String[]{"product", "share, %", "world, %", "RCA", "-1 to 1"}, rows.toArray(new String[0][]), new boolean[]{false, true, true, true, true}, 2)).append('\n');
        o.append(Out.reading("RCA is a product's share in the country's exports over its share in world exports. Above 1 the country is specialised in it."));
        Out.print(o);
    }

    /** Draws the k products with the largest shares in a country's exports. */
    public void plot(String country, int k) {
        Table t = rca(country).sortDescendingOn("share");
        String[] p = Cols.text(t, "product");
        for (int i = 0; i < p.length; i++) p[i] = lab(p[i]);
        Charts.bars("Exports of " + country + when(), "Share of all exports, %", p, Cols.num(t, "share"), k);
    }

    // ------------------------------------------------------------------ concentration

    /** One row per country: products exported, herfindahl (0 to 1), theil, share of the largest product and of the largest three. */
    public Table concentrationTable() {
        List<String> cs = countries();
        Set<String> ps = world(year).keySet();
        StringColumn c = StringColumn.create("country", cs), b = StringColumn.create("largest");
        DoubleColumn n = DoubleColumn.create("products"), h = DoubleColumn.create("herfindahl"), t = DoubleColumn.create("theil"), a = DoubleColumn.create("top1"), d = DoubleColumn.create("top3");
        for (String k : cs) {
            Map<String, Double> m = of(k, year);
            double[] v = new double[ps.size()];
            int i = 0; for (String p : ps) v[i++] = m.getOrDefault(p, 0.0);
            double s = total(m);
            double[] z = v.clone(); Arrays.sort(z);
            String big = Collections.max(m.entrySet(), Map.Entry.comparingByValue()).getKey();
            n.append(Arrays.stream(v).filter(q -> q > 0).count()); h.append(Measures.herfindahlNormalised(v)); t.append(Measures.theil(v));
            double three = 0; for (int q = 1; q <= Math.min(3, z.length); q++) three += z[z.length - q];
            a.append(100 * z[z.length - 1] / s); d.append(100 * three / s); b.append(big);
        }
        return Cols.nice(Table.create("Export concentration", c, n, h, t, a, d, b).sortDescendingOn("herfindahl"));
    }

    /** Prints how concentrated each country's exports are, most concentrated first. */
    public void concentration() {
        Table t = concentrationTable();
        String[] c = Cols.text(t, "country"), b = Cols.text(t, "largest");
        double[][] v = {Cols.num(t, "products"), Cols.num(t, "herfindahl"), Cols.num(t, "theil"), Cols.num(t, "top1"), Cols.num(t, "top3")};
        String[][] r = new String[c.length][];
        for (int i = 0; i < c.length; i++) r[i] = new String[]{c[i], Out.f(v[0][i], 0), Out.f(v[1][i], 3), Out.f(v[2][i], 2), Out.f(v[3][i], 1), Out.f(v[4][i], 1), lab(b[i])};
        StringBuilder o = new StringBuilder(Out.title("Concentration of exports" + when())).append('\n');
        o.append(Out.block(new String[]{"country", "products", "Herfindahl", "Theil", "top 1, %", "top 3, %", "largest product"}, r, new boolean[]{false, true, true, true, true, true, false}, 2)).append('\n');
        o.append(Out.reading("The Herfindahl index runs from 0 (all products equal) to 1 (one product). Theil is 0 when all are equal."));
        Out.print(o);
    }

    // ------------------------------------------------------------------ margins

    /** Export growth between two years, in % of the change: products exported in both, new products and lost products. */
    public record Growth(String country, int from, int to, double change, double old, double fresh, double lost, List<String> gained, List<String> dropped) {}

    /** Splits a country's export growth between two years and prints it. */
    public Growth growth(String country, int from, int to) { return growth(country, from, to, 0); }

    /** The same, counting a product as exported only when its value is above a minimum, so that tiny shipments do not count as new products. */
    public Growth growth(String country, int from, int to, double minimum) {
        Map<String, Double> a = of(country, from), b = of(country, to);
        double both = 0, fresh = 0, lost = 0;
        List<String> g = new ArrayList<>(), d = new ArrayList<>();
        Set<String> ps = new TreeSet<>(a.keySet()); ps.addAll(b.keySet());
        for (String p : ps) {
            double x = a.getOrDefault(p, 0.0), y = b.getOrDefault(p, 0.0);
            if (x > minimum && y > minimum || x <= minimum && y <= minimum) both += y - x;
            else if (y > minimum) { fresh += y - x; g.add(p); }
            else { lost += x - y; d.add(p); }
        }
        double c = both + fresh - lost;
        g.sort(Comparator.comparingDouble(p -> -b.get(p))); d.sort(Comparator.comparingDouble(p -> -a.get(p)));
        Growth r = new Growth(country, from, to, c, both, fresh, lost, g, d);
        double base = total(a);
        StringBuilder o = new StringBuilder(Out.title("Export growth of " + country + ", " + from + " to " + to)).append('\n');
        o.append(Out.kv("exports " + from, big(base), "exports " + to, big(total(b)))).append('\n');
        o.append(Out.kv("change", big(c), "", Out.f(100 * c / base, 1) + "%")).append('\n');
        o.append(Out.block(new String[]{"part", "value", "% of change"}, new String[][]{{"products exported in both years", big(both), Out.f(100 * both / c, 1)}, {"new products (" + g.size() + ")", big(fresh), Out.f(100 * fresh / c, 1)},
                {"lost products (" + d.size() + ")", big(-lost), Out.f(-100 * lost / c, 1)}}, new boolean[]{false, true, true}, 2)).append('\n');
        if (!g.isEmpty()) o.append(Out.reading("Largest new products: " + String.join("; ", g.stream().limit(3).map(this::lab).toList()))).append('\n');
        if (!d.isEmpty()) o.append(Out.reading("Largest lost products: " + String.join("; ", d.stream().limit(3).map(this::lab).toList()))).append('\n');
        Out.print(o);
        return r;
    }

    static String big(double v) {
        double a = Math.abs(v);
        return a >= 1e12 ? Out.f(v / 1e12, 2) + " trillion" : a >= 1e9 ? Out.f(v / 1e9, 2) + " billion" : a >= 1e6 ? Out.f(v / 1e6, 2) + " million" : Out.f(v, a >= 1000 ? 0 : 2);
    }

    /**
     * Hummels and Klenow's margins, one row per country: extensive, the weight in world exports of the products the country
     * exports at all, and intensive, its market share within those products, both in %. Their product is its share of the world.
     */
    public Table margins() {
        Map<String, Double> w = world(year);
        double sw = total(w);
        List<String> cs = countries();
        double[][] v = new double[3][cs.size()];
        for (int i = 0; i < cs.size(); i++) {
            Map<String, Double> m = of(cs.get(i), year);
            double x = 0, r = 0;
            for (var e : m.entrySet()) if (e.getValue() > 0) { x += e.getValue(); r += w.getOrDefault(e.getKey(), 0.0); }
            v[0][i] = 100 * r / sw; v[1][i] = 100 * x / r; v[2][i] = 100 * x / sw;
        }
        return Cols.nice(Table.create("Margins of exports, %" + when(), StringColumn.create("country", cs), DoubleColumn.create("extensive", v[0]), DoubleColumn.create("intensive", v[1]), DoubleColumn.create("world_share", v[2])));
    }

    // ------------------------------------------------------------------ sophistication and match

    private static Map<String, Double> income(Table gdp, int year) {
        String c = Cols.need(gdp, "country", "iso3", "country", "economy"), y = Cols.find(gdp, "year", "time", "period"), v = null;
        for (String n : gdp.columnNames()) if (!n.equals(c) && !n.equals(y) && gdp.column(n) instanceof NumericColumn<?>) v = n;
        if (v == null) throw new IllegalArgumentException("The table of income needs a column of numbers.");
        String[] k = Cols.text(gdp, c);
        int[] ys = Cols.years(gdp, y);
        double[] x = Cols.num(gdp, v);
        Map<String, Double> m = new HashMap<>();
        Map<String, Integer> at = new HashMap<>();
        for (int i = 0; i < x.length; i++) {                                                 // the year asked for, or the last before it
            if (Double.isNaN(x[i]) || y != null && year > 0 && ys[i] > year) continue;
            if (!at.containsKey(k[i]) || ys[i] >= at.get(k[i])) { m.put(k[i], x[i]); at.put(k[i], ys[i]); }
        }
        return m;
    }

    /**
     * PRODY: the income per head typical of a product's exporters, weighted by their comparative advantage. The table of GDP per
     * head has iso3, perhaps year, and one column of numbers (the last one is used). Countries without income are left out.
     */
    public Table prody(Table gdpPerHead) {
        Map<String, Double> y = income(gdpPerHead, year), tot = new HashMap<>();
        for (String c : countries()) if (y.containsKey(c)) tot.put(c, total(of(c, year)));
        if (tot.size() < 3) throw new IllegalArgumentException("PRODY needs exports and GDP per head of many countries. Only " + tot.size() + " have both.");
        StringColumn p = StringColumn.create("product"), l = StringColumn.create("label");
        DoubleColumn v = DoubleColumn.create("prody");
        for (String k : world(year).keySet()) {
            double a = 0, b = 0;
            for (var e : tot.entrySet()) { double s = of(e.getKey(), year).getOrDefault(k, 0.0) / e.getValue(); a += s * y.get(e.getKey()); b += s; }
            if (b > 0) { p.append(k); l.append(label.getOrDefault(k, "")); v.append(a / b); }
        }
        return Cols.nice(Table.create("PRODY", p, l, v).sortDescendingOn("prody"));
    }

    /** EXPY: the average PRODY of what each country exports, next to its income: country, expy, income. */
    public Table expy(Table gdpPerHead) {
        Table t = prody(gdpPerHead);
        Map<String, Double> pr = new HashMap<>(), y = income(gdpPerHead, year);
        String[] p = Cols.text(t, "product");
        double[] v = Cols.num(t, "prody");
        for (int i = 0; i < p.length; i++) pr.put(p[i], v[i]);
        StringColumn c = StringColumn.create("country");
        DoubleColumn e = DoubleColumn.create("expy"), in = DoubleColumn.create("income");
        for (String k : countries()) {
            double a = 0, b = 0;
            for (var q : of(k, year).entrySet()) if (pr.containsKey(q.getKey())) { a += q.getValue() * pr.get(q.getKey()); b += q.getValue(); }
            if (b > 0) { c.append(k); e.append(a / b); in.append(y.getOrDefault(k, Double.NaN)); }
        }
        return Cols.nice(Table.create("EXPY", c, e, in).sortDescendingOn("expy"));
    }

    /** Draws EXPY against income per head, both in logs, and prints the table. */
    public void sophistication(Table gdpPerHead) {
        Table t = expy(gdpPerHead);
        Table u = t.where(t.doubleColumn("income").isNotMissing());
        double[] x = Arrays.stream(Cols.num(u, "income")).map(Math::log).toArray(), y = Arrays.stream(Cols.num(u, "expy")).map(Math::log).toArray();
        XYChart c = Charts.base("Income content of exports (EXPY)" + when(), "Log of GDP per head", "Log of EXPY");
        Charts.points(c, "Countries", x, y, Plot.BLUE);
        c.getStyler().setLegendVisible(false);
        Plot.show(c);
        String[] n = Cols.text(t, "country");
        double[] e = Cols.num(t, "expy"), in = Cols.num(t, "income");
        List<String[]> r = new ArrayList<>();
        for (int i = 0; i < n.length; i++) if (n.length <= 20 || i < 8 || i >= n.length - 8) { r.add(new String[]{n[i], Out.f(e[i], 0), Out.f(in[i], 0), Out.f(e[i] / in[i], 2)}); if (n.length > 20 && i == 7) r.add(new String[]{"...", "", "", ""}); }
        Out.print(new StringBuilder(Out.title("Income content of exports" + when())).append('\n').append(Out.block(new String[]{"country", "EXPY", "income", "ratio"}, r.toArray(new String[0][]), new boolean[]{false, true, true, true}, 2)).append('\n')
                .append(Out.reading("EXPY is the income per head of the countries that typically export the same products. A ratio above 1 means a country exports what richer countries export.")));
    }

    /**
     * How well a country's exports match what others buy, from 0 to 100, one row per partner. imports has the same form as the
     * exports: country, product, value and perhaps year.
     */
    public Table complementarity(String country, Table imports) {
        Exports m = Exports.of(imports);
        if (m.all.containsKey(year)) m = m.year(year);
        Map<String, Double> x = of(country, year);
        StringColumn c = StringColumn.create("partner");
        DoubleColumn v = DoubleColumn.create("complementarity");
        for (String k : m.countries()) {
            if (k.equals(country)) continue;
            Map<String, Double> z = m.of(k, m.year);
            Set<String> ps = new TreeSet<>(x.keySet()); ps.addAll(z.keySet());
            c.append(k);
            v.append(Measures.complementarity(ps.stream().mapToDouble(p -> x.getOrDefault(p, 0.0)).toArray(), ps.stream().mapToDouble(p -> z.getOrDefault(p, 0.0)).toArray()));
        }
        return Cols.nice(Table.create("Match of " + country + "'s exports with imports", c, v).sortDescendingOn("complementarity"));
    }

    /** Similarity of two countries' exports (Finger and Kreinin), from 0 to 100: the sum over products of the smaller share. */
    public double similarity(String a, String b) {
        Map<String, Double> x = of(a, year), y = of(b, year);
        double s = 0, tx = total(x), ty = total(y);
        for (var e : x.entrySet()) s += Math.min(e.getValue() / tx, y.getOrDefault(e.getKey(), 0.0) / ty);
        return 100 * s;
    }

    /** Intra-industry trade with the same products in imports: product, exports, imports, index; {@link Measures#grubelLloyd(double[], double[])} gives the total. */
    public Table intraIndustry(String country, Table imports) {
        Exports m = Exports.of(imports);
        if (m.all.containsKey(year)) m = m.year(year);
        Map<String, Double> x = of(country, year), z = m.of(country, m.year);
        Set<String> ps = new TreeSet<>(x.keySet()); ps.addAll(z.keySet());
        StringColumn p = StringColumn.create("product"), l = StringColumn.create("label");
        DoubleColumn a = DoubleColumn.create("exports"), b = DoubleColumn.create("imports"), g = DoubleColumn.create("index");
        for (String k : ps) { double u = x.getOrDefault(k, 0.0), w = z.getOrDefault(k, 0.0); if (u + w <= 0) continue; p.append(k); l.append(label.getOrDefault(k, "")); a.append(u); b.append(w); g.append(Measures.grubelLloyd(u, w)); }
        return Cols.nice(Table.create("Intra-industry trade of " + country, p, l, a, b, g).sortDescendingOn("index"));
    }
}
