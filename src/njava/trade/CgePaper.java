package njava.trade;

import njava.Out;
import njava.Plot;
import org.knowm.xchart.*;
import org.knowm.xchart.internal.chartpart.Chart;
import org.knowm.xchart.style.Styler;
import tech.tablesaw.api.*;

import java.awt.Color;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Writes a research paper from the results of a {@link Cge} model: title page, abstract, numbered sections, numbered tables and
 * figures, equations and references, saved as a Word file (.docx) and as LaTeX (.tex with its graphs, for Overleaf).
 *
 * <pre>
 *   CgePaper p = new CgePaper("Copper prices and welfare in Zambia", "My name", "My university");
 *   p.summary("What the paper asks, does and finds.", "copper, CGE model, Zambia", "C68, Q33");
 *   p.heading("Introduction");      p.text("Why the question matters ...");
 *   p.heading("Data");              p.data(model);                     // tables of the economy in the base year
 *   p.heading("The model");         p.model(model);                    // equations, closure and elasticities
 *   p.heading("Results");           p.results("Copper +10%", r1, "Copper -10%", r2);    // tables and figures
 *   p.poverty("Now", now, "Then", then);
 *   p.heading("Conclusion");        p.text("...");
 *   p.reference("Author (year). Title. Publisher.");
 *   p.save("output/my_paper");
 * </pre>
 *
 * Everything appears in the order in which it is added. {@link #table}, {@link #figure} and {@link #equation} add your own.
 */
public final class CgePaper {
    private record Part(String kind, String text, String[][] cells, Chart<?, ?> chart, String note) {}

    private final String title, author, place;
    private final List<Part> parts = new ArrayList<>();
    private final TreeSet<String> refs = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    private final Map<String, String> labels = new HashMap<>(Map.of("headcount", "Poverty rate", "gap", "Poverty gap", "severity", "Poverty severity", "mean", "Mean"));
    private int tables, figures;

    public CgePaper(String title, String author, String institution) { this.title = title; this.author = author; this.place = institution; }

    private CgePaper add(String kind, String text) { parts.add(new Part(kind, text.strip(), null, null, "")); return this; }

    // ------------------------------------------------------------------ writing

    /** The abstract, keywords and JEL codes. */
    public void summary(String text, String keywords, String jel) { add("abstract", text); add("keywords", keywords); add("jel", jel); }

    /** Words to print instead of the model's codes in all tables and figures that follow: "maiz=Maize; hhd-r1=Rural, poorest". */
    public void names(String codes) {
        for (String p : codes.split(";")) { if (p.isBlank()) continue; int q = p.indexOf('='); if (q < 1) throw new IllegalArgumentException("Write names like \"maiz=Maize; hhd-r1=Rural, poorest\"."); labels.put(p.substring(0, q).strip().toLowerCase(Locale.ROOT), p.substring(q + 1).strip()); }
    }

    private String label(String s) { return labels.getOrDefault(s.toLowerCase(Locale.ROOT), s.replace('_', ' ')); }

    /** A numbered section. */
    public void heading(String text) { add("h1", text); }

    /** A numbered subsection. */
    public void subheading(String text) { add("h2", text); }

    /** A paragraph. An empty line starts a new one. */
    public void text(String text) { for (String s : text.split("\\n\\s*\\n")) if (!s.isBlank()) add("p", s.replaceAll("\\s+", " ")); }

    /** One line of a list with bullets. */
    public void item(String text) { add("item", text); }

    /** A numbered equation in LaTeX's notation: letters, _{}, ^{}, \frac{}{}, \sum_{}, \prod_{} and Greek letters. Word gets a real equation. */
    public void equation(String latex) { add("eq", latex); }

    /** A reference. The list is sorted and printed at the end. */
    public void reference(String text) { refs.add(text.strip()); }

    /** The number that the next table gets, for use in the text. */
    public int nextTable() { return tables + 1; }

    /** The number that the next figure gets. */
    public int nextFigure() { return figures + 1; }

    /** A numbered table. note may be empty. Numbers get the given decimals; column names lose their underscores. */
    public void table(String caption, Table t, int decimals, String note) {
        int n = t.columnCount();
        String[][] c = new String[t.rowCount() + 1][n];
        for (int j = 0; j < n; j++) {
            String h = label(t.column(j).name());
            c[0][j] = j == 0 ? "" : h.substring(0, 1).toUpperCase(Locale.ROOT) + h.substring(1);
            boolean num = t.column(j) instanceof NumericColumn<?>;
            double[] v = num ? Cols.num(t, t.column(j).name()) : null;
            String[] s = num ? null : Cols.text(t, t.column(j).name());
            for (int i = 1; i < c.length; i++) c[i][j] = num ? fix(v[i - 1], decimals) : label(s[i - 1]);
        }
        table(caption, c, note);
    }

    /** A numbered table from its cells; the first row is the header. */
    public void table(String caption, String[][] cells, String note) {
        if (cells.length < 2) throw new IllegalArgumentException("A table needs a header and at least one row.");
        for (String[] r : cells) if (r.length != cells[0].length) throw new IllegalArgumentException("All rows of a table need the same number of cells.");
        tables++; parts.add(new Part("table", caption.strip(), cells, null, note == null ? "" : note.strip()));
    }

    /** A numbered figure from a chart, such as Poverty.chart(...) or Plot.bar(...). */
    public void figure(String caption, Chart<?, ?> chart) { figures++; parts.add(new Part("figure", caption.strip(), null, chart, "")); }

    static String fix(double v, int d) {
        if (Double.isNaN(v)) return "";
        String s = String.format(Locale.ROOT, "%,." + d + "f", v);
        return s.matches("-[0.,]+") ? s.substring(1) : s;
    }

    // ------------------------------------------------------------------ parts of a CGE paper

    /** Describes the data: the economy in the base year, its goods, and where households' income comes from. */
    public void data(Cge m) {
        double[] t = m.totals(); int[] n = m.sizes();
        text("The social accounting matrix (SAM) is grouped into " + n[0] + " activities, " + n[1] + " goods, " + n[2] + " factors of production and " + n[3] + " household groups. Table " + nextTable() + " shows the economy in the base year and Table " + (tables + 2) + " its structure by good.");
        String[] h = {"Household consumption", "Investment", "Government consumption", "Exports", "Imports", "GDP"};
        String[][] c = new String[7][];
        c[0] = new String[]{"", "Value", "% of GDP"};
        for (int i = 0; i < 6; i++) c[i + 1] = new String[]{h[i], fix(t[i], 0), fix(100 * t[i] / t[5], 1)};
        table("The economy in the base year", c, "Values in the units of the SAM.");
        table("Structure of the economy by good (%)", m.structureTable(), 1, "Output, exports and imports are shares of the total. Exported is the share of a good's output that is sold abroad and imported the share of its use that comes from abroad.");
        text("Table " + nextTable() + " shows where households' income comes from. These shares decide who gains when wages, land rents and profits change.");
        table("Sources of household income (%)", m.incomeTable(), 1, "Enterprises pay out profits. Transfers come from the government, other households and abroad.");
    }

    /** Describes the model: its equations, how markets close, and its elasticities. The text matches what {@link Cge} computes. */
    public void model(Cge m) {
        text("The model is a static computable general equilibrium model of a small open economy in the tradition of Lofgren, Harris and Robinson (2002). Firms minimise costs, households maximise utility, and prices clear all markets together. All prices are 1 in the base year and are measured against consumer prices.");
        subheading("Production");
        text("Activity a combines factors f with a constant elasticity of substitution and uses intermediate inputs in fixed proportions. The price of value added and the demand for factors are");
        equation("PVA_{a} = (\\sum_{f} \\delta_{fa} WF_{fa}^{1-\\sigma_{a}})^{\\frac{1}{1-\\sigma_{a}}}");
        equation("QF_{fa} = \\delta_{fa} \\frac{QVA_{a}}{\\phi_{a}} (\\frac{PVA_{a}}{WF_{fa}})^{\\sigma_{a}}");
        text("where WF is the return to a factor, QVA value added, \\phi productivity and \\sigma the elasticity of substitution. Activities earn no pure profits, so that revenue after tax equals the cost of inputs c and factors:");
        equation("PA_{a} (1-ta_{a}) QA_{a} = \\sum_{c} PQ_{c} QINT_{ca} + \\frac{PVA_{a} QVA_{a}}{\\phi_{a}}");
        subheading("Trade");
        text("Buyers regard home goods QD and imports QM as imperfect substitutes (Armington), and producers divide their output between home sales and exports QE with a constant elasticity of transformation:");
        equation("\\frac{QM_{c}}{QD_{c}} = \\theta_{c} (\\frac{PD_{c}}{PM_{c}})^{\\sigma^{q}_{c}}");
        equation("\\frac{QE_{c}}{QD_{c}} = \\gamma_{c} (\\frac{PE_{c}}{PD_{c}})^{\\sigma^{t}_{c}}");
        text("The country is small, so world prices are given. The price of imports is the world price times the exchange rate EXR and one plus the tariff:");
        equation("PM_{c} = pwm_{c} (1+tm_{c}) EXR");
        subheading("Households and welfare");
        text("Household h receives fixed shares of factor incomes YF, profits and transfers. After taxes and saving it spends EH" + (m.cobbDouglas() ? " with constant budget shares \\beta:" : " with a linear expenditure system; \\beta are marginal budget shares and \\kappa subsistence quantities:"));
        equation(m.cobbDouglas() ? "PQ_{c} QH_{ch} = \\beta_{ch} EH_{h}" : "PQ_{c} QH_{ch} = PQ_{c} \\kappa_{ch} + \\beta_{ch} (EH_{h} - \\sum_{k} PQ_{k} \\kappa_{kh})");
        text("The effect on a household's welfare is the equivalent variation, the money that would have done the same at base prices" + (m.cobbDouglas() ? ":" : "."));
        if (m.cobbDouglas()) equation("EV_{h} = \\frac{EH_{h}}{\\prod_{c} PQ_{c}^{\\beta_{ch}}} - EH^{0}_{h}");
        subheading("Markets and closure");
        text("The supply of each good equals its use by firms, households, government G and investment I, and the balance of payments is met with foreign saving FSAV fixed in foreign currency:");
        equation("QQ_{c} = \\sum_{a} QINT_{ca} + \\sum_{h} QH_{ch} + G_{c} + I_{c}");
        equation("\\sum_{c} pwm_{c} QM_{c} + PAY = \\sum_{c} pwe_{c} QE_{c} + REC + FSAV");
        text("where PAY and REC are factor incomes and transfers paid to and received from abroad." + (m.closureText().isEmpty() ? " Factors are fully employed and move freely between activities, and the volumes of investment and government consumption are fixed." : " The closure is as follows: " + labelled(m.closureText()) + "." + (m.closureText().contains("fixed real wage") ? "" : " All factors are fully employed.")));
        double[][] e = m.elasticities();
        String[] h = {"Home goods and imports (Armington)", "Home sales and exports (transformation)", "Factors of production"};
        String[][] c = new String[4][];
        c[0] = new String[]{"Substitution between", "Lowest", "Highest"};
        for (int i = 0; i < 3; i++) c[i + 1] = new String[]{h[i], fix(e[i][0], 1), fix(e[i][1], 1)};
        text("Table " + nextTable() + " lists the elasticities.");
        table("Elasticities of the model", c, "These are assumptions, not estimates for the country. The lowest and highest values over goods or activities are shown.");
        reference("Lofgren, H., Harris, R. L. and Robinson, S. (2002). A standard computable general equilibrium (CGE) model in GAMS. Microcomputers in Policy Research 5. Washington, DC: International Food Policy Research Institute.");
    }

    private String labelled(String t) { StringBuilder b = new StringBuilder(); for (String w : t.split(" ")) b.append(b.length() > 0 ? " " : "").append(labels.containsKey(w.toLowerCase(Locale.ROOT)) ? label(w).toLowerCase(Locale.ROOT) : w); return b.toString(); }
    private static String[] names(Object[] a) { String[] n = new String[a.length / 2]; for (int i = 0; i < n.length; i++) n[i] = String.valueOf(a[2 * i]); return n; }

    private static Cge[] models(Object[] a) {
        if (a.length < 2 || a.length % 2 != 0) throw new IllegalArgumentException("Give names and results in turn: results(\"Copper +10%\", r1, \"Copper -10%\", r2).");
        Cge[] m = new Cge[a.length / 2];
        for (int i = 0; i < m.length; i++) { if (!(a[2 * i + 1] instanceof Cge c)) throw new IllegalArgumentException("After the name \"" + a[2 * i] + "\" comes a Cge."); m[i] = c; }
        return m;
    }

    /** Side by side for several scenarios: the economy, output by activity, factors and households, and a figure of households' welfare. Give names and models in turn. */
    public void results(Object... namesAndModels) {
        String[] n = names(namesAndModels); Cge[] m = models(namesAndModels);
        String[][] k = {{"Real GDP", "real_gdp"}, {"Household consumption", "consumption"}, {"Investment", "investment"}, {"Government consumption", "government"}, {"Exports, volume", "exports"}, {"Imports, volume", "imports"}, {"Real exchange rate", "exchange_rate"}, {"Government revenue", "revenue"}, {"Welfare, % of consumption", "welfare"}, {"Added profits sent abroad, % of GDP", "profits_abroad"}};
        List<String[]> r = new ArrayList<>();
        r.add(head("", n));
        for (String[] q : k) { double[] v = Arrays.stream(m).mapToDouble(c -> c.get(q[1])).toArray(); if (q[1].equals("profits_abroad") && Arrays.stream(v).allMatch(z -> Math.abs(z) < 1e-9)) continue; r.add(row(q[0], v)); }
        text("Table " + nextTable() + " shows the effects on the economy, Table " + (tables + 2) + " on output by activity, Table " + (tables + 3) + " on wages and other factor returns, and Table " + (tables + 4) + " and Figure " + nextFigure() + " on the welfare of households.");
        table("Effects on the economy (change in %)", r.toArray(new String[0][]), "Changes compared with the same economy without the policy. A fall of the real exchange rate is an appreciation.");
        side("Effects on output by activity (change in %)", n, m, c -> c.activityTable(), "activity", "output", "");
        side("Effects on real factor returns (change in %)", n, m, c -> c.factorTable(), "factor", "return", "Returns are averages over activities, measured against consumer prices.");
        String[] hh = Cols.text(m[0].householdTable(), "household");
        side("Effects on household welfare (equivalent variation, % of consumption)", n, m, c -> c.householdTable(), "household", "welfare_pct", "");
        double[][] v = new double[m.length][];
        for (int i = 0; i < m.length; i++) v[i] = Cols.num(m[i].householdTable(), "welfare_pct");
        figure("Effects on household welfare (% of consumption)", bars("", "% of consumption", Arrays.stream(hh).map(this::label).toArray(String[]::new), n, v));
    }

    private static String[] head(String first, String[] n) { String[] h = new String[n.length + 1]; h[0] = first; System.arraycopy(n, 0, h, 1, n.length); return h; }
    private static String[] row(String first, double[] v) { String[] h = new String[v.length + 1]; h[0] = first; for (int i = 0; i < v.length; i++) h[i + 1] = fix(v[i], 1); return h; }

    private void side(String caption, String[] n, Cge[] m, java.util.function.Function<Cge, Table> f, String key, String column, String note) {
        String[] k = Cols.text(f.apply(m[0]), key);
        double[][] v = new double[m.length][];
        for (int i = 0; i < m.length; i++) { v[i] = Cols.num(f.apply(m[i]), column); if (v[i].length != k.length) throw new IllegalArgumentException("The scenarios must come from the same model."); }
        String[][] c = new String[k.length + 1][];
        c[0] = head("", n);
        for (int i = 0; i < k.length; i++) { double[] x = new double[m.length]; for (int j = 0; j < x.length; j++) x[j] = v[j][i]; c[i + 1] = row(label(k[i]), x); }
        table(caption, c, note);
    }

    /** Poverty and inequality for several situations: a table and a figure. Give names and populations in turn. */
    public void poverty(Object... namesAndPopulations) {
        Table t = Poverty.compare(namesAndPopulations);
        text("Table " + nextTable() + " and Figure " + nextFigure() + " show poverty and inequality.");
        table("Poverty and inequality (%)", t, 1, "The poverty rate is the share of people below the national poverty line, for the country and by area. The Gini coefficient runs from 0 (all equal) to 100.");
        CategoryChart c = Poverty.chart("headcount", namesAndPopulations);
        c.setTitle("");
        figure("Poverty rate (% of the population)", c);
    }

    /** Bars for several series side by side, for {@link #figure}: values[series][category]. */
    public static CategoryChart bars(String title, String yTitle, String[] categories, String[] series, double[][] values) {
        CategoryChart c = Plot.bar(title, "", yTitle, categories, values[0]);
        c.removeSeries(yTitle);
        Color[] col = {new Color(0, 82, 155), new Color(230, 130, 30), new Color(0, 140, 110), new Color(130, 130, 130), new Color(175, 60, 90), new Color(110, 90, 170)};
        for (int i = 0; i < series.length; i++) c.addSeries(series[i], Arrays.asList(categories), Arrays.stream(values[i]).boxed().toList()).setFillColor(col[i % col.length]);
        c.getStyler().setLegendVisible(series.length > 1).setLegendPosition(Styler.LegendPosition.OutsideS);
        c.getStyler().setLegendLayout(Styler.LegendLayout.Horizontal);
        c.getStyler().setLabelsVisible(false);
        c.getStyler().setXAxisMaxLabelCount(categories.length);
        c.getStyler().setAvailableSpaceFill(0.8);
        return c;
    }

    // ------------------------------------------------------------------ saving

    /** Saves the paper as Word (.docx) and LaTeX (.tex and its graphs). A file that is already there is never overwritten: the new one gets a number. */
    public void save(String file) {
        String f = file.replaceAll("(?i)\\.(docx|tex)$", "");
        Path dir = Path.of(f).toAbsolutePath().getParent();
        String stem = Path.of(f).getFileName().toString().replace(' ', '_'), name = stem;
        for (int k = 2; Files.exists(dir.resolve(name + ".docx")) || Files.exists(dir.resolve(name + ".tex")); k++) name = stem + "_" + k;
        try {
            Files.createDirectories(dir);
            List<byte[]> pics = new ArrayList<>();
            for (Part p : parts) if (p.kind.equals("figure")) pics.add(BitmapEncoder.getBitmapBytes(big(p.chart), BitmapEncoder.BitmapFormat.PNG));
            for (int i = 0; i < pics.size(); i++) Files.write(dir.resolve(name + "_figure" + (i + 1) + ".png"), pics.get(i));
            Files.writeString(dir.resolve(name + ".tex"), latex(name));
            word(dir.resolve(name + ".docx"), pics);
        } catch (IOException e) { throw new UncheckedIOException("Could not save the paper", e); }
        System.out.println("Saved " + dir.resolve(name + ".docx") + " (Word) and " + name + ".tex with its graphs (LaTeX): " + tables + " tables, " + figures + " figures, " + refs.size() + " references.");
    }

    private static final int W = 1500, H = 840;

    private static Chart<?, ?> big(Chart<?, ?> c) {            // large letters that stay readable in print
        try { java.lang.reflect.Field w = Chart.class.getDeclaredField("width"), h = Chart.class.getDeclaredField("height"); w.setAccessible(true); h.setAccessible(true); w.setInt(c, W); h.setInt(c, H); } catch (ReflectiveOperationException e) { return c; }
        java.awt.Font f = new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.PLAIN, 24);
        Styler s = c.getStyler();
        s.setChartTitleFont(f.deriveFont(java.awt.Font.BOLD, 28f)); s.setLegendFont(f); s.setChartTitleVisible(c.getTitle() != null && !c.getTitle().isBlank());
        if (s instanceof org.knowm.xchart.style.AxesChartStyler a) { a.setAxisTickLabelsFont(f); a.setAxisTitleFont(f); }
        if (s instanceof org.knowm.xchart.style.CategoryStyler a) a.setLabelsFont(f);
        return c;
    }

    // ------------------------------------------------------------------ equations

    private static final Map<String, String> GREEK = new HashMap<>();
    static { String[] g = "alpha α beta β gamma γ delta δ epsilon ε eta η theta θ kappa κ lambda λ mu μ pi π rho ρ sigma σ tau τ phi φ omega ω Delta Δ Sigma Σ Phi Φ Omega Ω times × cdot · leq ≤ geq ≥ neq ≠ lt < infty ∞".split(" "); for (int i = 0; i < g.length; i += 2) GREEK.put(g[i], g[i + 1]); }

    /** Turns LaTeX's notation into Word's. */
    private static final class Math2Word {
        final String s; int i = 0;
        Math2Word(String s) { this.s = s; }

        static String run(String t) { return t.isEmpty() ? "" : "<m:r><w:rPr><w:rFonts w:ascii=\"Cambria Math\" w:hAnsi=\"Cambria Math\"/></w:rPr><m:t xml:space=\"preserve\">" + xml(t) + "</m:t></m:r>"; }

        String group() {                                     // {...} or one sign
            while (i < s.length() && s.charAt(i) == ' ') i++;
            if (i < s.length() && s.charAt(i) == '{') { i++; String r = all('}'); i++; return r; }
            return atom();
        }

        String atom() {
            char c = s.charAt(i);
            if (c == '\\') {
                int j = ++i; while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
                String w = s.substring(j, i);
                if (w.equals("frac")) { String a = group(), b = group(); return "<m:f><m:num>" + a + "</m:num><m:den>" + b + "</m:den></m:f>"; }
                String g = GREEK.get(w);
                if (g == null) throw new IllegalArgumentException("The equation has \\" + w + ", which this package does not know. Greek letters, \\frac, \\sum and \\prod are known.");
                return run(g);
            }
            if (c == '(') { i++; String r = all(')'); i++; return "<m:d><m:e>" + r + "</m:e></m:d>"; }
            int j = i++;
            if (Character.isLetterOrDigit(c)) while (i < s.length() && Character.isLetterOrDigit(s.charAt(i))) i++;
            return run(c == '-' ? "−" : s.substring(j, i));
        }

        String all(char end) {
            StringBuilder b = new StringBuilder();
            while (i < s.length() && s.charAt(i) != end) {
                if (s.charAt(i) == ' ') { i++; continue; }
                String op = s.startsWith("\\sum", i) ? "∑" : s.startsWith("\\prod", i) ? "∏" : null;
                if (op != null) {
                    i += op.equals("∑") ? 4 : 5; String sub = "";
                    if (i < s.length() && s.charAt(i) == '_') { i++; sub = group(); }
                    while (i < s.length() && s.charAt(i) == ' ') i++;
                    StringBuilder body = new StringBuilder();              // up to the next plus, minus or equals
                    while (i < s.length() && s.charAt(i) != end && "+-=".indexOf(s.charAt(i)) < 0) { if (s.charAt(i) == ' ') i++; else body.append(scripted()); }
                    b.append("<m:nary><m:naryPr><m:chr m:val=\"").append(op).append("\"/><m:limLoc m:val=\"undOvr\"/><m:supHide m:val=\"1\"/></m:naryPr><m:sub>").append(sub).append("</m:sub><m:sup/><m:e>").append(body).append("</m:e></m:nary>");
                } else b.append(scripted());
            }
            if (end != 0 && i >= s.length()) throw new IllegalArgumentException("The equation lacks a closing " + end + ": " + s);
            return b.toString();
        }

        String scripted() {
            String a = atom(), sub = null, sup = null;
            while (i < s.length() && (s.charAt(i) == '_' || s.charAt(i) == '^')) if (s.charAt(i++) == '_') sub = group(); else sup = group();
            if (sub != null && sup != null) return "<m:sSubSup><m:e>" + a + "</m:e><m:sub>" + sub + "</m:sub><m:sup>" + sup + "</m:sup></m:sSubSup>";
            if (sub != null) return "<m:sSub><m:e>" + a + "</m:e><m:sub>" + sub + "</m:sub></m:sSub>";
            if (sup != null) return "<m:sSup><m:e>" + a + "</m:e><m:sup>" + sup + "</m:sup></m:sSup>";
            return a;
        }
    }

    /** Greek letters written as \sigma in a paragraph. */
    private static String greek(String t) { for (var g : GREEK.entrySet()) t = t.replaceAll("\\\\" + g.getKey() + "(?![A-Za-z])", g.getValue()); return t; }

    // ------------------------------------------------------------------ Word

    private static String xml(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;"); }
    private static String minus(String s) { return s.matches("-[\\d.,]+%?") ? "−" + s.substring(1) : s; }
    private static String run(String t, String pr) { return "<w:r>" + (pr.isEmpty() ? "" : "<w:rPr>" + pr + "</w:rPr>") + "<w:t xml:space=\"preserve\">" + xml(t) + "</w:t></w:r>"; }
    private static String par(String style, String extra, String runs) { return "<w:p><w:pPr>" + (style.isEmpty() ? "" : "<w:pStyle w:val=\"" + style + "\"/>") + extra + "</w:pPr>" + runs + "</w:p>"; }

    private void word(Path file, List<byte[]> pics) throws IOException {
        StringBuilder b = new StringBuilder();
        b.append(par("Title", "", run(title, ""))).append(par("Author", "", run(author, ""))).append(par("Author", "", run(place, "")));
        java.time.LocalDate d = java.time.LocalDate.now();
        b.append(par("Author", "<w:spacing w:after=\"360\"/>", run(d.getMonth().getDisplayName(java.time.format.TextStyle.FULL, Locale.ENGLISH) + " " + d.getYear(), "")));
        int h1 = 0, h2 = 0, tab = 0, fig = 0, eq = 0;
        for (Part p : parts) {
            String t = greek(p.text);
            switch (p.kind) {
                case "abstract" -> b.append(par("Author", "<w:keepNext/>", run("Abstract", "<w:b/>"))).append(par("Abstract", "", run(t, "")));
                case "keywords" -> b.append(par("Abstract", "", run("Keywords: ", "<w:b/>") + run(t, "")));
                case "jel" -> b.append(par("Abstract", "<w:spacing w:after=\"360\"/>", run("JEL codes: ", "<w:b/>") + run(t, "")));
                case "h1" -> { h1++; h2 = 0; b.append(par("Heading1", "", run(h1 + ". " + t, ""))); }
                case "h2" -> { h2++; b.append(par("Heading2", "", run(h1 + "." + h2 + " " + t, ""))); }
                case "p" -> b.append(par("", "", run(t, "")));
                case "item" -> b.append(par("Item", "", run("•\t" + t, "")));
                case "eq" -> { eq++; b.append("<w:p><w:pPr><w:tabs><w:tab w:val=\"center\" w:pos=\"4819\"/><w:tab w:val=\"right\" w:pos=\"9638\"/></w:tabs><w:jc w:val=\"left\"/></w:pPr><w:r><w:tab/></w:r><m:oMath>").append(new Math2Word(p.text).all((char) 0)).append("</m:oMath><w:r><w:tab/><w:t>(").append(eq).append(")</w:t></w:r></w:p>"); }
                case "table" -> { tab++; b.append(par("Caption", "<w:keepNext/>", run("Table " + tab + ". ", "<w:b/>") + run(t, ""))).append(grid(p.cells)).append(par("Note", "", p.note.isEmpty() ? "" : run("Notes: ", "<w:i/>") + run(greek(p.note), ""))); }
                case "figure" -> {
                    fig++; long cx = 5900000, cy = cx * H / W;
                    b.append(par("", "<w:keepNext/><w:jc w:val=\"center\"/>", "<w:r><w:drawing><wp:inline><wp:extent cx=\"" + cx + "\" cy=\"" + cy + "\"/><wp:docPr id=\"" + fig + "\" name=\"Figure " + fig + "\" descr=\"" + xml(t) + "\"/><a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"><pic:pic><pic:nvPicPr><pic:cNvPr id=\"" + fig + "\" name=\"figure" + fig + ".png\"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed=\"rIdF" + fig + "\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"" + cx + "\" cy=\"" + cy + "\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r>"))
                            .append(par("Caption", "<w:jc w:val=\"center\"/><w:spacing w:after=\"240\"/>", run("Figure " + fig + ". ", "<w:b/>") + run(t, "")));
                }
                default -> {}
            }
        }
        if (!refs.isEmpty()) { b.append(par("Heading1", "", run("References", ""))); for (String r : refs) b.append(par("Reference", "", run(r, ""))); }
        String ns = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:m=\"http://schemas.openxmlformats.org/officeDocument/2006/math\" xmlns:wp=\"http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing\" xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:pic=\"http://schemas.openxmlformats.org/drawingml/2006/picture\"";
        String top = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n", rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
        Map<String, byte[]> z = new LinkedHashMap<>();
        z.put("[Content_Types].xml", utf(top + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"png\" ContentType=\"image/png\"/><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/><Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/><Override PartName=\"/word/footer1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml\"/></Types>"));
        z.put("_rels/.rels", utf(top + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"" + rel + "officeDocument\" Target=\"word/document.xml\"/></Relationships>"));
        z.put("word/document.xml", utf(top + "<w:document " + ns + "><w:body>" + b + "<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rId2\"/><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1418\" w:right=\"1134\" w:bottom=\"1418\" w:left=\"1134\" w:header=\"709\" w:footer=\"709\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>"));
        StringBuilder rs = new StringBuilder("<Relationship Id=\"rId1\" Type=\"" + rel + "styles\" Target=\"styles.xml\"/><Relationship Id=\"rId2\" Type=\"" + rel + "footer\" Target=\"footer1.xml\"/>");
        for (int i = 1; i <= pics.size(); i++) rs.append("<Relationship Id=\"rIdF").append(i).append("\" Type=\"").append(rel).append("image\" Target=\"media/figure").append(i).append(".png\"/>");
        z.put("word/_rels/document.xml.rels", utf(top + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" + rs + "</Relationships>"));
        z.put("word/footer1.xml", utf(top + "<w:ftr " + ns + "><w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr><w:r><w:fldChar w:fldCharType=\"begin\"/></w:r><w:r><w:instrText xml:space=\"preserve\"> PAGE </w:instrText></w:r><w:r><w:fldChar w:fldCharType=\"separate\"/></w:r><w:r><w:t>1</w:t></w:r><w:r><w:fldChar w:fldCharType=\"end\"/></w:r></w:p></w:ftr>"));
        z.put("word/styles.xml", utf(top + "<w:styles " + ns + "><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\" w:cs=\"Times New Roman\" w:eastAsia=\"Times New Roman\"/><w:sz w:val=\"24\"/><w:lang w:val=\"en-GB\"/></w:rPr></w:rPrDefault></w:docDefaults>"
                + style("Normal", "Normal", "<w:spacing w:after=\"160\" w:line=\"340\" w:lineRule=\"auto\"/><w:jc w:val=\"both\"/>", "", true) + style("Title", "Title", "<w:spacing w:after=\"240\" w:line=\"240\" w:lineRule=\"auto\"/><w:jc w:val=\"center\"/>", "<w:b/><w:sz w:val=\"36\"/>", false)
                + style("Author", "Author", "<w:spacing w:after=\"60\" w:line=\"240\" w:lineRule=\"auto\"/><w:jc w:val=\"center\"/>", "", false) + style("Abstract", "Abstract", "<w:spacing w:after=\"120\" w:line=\"260\" w:lineRule=\"auto\"/><w:ind w:left=\"567\" w:right=\"567\"/>", "<w:sz w:val=\"22\"/>", false)
                + style("Heading1", "heading 1", "<w:keepNext/><w:spacing w:before=\"320\" w:after=\"140\" w:line=\"240\" w:lineRule=\"auto\"/><w:jc w:val=\"left\"/><w:outlineLvl w:val=\"0\"/>", "<w:b/><w:sz w:val=\"28\"/>", false) + style("Heading2", "heading 2", "<w:keepNext/><w:spacing w:before=\"200\" w:after=\"120\" w:line=\"240\" w:lineRule=\"auto\"/><w:jc w:val=\"left\"/><w:outlineLvl w:val=\"1\"/>", "<w:b/>", false)
                + style("Item", "Item", "<w:tabs><w:tab w:val=\"left\" w:pos=\"567\"/></w:tabs><w:spacing w:after=\"80\"/><w:ind w:left=\"567\" w:hanging=\"283\"/>", "", false) + style("Caption", "caption", "<w:spacing w:before=\"160\" w:after=\"80\" w:line=\"240\" w:lineRule=\"auto\"/><w:jc w:val=\"left\"/>", "<w:sz w:val=\"22\"/>", false)
                + style("Cell", "Cell", "<w:spacing w:before=\"20\" w:after=\"20\" w:line=\"240\" w:lineRule=\"auto\"/><w:jc w:val=\"left\"/>", "<w:sz w:val=\"19\"/>", false) + style("Note", "Note", "<w:spacing w:before=\"60\" w:after=\"240\" w:line=\"240\" w:lineRule=\"auto\"/>", "<w:sz w:val=\"18\"/>", false)
                + style("Reference", "Reference", "<w:spacing w:after=\"100\" w:line=\"260\" w:lineRule=\"auto\"/><w:ind w:left=\"567\" w:hanging=\"567\"/>", "", false) + "</w:styles>"));
        for (int i = 0; i < pics.size(); i++) z.put("word/media/figure" + (i + 1) + ".png", pics.get(i));
        try (ZipOutputStream o = new ZipOutputStream(Files.newOutputStream(file))) { for (var e : z.entrySet()) { o.putNextEntry(new ZipEntry(e.getKey())); o.write(e.getValue()); o.closeEntry(); } }
    }

    private static byte[] utf(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static String style(String id, String name, String p, String r, boolean first) { return "<w:style w:type=\"paragraph\"" + (first ? " w:default=\"1\"" : "") + " w:styleId=\"" + id + "\"><w:name w:val=\"" + name + "\"/>" + (first ? "" : "<w:basedOn w:val=\"Normal\"/>") + "<w:qFormat/><w:pPr>" + p + "</w:pPr><w:rPr>" + r + "</w:rPr></w:style>"; }

    /** A table with lines above and below, as journals print it. */
    private static String grid(String[][] c) {
        int n = c[0].length, total = 9638;
        int[] w = widths(c, total);
        StringBuilder b = new StringBuilder("<w:tbl><w:tblPr><w:tblW w:w=\"" + total + "\" w:type=\"dxa\"/><w:tblBorders><w:top w:val=\"single\" w:sz=\"12\" w:space=\"0\" w:color=\"000000\"/><w:bottom w:val=\"single\" w:sz=\"12\" w:space=\"0\" w:color=\"000000\"/></w:tblBorders><w:tblLayout w:type=\"fixed\"/><w:tblCellMar><w:left w:w=\"60\" w:type=\"dxa\"/><w:right w:w=\"60\" w:type=\"dxa\"/></w:tblCellMar></w:tblPr><w:tblGrid>");
        for (int v : w) b.append("<w:gridCol w:w=\"").append(v).append("\"/>");
        b.append("</w:tblGrid>");
        for (int i = 0; i < c.length; i++) {
            b.append("<w:tr><w:trPr><w:cantSplit/>").append(i == 0 ? "<w:tblHeader/>" : "").append("</w:trPr>");
            for (int j = 0; j < n; j++) b.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(w[j]).append("\" w:type=\"dxa\"/>").append(i == 0 ? "<w:tcBorders><w:bottom w:val=\"single\" w:sz=\"6\" w:space=\"0\" w:color=\"000000\"/></w:tcBorders><w:vAlign w:val=\"bottom\"/>" : "").append("</w:tcPr>")
                    .append(par("Cell", (i < c.length - 1 ? "<w:keepNext/>" : "") + (j > 0 && right(c, j) ? "<w:jc w:val=\"right\"/>" : ""), run(minus(c[i][j]), i == 0 ? "<w:b/>" : ""))).append("</w:tc>");
            b.append("</w:tr>");
        }
        return b.append("</w:tbl>").toString();
    }

    private static boolean right(String[][] c, int j) { for (int i = 1; i < c.length; i++) if (!c[i][j].isBlank() && !c[i][j].matches("[-+]?[\\d.,]+%?")) return false; return true; }

    private static int[] widths(String[][] c, int total) {
        int n = c[0].length;
        double[] g = new double[n]; double s = 0;
        for (int j = 0; j < n; j++) { for (int i = 0; i < c.length; i++) { int len = c[i][j].length(); if (i == 0) { len = 0; for (String x : c[0][j].split(" ")) len = Math.max(len, x.length() + 1); } g[j] = Math.max(g[j], Math.min(len, 48)); } g[j] += 2; s += g[j]; }
        int[] w = new int[n]; int sum = 0;
        for (int j = 0; j < n; j++) { w[j] = (int) (total * g[j] / s); sum += w[j]; }
        w[0] += total - sum;
        return w;
    }

    // ------------------------------------------------------------------ LaTeX

    private static String tex(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') { int j = i + 1; while (j < s.length() && Character.isLetter(s.charAt(j))) j++; if (GREEK.containsKey(s.substring(i + 1, j))) { b.append('$').append(s, i, j).append('$'); i = j - 1; } else b.append("\\textbackslash{}"); }
            else if ("&%$#_{}".indexOf(c) >= 0) b.append('\\').append(c);
            else if (c == '<' || c == '>') b.append('$').append(c).append('$'); else if (c == '~') b.append("\\textasciitilde{}"); else if (c == '^') b.append("\\textasciicircum{}"); else if (c == '•') b.append("\\textbullet{}"); else b.append(c);
        }
        return b.toString();
    }

    private String latex(String name) {
        StringBuilder b = new StringBuilder("% Made with NJava. Compile with pdflatex, or upload this file and its graphs to Overleaf.\n\\documentclass[12pt,a4paper]{article}\n\\usepackage[margin=2.2cm]{geometry}\n\\usepackage[utf8]{inputenc}\n\\usepackage[T1]{fontenc}\n\\usepackage{amsmath,booktabs,caption,graphicx,setspace,float}\n\\captionsetup{font=small,labelfont=bf}\n\\title{" + tex(title) + "}\n\\author{" + tex(author) + " \\\\ " + tex(place) + "}\n\\date{\\today}\n\\begin{document}\n\\maketitle\n");
        int fig = 0; boolean list = false;
        for (Part p : parts) {
            if (list && !p.kind.equals("item")) { b.append("\\end{itemize}\n"); list = false; }
            String t = tex(p.text);
            switch (p.kind) {
                case "abstract" -> b.append("\\begin{abstract}\n\\noindent ").append(t).append("\n\\end{abstract}\n");
                case "keywords" -> b.append("\\noindent\\textbf{Keywords:} ").append(t).append("\n\n");
                case "jel" -> b.append("\\noindent\\textbf{JEL codes:} ").append(t).append("\n\n\\onehalfspacing\n");
                case "h1" -> b.append("\\section{").append(t).append("}\n");
                case "h2" -> b.append("\\subsection{").append(t).append("}\n");
                case "p" -> b.append(t).append("\n\n");
                case "item" -> { if (!list) { b.append("\\begin{itemize}\n"); list = true; } b.append("\\item ").append(t).append('\n'); }
                case "eq" -> b.append("\\begin{equation}\n").append(sized(p.text).replaceAll("(?<![A-Za-z\\\\])([A-Za-z]{2,})(?![A-Za-z{])", "\\\\mathit{$1}")).append("\n\\end{equation}\n");
                case "table" -> {
                    int n = p.cells[0].length;
                    b.append("\\begin{table}[H]\n\\centering\\small\n\\caption{").append(t).append("}\n").append(n > 6 ? "\\resizebox{\\textwidth}{!}{%\n" : "").append("\\begin{tabular}{l");
                    for (int j = 1; j < n; j++) b.append(right(p.cells, j) ? 'r' : 'l');
                    b.append("}\n\\toprule\n");
                    for (int i = 0; i < p.cells.length; i++) { for (int j = 0; j < n; j++) { String c = p.cells[i][j]; String q = i == 0 && c.length() > 14 && j > 0 ? "\\shortstack[" + (right(p.cells, j) ? 'r' : 'l') + "]{" + stack(c) + "}" : c.matches("-[\\d.,]+") ? "$" + c.replace(",", "{,}") + "$" : tex(c); b.append(j > 0 ? " & " : "").append(q); } b.append(" \\\\\n").append(i == 0 ? "\\midrule\n" : ""); }
                    b.append("\\bottomrule\n\\end{tabular}").append(n > 6 ? "}" : "").append('\n');
                    if (!p.note.isEmpty()) b.append("\\par\\smallskip\\begin{minipage}{\\textwidth}\\footnotesize\\textit{Notes:} ").append(tex(p.note)).append("\\end{minipage}\n");
                    b.append("\\end{table}\n");
                }
                case "figure" -> { fig++; b.append("\\begin{figure}[H]\n\\centering\n\\includegraphics[width=\\textwidth]{").append(name).append("_figure").append(fig).append(".png}\n\\caption{").append(t).append("}\n\\end{figure}\n"); }
                default -> {}
            }
        }
        if (list) b.append("\\end{itemize}\n");
        if (!refs.isEmpty()) { b.append("\\section*{References}\n"); for (String r : refs) b.append("\\noindent\\hangindent=1cm ").append(tex(r)).append("\n\n\\smallskip\n"); }
        return b.append("\\end{document}\n").toString();
    }

    /** Brackets around fractions and sums grow with them. */
    private static String sized(String s) {
        StringBuilder b = new StringBuilder(s);
        for (int i = b.length() - 1; i >= 0; i--) if (b.charAt(i) == '(') {
            int d = 0, j = i;
            for (; j < b.length(); j++) { if (b.charAt(j) == '(') d++; else if (b.charAt(j) == ')' && --d == 0) break; }
            String in = j < b.length() ? b.substring(i, j) : "";
            if (in.contains("\\frac") || in.contains("\\sum")) { b.insert(j, "\\right"); b.insert(i, "\\left"); }
        }
        return b.toString();
    }

    private static String stack(String c) { StringBuilder b = new StringBuilder(); int len = 0; for (String w : c.split(" ")) { if (len > 0 && len + w.length() > 12) { b.append("\\\\"); len = 0; } else if (len > 0) b.append(' '); b.append(tex(w)); len += w.length() + 1; } return b.toString(); }

    @Override public String toString() { return "Paper \"" + title + "\": " + tables + " tables, " + figures + " figures"; }
}
