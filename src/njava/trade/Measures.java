package njava.trade;

import java.util.Arrays;

/**
 * The formulas of descriptive trade analysis, on plain numbers. {@link Exports} and {@link Tariffs} apply many of them to
 * whole tables.
 *
 * <pre>
 *   Measures.openness(10.2, 9.8, 25.3);                  // (X + M) / GDP, %
 *   Measures.grubelLloyd(1000, 600);                     // 0.75
 *   Measures.complementarity(exportsOfA, importsOfB);    // 0 to 100
 * </pre>
 */
public final class Measures {
    private Measures() {}

    private static void same(double[] a, double[] b) { if (a.length != b.length) throw new IllegalArgumentException("The two lists need the same length: " + a.length + " and " + b.length + "."); }

    /** Exports plus imports over GDP, %. */
    public static double openness(double exports, double imports, double gdp) { return 100 * (exports + imports) / gdp; }

    /** Intra-industry trade in one product (Grubel and Lloyd): 1 - |X - M|/(X + M). 1 is all two-way trade, 0 none. */
    public static double grubelLloyd(double exports, double imports) { return 1 - Math.abs(exports - imports) / (exports + imports); }

    /** The index for a group of products: each product's own index, weighted by its share of trade. */
    public static double grubelLloyd(double[] exports, double[] imports) {
        same(exports, imports);
        double d = 0, s = 0;
        for (int i = 0; i < exports.length; i++) { d += Math.abs(exports[i] - imports[i]); s += exports[i] + imports[i]; }
        return 1 - d / s;
    }

    /** Overlap trade: the smaller flow over the larger. */
    public static double overlap(double exports, double imports) { return Math.min(exports, imports) / Math.max(exports, imports); }

    /** Similarity of two countries' size, from 0 to 0.5 (equal): 1 - (Yi/(Yi+Yj))^2 - (Yj/(Yi+Yj))^2. */
    public static double similarity(double gdpA, double gdpB) { double a = gdpA / (gdpA + gdpB); return 1 - a * a - (1 - a) * (1 - a); }

    /** Herfindahl index of concentration: the sum of squared shares, from 1/n to 1. */
    public static double herfindahl(double... values) { double s = Cols.sum(values), h = 0; for (double v : values) if (!Double.isNaN(v)) h += v / s * v / s; return h; }

    /** Herfindahl index from 0 (all equal) to 1 (one product). Products that are not exported count: give them as 0. */
    public static double herfindahlNormalised(double... values) { double n = Arrays.stream(values).filter(v -> !Double.isNaN(v)).count(); return (herfindahl(values) - 1 / n) / (1 - 1 / n); }

    /** Theil index of concentration, from 0 (all equal) to ln(n). */
    public static double theil(double... values) {
        double n = Arrays.stream(values).filter(v -> !Double.isNaN(v)).count(), m = Cols.sum(values) / n, t = 0;
        for (double v : values) if (v > 0) t += v / m * Math.log(v / m);
        return t / n;
    }

    /** Revealed comparative advantage (Balassa): the product's share in a country's exports over its share in world exports. */
    public static double rca(double productExports, double totalExports, double worldProduct, double worldTotal) { return productExports / totalExports / (worldProduct / worldTotal); }

    /** RCA on a scale from -1 to 1: (RCA - 1)/(RCA + 1). */
    public static double rcaNormalised(double rca) { return (rca - 1) / (rca + 1); }

    /** Relative intensity of trade: country's exports of a product to a partner, relative to all its exports of the product, over the same for all products. */
    public static double intensity(double productToPartner, double product, double allToPartner, double all) { return productToPartner / product / (allToPartner / all); }

    /** Complementarity of one country's exports with another's imports by product: 100 is a perfect match, 0 none. */
    public static double complementarity(double[] exports, double[] imports) {
        same(exports, imports);
        double x = Cols.sum(exports), m = Cols.sum(imports), d = 0;
        for (int i = 0; i < exports.length; i++) d += Math.abs(nz(imports[i]) / m - nz(exports[i]) / x);
        return 100 * (1 - d / 2);
    }

    static double nz(double v) { return Double.isNaN(v) ? 0 : v; }

    /** Bilateral real exchange rate: the nominal rate (home currency per foreign) times foreign over home prices. A fall is a loss of competitiveness. */
    public static double realExchangeRate(double nominal, double homePrices, double foreignPrices) { return nominal * foreignPrices / homePrices; }

    /** Real effective exchange rate: bilateral real rates weighted by trade. Give rates as indices (base = 100) when currencies differ. */
    public static double effectiveRate(double[] realRates, double[] trade) { same(realRates, trade); double s = 0; for (int i = 0; i < trade.length; i++) s += realRates[i] * trade[i]; return s / Cols.sum(trade); }

    /** Barter terms of trade: export over import prices, as an index. */
    public static double termsOfTrade(double exportPrice, double importPrice) { return 100 * exportPrice / importPrice; }

    /** Income terms of trade: barter terms of trade times the volume of exports, what exports can buy abroad. */
    public static double incomeTermsOfTrade(double exportPrice, double importPrice, double exportVolume) { return exportPrice / importPrice * exportVolume; }

    /** Imported inputs in exports, % (Hummels, Ishii and Yi): inputs[i][j] is what sector j buys from i, imported[i] the imported share of i, output and exports by sector. */
    public static double verticalSpecialisation(double[][] inputs, double[] imported, double[] output, double[] exports) {
        double v = 0;
        for (int j = 0; j < output.length; j++) for (int i = 0; i < imported.length; i++) v += inputs[i][j] * imported[i] / output[j] * exports[j];
        return 100 * v / Cols.sum(exports);
    }
}
