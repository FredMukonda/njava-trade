package njava.trade;

import njava.Out;
import tech.tablesaw.api.*;

import java.util.*;

/**
 * What a tariff cut does to one country's imports: trade creation, trade diversion, duties and welfare, product by product
 * (the SMART model of UNCTAD and the World Bank). World prices do not react unless a finite supply elasticity is set.
 *
 * <pre>
 *   Smart s = Smart.of(t).elasticities(-1.2, 1.5);        // columns partner, imports, tariff; product is optional
 *   Smart r = s.cut("ZAF TZA", 0);                        // free access for two partners
 *   r.summary();   r.table();   r.plot(10);
 * </pre>
 *
 * Rates are in %. Creation is imports * elasticity * dt/(1 + t). Diversion moves imports between partners by the elasticity of
 * substitution times the change in each partner's price against the average of all, so it adds up to zero, and nobody loses more
 * than they sell. For one favoured partner this is the guide's formula, Mi*Ml/(Mi + Ml) * substitution * dt/(1 + t).
 */
public final class Smart {
    private final String[] product, partner;
    private final double[] m, t0, t1, eps;
    private double sub = 1.5, supply = Double.POSITIVE_INFINITY;
    private String what = "no change";
    private double[] tc, td, price;

    private Smart(String[] product, String[] partner, double[] m, double[] t0, double[] t1, double[] eps) { this.product = product; this.partner = partner; this.m = m; this.t0 = t0; this.t1 = t1; this.eps = eps; }

    /**
     * Imports by partner (column partner, exporter or country), imports (or trade, value) and tariff in %, one row per partner and
     * product. A column elasticity gives import demand elasticities by row; a column new_tariff gives the rates after the reform.
     */
    public static Smart of(Table t) {
        String p = Cols.find(t, Cols.PRODUCT);
        String[] a = Cols.text(t, Cols.need(t, "partner", "partner", "exporter", "country", "origin", "iso3")), b = p == null ? new String[a.length] : Cols.text(t, p);
        if (p == null) Arrays.fill(b, "all");
        double[] m = Cols.num(t, Cols.need(t, "value of imports", "imports", "trade", "value")).clone(), r = Cols.num(t, Cols.need(t, "tariff", "tariff", "rate", "applied", "mfn", "ahs")).clone();
        for (int i = 0; i < m.length; i++) { if (Double.isNaN(m[i])) m[i] = 0; if (Double.isNaN(r[i])) throw new IllegalArgumentException("Row " + (i + 1) + " (" + a[i] + ", " + b[i] + ") has no tariff."); }
        String e = Cols.find(t, "elasticity", "demand_elasticity"), n = Cols.find(t, "new_tariff", "tariff_new", "new_rate");
        double[] el = new double[m.length];
        Arrays.fill(el, 1);
        if (e != null) { double[] x = Cols.num(t, e); for (int i = 0; i < el.length; i++) el[i] = Math.abs(x[i]); }
        Smart s = new Smart(b, a, m, r, n == null ? r.clone() : Cols.num(t, n).clone(), el);
        if (n != null) { s.what = "rates in the column " + n; s.solve(); }
        return s;
    }

    private Smart copy() { Smart s = new Smart(product, partner, m, t0, t1.clone(), eps.clone()); s.sub = sub; s.supply = supply; s.what = what; return s; }

    /** Elasticities of import demand (its size counts, -1.2 and 1.2 are the same) and of substitution between partners (1.5 unless set). */
    public Smart elasticities(double demand, double substitution) { Smart s = copy(); Arrays.fill(s.eps, Math.abs(demand)); s.sub = Math.abs(substitution); s.solve(); return s; }

    /** Substitution alone, when the table has its own demand elasticities. */
    public Smart substitution(double e) { Smart s = copy(); s.sub = Math.abs(e); s.solve(); return s; }

    /** Elasticity of export supply. Large values (99) hold world prices; small ones let exporters keep part of a cut. */
    public Smart supply(double e) { Smart s = copy(); s.supply = Math.abs(e); s.solve(); return s; }

    /** A new rate, in %, for these partners (codes, a group such as SADC, or "all"). Rates already below it stay. */
    public Smart cut(String partners, double newRate) { return set(partners, r -> Math.min(r, newRate), "tariff " + Out.f(newRate, 1) + "% for " + partners); }

    /** All rates of these partners cut by a percentage. */
    public Smart cutBy(String partners, double percent) { return set(partners, r -> r * (1 - percent / 100), "tariffs cut by " + Out.f(percent, 0) + "% for " + partners); }

