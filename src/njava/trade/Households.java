package njava.trade;

import njava.Out;
import tech.tablesaw.api.*;

import java.util.*;

/**
 * Who gains and who loses from price and wage changes, from a household survey (the first-order effects of Deaton): a household
 * gains in proportion to the share of its income from selling a good less the share of its spending on it.
 *
 * <pre>
 *   Households h = Households.of(survey, "income", "weight");        // weight may be null
 *   Households r = h.price(10, "maize_sold", "maize_bought").wage(2, "labour");
 *   r.summary();   r.byGroup(5);   r.plot(10);
 * </pre>
 *
 * Shares are in the columns of the table, as fractions of the household's total income or spending (0.25 for a quarter).
 * Effects are in % of that total.
 */
public final class Households {
    private final Table t;
    private final double[] y, w, effect;
    private final String what;

    private Households(Table t, double[] y, double[] w, double[] effect, String what) { this.t = t; this.y = y; this.w = w; this.effect = effect; this.what = what; }

    /** One row per household. income is income or spending per head, used to sort households; weight is the survey weight, or null. */
    public static Households of(Table t, String income, String weight) {
        double[] y = Cols.num(t, income), w = weight == null ? new double[y.length] : Cols.num(t, weight);
        if (weight == null) Arrays.fill(w, 1);
        return new Households(t, y, w, new double[y.length], "");
    }

    private Households add(double[] d, String how) { double[] e = effect.clone(); for (int i = 0; i < e.length; i++) e[i] += d[i]; return new Households(t, y, w, e, what.isEmpty() ? how : what + "; " + how); }

    /**
     * A price change in %, for a good that households sell and buy. sold and bought are the columns with its shares in income and
     * spending; either may be null.
     */
    public Households price(double percent, String sold, String bought) {
        double[] a = sold == null ? null : Cols.num(t, sold), b = bought == null ? null : Cols.num(t, bought), d = new double[y.length];
        for (int i = 0; i < d.length; i++) d[i] = percent * ((a == null ? 0 : Measures.nz(a[i])) - (b == null ? 0 : Measures.nz(b[i])));
        return add(d, "price " + (percent > 0 ? "+" : "") + Out.f(percent, 1) + "% (" + (sold == null ? "" : sold) + (sold != null && bought != null ? ", " : "") + (bought == null ? "" : bought) + ")");
    }

    /** A new tariff on that good, both rates in %. passThrough is the share of the change in the border price that reaches households (1 for all). */
    public Households tariff(double from, double to, double passThrough, String sold, String bought) { return price(100 * passThrough * ((100 + to) / (100 + from) - 1), sold, bought); }

    /** A change of wages in %, with the column that holds the share of wages in income. */
    public Households wage(double percent, String share) { return add(Arrays.stream(Cols.num(t, share)).map(v -> percent * Measures.nz(v)).toArray(), "wages " + (percent > 0 ? "+" : "") + Out.f(percent, 1) + "%"); }

    /** The effect on each household, % of its income. */
    public double[] effect() { return effect.clone(); }

    private double mean(double[] v) { double a = 0, b = 0; for (int i = 0; i < v.length; i++) if (!Double.isNaN(v[i]) && !Double.isNaN(w[i])) { a += v[i] * w[i]; b += w[i]; } return a / b; }

    /** Households in k groups of equal (weighted) number from poorest to richest: group, income, effect, winners (%). */
    public Table byGroup(int k) {
        Integer[] o = new Integer[y.length];
        for (int i = 0; i < o.length; i++) o[i] = i;
        Integer[] q = Arrays.stream(o).filter(i -> !Double.isNaN(y[i]) && w[i] > 0).toArray(Integer[]::new);
        Arrays.sort(q, Comparator.comparingDouble(i -> y[i]));
        double tot = 0, run = 0;
        for (int i : q) tot += w[i];
        double[] n = new double[k], in = new double[k], e = new double[k], win = new double[k], id = new double[k];
        for (int i : q) { int g = Math.min(k - 1, (int) (k * (run + w[i] / 2) / tot)); run += w[i]; n[g] += w[i]; in[g] += w[i] * y[i]; e[g] += w[i] * effect[i]; if (effect[i] > 0) win[g] += w[i]; }
        for (int g = 0; g < k; g++) { id[g] = g + 1; in[g] /= n[g]; e[g] /= n[g]; win[g] *= 100 / n[g]; }
        return Cols.nice(Table.create("Effects by income group", DoubleColumn.create("group", id), DoubleColumn.create("income", in), DoubleColumn.create("effect", e), DoubleColumn.create("winners", win)));
    }

    /** Prints the average effect, winners and losers, and the effect by fifth of the income distribution. */
    public void summary() {
        double m = mean(effect), wn = mean(Arrays.stream(effect).map(v -> v > 1e-12 ? 100 : 0).toArray()), ls = mean(Arrays.stream(effect).map(v -> v < -1e-12 ? 100 : 0).toArray());
        Table g = byGroup(5);
        double[] in = Cols.num(g, "income"), e = Cols.num(g, "effect"), v = Cols.num(g, "winners");
        String[][] r = new String[5][];
        for (int i = 0; i < 5; i++) r[i] = new String[]{(i + 1) + (i == 0 ? " (poorest)" : i == 4 ? " (richest)" : ""), Out.f(in[i], 1), Out.f(e[i], 2), Out.f(v[i], 1)};
        StringBuilder o = new StringBuilder(Out.title("Effects on households")).append('\n').append(Out.kv("change", what.isEmpty() ? "none" : what)).append('\n').append(Out.kv("households", "" + y.length, "average effect", Out.f(m, 2) + "%")).append('\n');
        o.append(Out.kv("winners", Out.f(wn, 1) + "%", "losers", Out.f(ls, 1) + "%")).append('\n').append(Out.block(new String[]{"fifth", "income", "effect, %", "winners, %"}, r, new boolean[]{false, true, true, true}, 2)).append('\n');
        o.append(Out.reading(Math.abs(e[0] - e[4]) < 0.005 ? "Poor and rich are affected alike." : e[0] > e[4] ? "The change favours the poorest fifth over the richest." : "The change favours the richest fifth over the poorest.")).append('\n');
        o.append(Out.reading("Effects are first-order: households do not yet change what they buy, sell or work."));
        Out.print(o);
    }

    /** Draws the average effect by income group. */
    public void plot(int groups) {
        String[] n = new String[groups];
        for (int i = 0; i < groups; i++) n[i] = "" + (i + 1);
        Charts.draw("Effect on households by income group", "Group, poorest to richest", "Change, % of income", n, Cols.num(byGroup(groups), "effect"));
    }
}
