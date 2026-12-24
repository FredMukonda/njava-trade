package njava.trade;

import njava.Data;
import njava.Out;
import njava.unctad.UNCTAD;
import njava.wdi.WDI;
import tech.tablesaw.api.*;

import java.nio.file.*;
import java.util.*;

/**
 * Trade economics in NJava: the way in to the package, and the data for it, from files or from UNCTAD and the World Bank.
 *
 * <pre>
 *   Trade.guide();                                                    // what the package does, and which class does it
 *   Table t = Trade.read("Chapter1Application1.dta");                 // Stata, csv or Excel
 *   Table g = Trade.bilateral("ZMB ZAF TZA COD CHN CHE", 2015, 2023); // exporter, importer, year, trade, GDP, distance ...
 *   Table x = Trade.exports("ZMB ZAF", 2015, 2023);                   // by product, with the world for comparison
 * </pre>
 */
public final class Trade {
    private Trade() {}

    // ------------------------------------------------------------------ files

    private static Path folder = Path.of("");

    /**
     * The folder where {@link #read} looks for files, with all its subfolders. Name it once: folder("C:/Users/me/Documents/data").
     * A path that starts with ~ or is not absolute is looked for in Documents and in the home folder as well.
     */
    public static void folder(String path) {
        Path f = locate(path);
        if (f == null || !Files.isDirectory(f)) throw new IllegalArgumentException("No folder " + path + ".");
        folder = f;
    }

    private static Path locate(String path) {
        String s = path.strip();
        Path home = Path.of(System.getProperty("user.home"));
        if (s.startsWith("~")) return home.resolve(s.substring(1).replaceFirst("^[/\\\\]+", ""));
        for (Path b : new Path[]{Path.of(""), folder, home.resolve("Documents"), home}) { Path p = b.resolve(s); if (Files.exists(p)) return p; }
        return null;
    }

    /** The full path of a file, looked for by name in the folder and below it. */
    public static String find(String file) {
        Path p = locate(file);
        if (p != null) return p.toString();
        if (!folder.toString().isEmpty()) try (var w = Files.walk(folder.toRealPath())) {
            String n = Path.of(file).getFileName().toString();
            var r = w.filter(q -> q.getFileName().toString().equalsIgnoreCase(n)).findFirst();
            if (r.isPresent()) return r.get().toString();
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        throw new IllegalArgumentException("No file " + file + (folder.toString().isEmpty() ? ". Name its folder first: Trade.folder(\"...\")." : " in " + folder + " or its subfolders."));
    }

    /** Whether a file can be found. */
    public static boolean has(String file) { try { find(file); return true; } catch (IllegalArgumentException e) { return false; } }

    /** Reads a Stata (.dta), csv or Excel (.xlsx) file. */
    public static Table read(String file) {
        String f = find(file), l = f.toLowerCase(Locale.ROOT);
        return l.endsWith(".dta") ? Stata.read(f) : l.endsWith(".xlsx") ? Data.xlsx(f) : Data.csv(f);
    }

    // ------------------------------------------------------------------ data from the web

    /** Fifty large trading countries, as codes, ready to be used in {@link #bilateral} together with your own. */
    public static final String LARGE = "USA CHN DEU JPN GBR FRA NLD KOR ITA HKG BEL CAN MEX SGP IND ESP ARE CHE POL VNM MYS THA AUS TUR BRA IDN SAU AUT CZE SWE IRL HUN ZAF NOR DNK ROU PHL CHL ISR PRT FIN GRC ARG COL PER NGA EGY MAR DZA KAZ";

    private static List<String> names(String s) { return Countries.codes(s); }

    private static Table unctad(String select, int from, int to) {
        UNCTAD.quiet(true);
        try { return UNCTAD.query("TradeMatrix", select, "" + from, "" + to); } finally { UNCTAD.quiet(false); }
    }

    /** Trade in all goods among these countries, see {@link #bilateral(String, String, int, int)}. */
    public static Table bilateral(String countries, int from, int to) { return bilateral(countries, "TOTAL", from, to); }

    /**
     * Data for a gravity model: one row per exporter, importer and year, with trade in US$ (UNCTAD's trade matrix, exports as
     * reported by the exporter or estimated by UNCTAD, 0 where it lists none), GDP of both in US$ (GDP_EX, GDP_IM, World Bank)
     * and distance, border, language and colonial tie. product is TOTAL or a SITC code of one to three digits, such as 682.
     * Countries are codes or groups: "SADC KEN CHN".
     */
    public static Table bilateral(String countries, String product, int from, int to) {
        List<String> c = names(countries);
        if (c.size() < 3) throw new IllegalArgumentException("A gravity model needs three countries or more.");
        String l = String.join("+", c);
        Table t = unctad("Economy=" + l + " Partner=" + l + " Flow=02 Product=" + product, from, to);
        Map<String, Double> v = new HashMap<>();
        String[] a = Cols.text(t, "Economy"), b = Cols.text(t, "Partner");
        int[] y = Cols.years(t, "time");
        double[] x = Cols.num(t, "value");
        Set<Integer> have = new TreeSet<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < x.length; i++) { v.put(a[i] + b[i] + y[i], x[i]); have.add(y[i]); seen.add(a[i]); }
        List<String> none = c.stream().filter(k -> !seen.contains(k)).toList();
        if (!none.isEmpty()) System.out.println("No exports in UNCTAD's matrix for: " + String.join(" ", none) + ". Left out.");
        c = c.stream().filter(seen::contains).toList();
        Map<String, Double> g = gdp(c, from, to);
        StringColumn ex = StringColumn.create("exporter"), im = StringColumn.create("importer");
        IntColumn yr = IntColumn.create("year");
        DoubleColumn tr = DoubleColumn.create("trade"), gx = DoubleColumn.create("GDP_EX"), gm = DoubleColumn.create("GDP_IM");
        for (int q : have) for (String i : c) for (String j : c) {
            if (i.equals(j)) continue;
            ex.append(i); im.append(j); yr.append(q); tr.append(v.getOrDefault(i + j + q, 0.0)); gx.append(g.getOrDefault(i + q, Double.NaN)); gm.append(g.getOrDefault(j + q, Double.NaN));
        }
        return Cols.nice(Countries.addTo(Table.create("Bilateral trade" + (product.equals("TOTAL") ? "" : ", SITC " + product) + ", US$", ex, im, yr, tr, gx, gm)));
    }