    private Smart set(String partners, java.util.function.DoubleUnaryOperator f, String how) {
        Smart s = copy();
        boolean all = partners.strip().equalsIgnoreCase("all");
        Set<String> p = all ? Set.of() : new HashSet<>(Countries.codes(partners));
        int hit = 0;
        for (int i = 0; i < m.length; i++) if (all || p.contains(partner[i]) || partner[i].equalsIgnoreCase(partners.strip())) { s.t1[i] = f.applyAsDouble(t1[i]); hit++; }
        if (hit == 0) throw new IllegalArgumentException("None of \"" + partners + "\" is a partner in the data: " + String.join(" ", new TreeSet<>(List.of(partner))) + ".");
        s.what = what.equals("no change") ? how : what + "; " + how;
        s.solve();
        return s;
    }

    private void solve() {
        int n = m.length;
        tc = new double[n]; td = new double[n]; price = new double[n];
        Map<String, List<Integer>> g = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) g.computeIfAbsent(product[i], k -> new ArrayList<>()).add(i);
        for (List<Integer> l : g.values()) {
            double s = 0, avg = 0, loss = 1;
            for (int i : l) {
                double cut = (t0[i] - t1[i]) / (100 + t0[i]);                          // fall in the price paid, at given world prices
                price[i] = Double.isInfinite(supply) ? 0 : 100 * cut * eps[i] / (supply + eps[i]);
                tc[i] = m[i] * cut * (Double.isInfinite(supply) ? eps[i] : supply * eps[i] / (supply + eps[i]));
                s += m[i]; avg += m[i] * cut;
            }
            if (s <= 0) continue;
            avg /= s;
            for (int i : l) { td[i] = sub * m[i] * ((t0[i] - t1[i]) / (100 + t0[i]) - avg); if (m[i] > 0) loss = Math.max(loss, -td[i] / m[i]); }
            for (int i : l) td[i] /= loss;
        }
    }

    private void need() { if (tc == null) throw new IllegalStateException("Change a tariff first: cut(\"ZAF\", 0)."); }

    /** One row per partner and product: imports, tariff, new_tariff, creation, diversion, change, change_pct, duties before and after. */
    public Table table() {
        need();
        int n = m.length;
        double[] ch = new double[n], pc = new double[n], r0 = new double[n], r1 = new double[n];
        for (int i = 0; i < n; i++) { ch[i] = tc[i] + td[i]; pc[i] = m[i] > 0 ? 100 * ch[i] / m[i] : Double.NaN; r0[i] = m[i] * t0[i] / 100; r1[i] = (m[i] + ch[i]) * t1[i] / 100; }
        return Cols.nice(Table.create("Tariff change", StringColumn.create("product", product), StringColumn.create("partner", partner), DoubleColumn.create("imports", m), DoubleColumn.create("tariff", t0), DoubleColumn.create("new_tariff", t1),
                DoubleColumn.create("creation", tc), DoubleColumn.create("diversion", td), DoubleColumn.create("change", ch), DoubleColumn.create("change_pct", pc), DoubleColumn.create("duties", r0), DoubleColumn.create("new_duties", r1)));
    }

    /**
     * Totals: get("imports"), get("creation"), get("diversion") (value moved between partners), get("change"), get("duties"),
     * get("new_duties"), get("welfare") and get("consumers").
     */
    public double get(String what) {
        need();
        double s = 0;
        for (int i = 0; i < m.length; i++) {
            double ch = tc[i] + td[i];
            s += switch (what) {
                case "imports" -> m[i]; case "creation", "change" -> tc[i]; case "diversion" -> Math.max(0, td[i]);
                case "duties" -> m[i] * t0[i] / 100; case "new_duties" -> (m[i] + ch) * t1[i] / 100;
                case "welfare" -> (t0[i] + t1[i]) / 200 * ch - m[i] * price[i] / 100;
                case "consumers" -> (t0[i] + t1[i]) / 200 * ch - m[i] * price[i] / 100 - ((m[i] + ch) * t1[i] - m[i] * t0[i]) / 100;
                default -> throw new IllegalArgumentException("No \"" + what + "\". Choose from: imports creation diversion change duties new_duties consumers welfare.");
            };
        }
        return s;
    }

    /** Totals by product or partner: by("product"), by("partner"). */
    public Table by(String what) {
        need();
        boolean p = what.equalsIgnoreCase("partner");
        if (!p && !what.equalsIgnoreCase("product")) throw new IllegalArgumentException("Use by(\"product\") or by(\"partner\").");
        String[] k = p ? partner : product;
        Map<String, double[]> r = new TreeMap<>();
        for (int i = 0; i < m.length; i++) {
            double[] v = r.computeIfAbsent(k[i], q -> new double[6]);
            v[0] += m[i]; v[1] += tc[i]; v[2] += td[i]; v[3] += tc[i] + td[i]; v[4] += m[i] * t0[i] / 100; v[5] += (m[i] + tc[i] + td[i]) * t1[i] / 100;
        }
        Table t = Table.create("Tariff change by " + what, StringColumn.create(what.toLowerCase(Locale.ROOT), r.keySet()));
        String[] h = {"imports", "creation", "diversion", "change", "duties", "new_duties"};
        for (int j = 0; j < 6; j++) { int q = j; t.addColumns(DoubleColumn.create(h[j], r.values().stream().mapToDouble(v -> v[q]).toArray())); }
        return Cols.nice(t.sortDescendingOn("change"));
    }

    /** Prints totals and the partners (or products) whose sales change most. */
    public void summary() {
        need();
        double i0 = get("imports"), r0 = get("duties"), r1 = get("new_duties");
        double lo = Arrays.stream(eps).min().orElse(1), hi = Arrays.stream(eps).max().orElse(1);
        StringBuilder o = new StringBuilder(Out.title("Effects of a tariff change on imports")).append('\n');
        o.append(Out.kv("reform", what)).append('\n').append(Out.kv("elasticities", "demand " + (lo == hi ? Out.f(-lo, 2) : Out.f(-hi, 2) + " to " + Out.f(-lo, 2)) + ", substitution " + Out.f(sub, 2) + ", supply " + (Double.isInfinite(supply) ? "infinite" : Out.f(supply, 1)))).append('\n');
        String[][] r = {{"imports before", i0 + ""}, {"trade creation", get("creation") + ""}, {"trade diversion", get("diversion") + ""}, {"duties before", r0 + ""}, {"duties after", r1 + ""}, {"change in duties", r1 - r0 + ""}, {"gain of buyers", get("consumers") + ""}, {"net gain", get("welfare") + ""}};
        for (String[] s : r) { double v = Double.parseDouble(s[1]); s[1] = Exports.big(v); }
        for (int i = 0; i < r.length; i++) r[i] = new String[]{r[i][0], r[i][1], i == 0 ? "" : Out.f(100 * (new double[]{0, get("creation"), get("diversion"), r0, r1, r1 - r0, get("consumers"), get("welfare")}[i]) / i0, 2)};
        o.append(Out.block(new String[]{"total", "value", "% of imports"}, r, new boolean[]{false, true, true}, 2)).append('\n');
        for (String k : new String[]{"partner", "product"}) {
            Table t = by(k);
            if (t.rowCount() < 2) continue;
            String[] n = Cols.text(t, k);
            double[] a = Cols.num(t, "imports"), b = Cols.num(t, "creation"), c = Cols.num(t, "diversion"), d = Cols.num(t, "change");
            List<String[]> q = new ArrayList<>();
            for (int i = 0; i < n.length; i++) {
                if (n.length > 12 && i == 6) q.add(new String[]{"...", "", "", "", "", ""});
                if (n.length <= 12 || i < 6 || i >= n.length - 6) q.add(new String[]{n[i], Exports.big(a[i]), Exports.big(b[i]), Exports.big(c[i]), Exports.big(d[i]), a[i] > 0 ? Out.f(100 * d[i] / a[i], 1) : ""});
            }
            o.append(Out.section("By " + k)).append('\n').append(Out.block(new String[]{k, "imports", "creation", "diversion", "change", "%"}, q.toArray(new String[0][]), new boolean[]{false, true, true, true, true, true}, 2)).append('\n');
        }
        o.append(Out.reading("Creation is new imports. Diversion is imports that move from one partner to another. The net gain is the gain of buyers plus the change in duties" + (Double.isInfinite(supply) ? "." : "; part of the cut goes to foreign sellers as a higher price.")));
        Out.print(o);
    }

    /** Draws the k partners whose sales change most. */
    public void plot(int k) { need(); Table t = by("partner"); Charts.bars("Change in imports: " + what, "Value", Cols.text(t, "partner"), Cols.num(t, "change"), k); }
}