    private static Map<String, Double> gdp(List<String> c, int from, int to) {
        Table w;
        WDI.quiet(true);
        try { w = WDI.get(String.join(" ", c), "gdp=NY.GDP.MKTP.CD", from, to); } finally { WDI.quiet(false); }
        Map<String, Double> g = new HashMap<>();
        String[] k = Cols.text(w, "iso3");
        int[] y = Cols.years(w, "year");
        double[] v = Cols.num(w, "gdp");
        for (int i = 0; i < v.length; i++) if (!Double.isNaN(v[i])) g.put(k[i] + y[i], v[i]);
        return g;
    }

    /**
     * A rough measure of each country's output of goods, for {@link Gravity#domestic}: twice the value added of farming and
     * industry (World Bank), as inputs are about half of output. iso3, year, output (US$) and area (km2). Use gross output from
     * national accounts where you have it.
     */
    public static Table output(String countries, int from, int to) {
        Table w;
        WDI.quiet(true);
        try { w = WDI.get(String.join(" ", names(countries)), "farm=NV.AGR.TOTL.CD industry=NV.IND.TOTL.CD", from, to); } finally { WDI.quiet(false); }
        double[] a = Cols.num(w, "farm"), b = Cols.num(w, "industry"), o = new double[a.length], ar = new double[a.length];
        String[] k = Cols.text(w, "iso3");
        for (int i = 0; i < o.length; i++) { o[i] = 2 * (a[i] + b[i]); ar[i] = Countries.area(k[i]); }
        return Cols.nice(Table.create("Output of goods, US$", StringColumn.create("iso3", k), IntColumn.create("year", Cols.years(w, "year")), DoubleColumn.create("output", o), DoubleColumn.create("area", ar)));
    }

    /** Exports by product to the world, SITC groups of three digits, see {@link #products}. */
    public static Table exports(String countries, int from, int to) { return products(countries, "exports", "world", 3, from, to); }

    /** Imports by product from the world, SITC groups of three digits, see {@link #products}. */
    public static Table imports(String countries, int from, int to) { return products(countries, "imports", "world", 3, from, to); }

    /**
     * Trade by product from UNCTAD, in US$: country, product (SITC code of 1, 2 or 3 digits), product_label, year, value. flow is
     * exports or imports, partner is world or a code. Rows for the world (WLD) are added, for {@link Exports}.
     */
    public static Table products(String countries, String flow, String partner, int digits, int from, int to) {
        if (digits < 1 || digits > 3) throw new IllegalArgumentException("UNCTAD has SITC codes of 1, 2 or 3 digits.");
        boolean m = flow.toLowerCase(Locale.ROOT).startsWith("im");
        List<String> c = countries.strip().equalsIgnoreCase("all") ? List.of(Cols.text(Countries.table(), "iso3")) : names(countries);
        String w = partner.equalsIgnoreCase("world") ? "0000" : partner;
        Set<String> known = new HashSet<>();
        UNCTAD.quiet(true);
        try { known.addAll(List.of(Cols.text(UNCTAD.codeTable("TradeMatrix", "Economy"), "code"))); } finally { UNCTAD.quiet(false); }
        c = c.stream().filter(known::contains).toList();
        Table t = null;
        for (int i = 0; i < c.size(); i += 40) {                                 // the service limits the size of one request
            Table q = unctad("Economy=" + String.join("+", c.subList(i, Math.min(c.size(), i + 40))) + (i == 0 ? "+0000" : "") + " Partner=" + w + " Flow=" + (m ? "01" : "02"), from, to);
            t = t == null ? q : t.append(q);
        }
        String[] p = Cols.text(t, "Product"), l = Cols.text(t, "Product_label"), e = Cols.text(t, "Economy");
        int[] y = Cols.years(t, "time");
        double[] v = Cols.num(t, "value");
        StringColumn cc = StringColumn.create("country"), pc = StringColumn.create("product"), lc = StringColumn.create("product_label");
        IntColumn yc = IntColumn.create("year");
        DoubleColumn vc = DoubleColumn.create("value");
        for (int i = 0; i < v.length; i++) if (p[i].matches("\\d{" + digits + "}")) { cc.append(e[i].equals("0000") ? "WLD" : e[i]); pc.append(p[i]); lc.append(l[i]); yc.append(y[i]); vc.append(v[i]); }
        return Cols.nice(Table.create((m ? "Imports" : "Exports") + " by product, US$", cc, pc, lc, yc, vc));
    }

    /** One country's imports of a product by partner in one year, for {@link Smart}: partner, imports (US$) and a tariff, in %, the same for all to begin with. */
    public static Table importsFrom(String country, String product, int year, double tariff) {
        Table t = unctad("Economy=" + country + " Flow=01 Product=" + product, year, year);
        String[] a = Cols.text(t, "Partner");
        double[] v = Cols.num(t, "value");
        StringColumn p = StringColumn.create("partner");
        DoubleColumn m = DoubleColumn.create("imports"), r = DoubleColumn.create("tariff");
        for (int i = 0; i < v.length; i++) if (a[i].matches("[A-Z]{3}") && v[i] > 0) { p.append(a[i]); m.append(v[i]); r.append(tariff); }
        return Cols.nice(Table.create("Imports of " + country + ", " + year + ", US$", p, m, r).sortDescendingOn("imports"));
    }

    // ------------------------------------------------------------------ help

    /** Prints what the package does and which class does it. */
    public static void guide() {
        String[][] r = {
                {"Data from files", "Trade.read(\"file.dta\"), Trade.folder(path), Stata.variables(path)"},
                {"Data from the web", "Trade.bilateral, exports, imports, products, importsFrom, output"},
                {"Distance, borders, language", "Countries.addTo(table), Countries.pair(\"ZMB\", \"KEN\")"},
                {"What a country exports", "Exports.of(table): advantage, concentration, growth, margins ..."},
                {"Formulas on numbers", "Measures: grubelLloyd, theil, realExchangeRate ..."},
                {"Tariffs", "Tariffs.of(table): summary, by, swiss, cut, effectiveProtection"},
                {"Gravity model", "Gravity.of(table).ppml(terms, effects): summary, reset, percent"},
                {"General equilibrium", "fit.baseline().scenario(\"RTA=0 within CAN USA MEX\")"},
                {"Whole economy (CGE)", "Cge.nexus(samFile, Cge.SECTORS).worldPrice(\"metals\", 10).summary()"},
                {"World CGE, many sectors", "WorldCge.of(trade, gdp).tradeCosts(\"SADC\", -10).summary()"},
                {"Poverty and inequality", "Poverty.area(\"Rural\", 60, 78.8, 37.5, 44.4).with(cge, groups).summary()"},
                {"A paper from CGE results", "CgePaper p = new CgePaper(title, author, place); p.results(\"One\", r)"},
                {"Trade costs from trade", "Gravity.of(table).tradeCosts(sigma)"},
                {"Tariff cut, one importer", "Smart.of(table).cut(\"SADC\", 0): creation, diversion, duties, welfare"},
                {"Tariff cut, world market", "Gsim.of(table).free(\"EU CHN\"): prices, trade, welfare by country"},
                {"Who gains at home", "Households.of(survey, income, weight).price(10, sold, bought)"}};
        Out.print(new StringBuilder(Out.title("Trade economics in NJava")).append('\n').append(Out.block(new String[]{"task", "how"}, r, new boolean[]{false, false}, 2)).append('\n')
                .append(Out.reading("packageHelp(\"trade\") has more. example(\"trade\", \"trade_gravity\") opens an example.")));
    }
}
