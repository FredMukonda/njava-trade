// Offline tests of njava.trade. In the NJava console, from this folder: /open tests/run_tests.jsh
// Published numbers come from "A Practical Guide to Trade Policy Analysis" (UNCTAD/WTO, 2012); the rest are data made here and known theory.
int failed = 0;
int done = 0;
void check(String what, boolean ok) { done++; System.out.println((ok ? "ok      " : "FAILED  ") + what); if (!ok) failed++; }
boolean near(double a, double b, double tol) { return Math.abs(a - b) <= tol; }
String err(Runnable r) { try { r.run(); return ""; } catch (RuntimeException e) { return String.valueOf(e.getMessage()); } }

// ----- formulas against the worked examples of the Practical Guide
check("table 2.1: simple and weighted tariff", near(Tariffs.average(50, 40, 5), 31.7, 0.05) && near(Tariffs.weighted(new double[]{50, 40, 5}, new double[]{607, 670, 10}), 44.46, 0.02));
check("table 2.3: effective protection", near(Tariffs.effectiveProtection(15, new double[]{10}, new double[]{.6}), 22.5, 1e-9) && near(Tariffs.effectiveProtection(5, new double[]{10}, new double[]{.6}), -2.5, 1e-9) && near(Tariffs.effectiveProtection(0, new double[]{10}, new double[]{.6}), -15, 1e-9));
check("table 1.3: complementarity", near(Measures.complementarity(new double[]{0, 0, 23}, new double[]{93, 0, 0}), 0, 1e-9) && near(Measures.complementarity(new double[]{108, 0, 35}, new double[]{55, 0, 221}), 44.4, 0.05) && near(Measures.complementarity(new double[]{55, 0, 108}, new double[]{55, 0, 108}), 100, 1e-9));
check("table 1.5: Grubel-Lloyd", near(Measures.grubelLloyd(1000, 600), 0.75, 1e-9) && near(Measures.grubelLloyd(new double[]{0, 1000}, new double[]{600, 0}), 0, 1e-9));
check("table 1.4: real exchange rate", near(Measures.realExchangeRate(3.97, 111, 102), 3.64, 0.01));
check("concentration: limits", near(Measures.herfindahlNormalised(1, 1, 1, 1), 0, 1e-12) && near(Measures.herfindahlNormalised(5, 0, 0, 0), 1, 1e-12) && near(Measures.theil(5, 0, 0, 0), Math.log(4), 1e-12));

// ----- Stata files
Table o = Stata.read("tests/data/old.dta");
Table u = Stata.read("tests/data/new.dta");
check("Stata: old and new formats, missing values, dates", o.rowCount() == 3 && u.rowCount() == 3 && o.doubleColumn("x").isMissing(1) && u.doubleColumn("x").get(2) == -2.25 && u.dateColumn("d").get(0).toString().equals("2020-01-31"));
check("Stata: accents and long text", u.stringColumn("iso").get(2).equals("C\u00f4te") && u.stringColumn("notes").get(0).length() == 300);
check("Stata: missing file explained", err(() -> Stata.read("nothing.dta")).contains("no file"));

// ----- countries
check("distance, borders, language, colonial tie", near(Countries.distance("ZMB", "KEN"), 1828, 5) && Countries.border("ZMB", "COD") && !Countries.border("ZMB", "KEN") && Countries.language("ZMB", "KEN") && Countries.colony("GBR", "ZMB"));
check("groups", Countries.members("SACU").equals("BWA SWZ LSO NAM ZAF") && Countries.members("neighbours of ZMB").contains("ZWE"));

// ----- gravity: 12 countries, 3 years, trade made from a known model
String[] iso = "ZMB ZWE ZAF TZA KEN COD MWI CHN CHE IND USA DEU".split(" ");
StringColumn ex = StringColumn.create("exporter");
StringColumn im = StringColumn.create("importer");
IntColumn yr = IntColumn.create("year");
DoubleColumn tr = DoubleColumn.create("trade");
for (int y = 2000; y < 2003; y++) for (int i = 0; i < 12; i++) for (int j = 0; j < 12; j++) {
    double b = i == j ? 0 : -2;
    double fta = i != j && i < 5 && j < 5 && y > 2000 ? 0.5 : 0;
    ex.append(iso[i]); im.append(iso[j]); yr.append(y);
    tr.append(Math.exp(12 + 0.1 * i * (y - 1999) + 0.2 * ((i * 7) % 5) + 0.15 * j - 0.9 * Math.log(Countries.distance(iso[i], iso[j])) + b + fta));
}
Gravity g = Gravity.of(Table.create("made", ex, im, yr, tr)).geography().agreement("FTA", "ZMB ZWE ZAF TZA KEN", 2001);
GravityFit m = g.ppml("ln(DIST) border FTA", "exporter-year importer-year");
check("PPML recovers the model behind the data", near(m.coef("ln(DIST)"), -0.9, 1e-6) && near(m.coef("border"), -2, 1e-6) && near(m.coef("FTA"), 0.5, 1e-6));
GravityFit p = g.ppml("FTA", "exporter-year importer-year pair");
check("so does the panel model with pair effects", near(p.coef("FTA"), 0.5, 1e-6));
GravityFit ls = g.international().ols("ln(DIST) FTA", "exporter-year importer-year");
check("and least squares in logs", near(ls.coef("ln(DIST)"), -0.9, 1e-6) && near(ls.percent("FTA").value(), 100 * (Math.exp(0.5) - 1), 1e-3));
check("wrong names explained", err(() -> g.ppml("ln(DISTANCE)", "exporter importer")).contains("DISTANCE"));

// ----- general equilibrium against theory
GravityFit f = g.years(2002).ppml("ln(DIST) border FTA", "exporter importer");
TradeGE same = f.baseline().scenario("FTA=1 within ZMB ZWE ZAF TZA KEN");
check("no change, no effects", Arrays.stream(Data.col(same.table(), "real_gdp")).allMatch(v -> Math.abs(v) < 1e-6));
TradeGE none = f.baseline().sigma(6).scenario("FTA=0");
TradeGE again = f.baseline().sigma(6).reference("ZMB").scenario("FTA=0");
check("real GDP does not depend on the reference country", IntStream.range(0, 12).allMatch(i -> near(Data.col(none.table(), "real_gdp")[i], Data.col(again.table(), "real_gdp")[i], 1e-6)));
// Arkolakis, Costinot and Rodriguez-Clare: welfare = (change in the share spent at home)^(1/(1 - sigma))
Table fl = none.flows();
double[] sum0 = new double[12];
double[] sum1 = new double[12];
double[] own0 = new double[12];
double[] own1 = new double[12];
List<String> cs = none.table().stringColumn("country").asList();
String c0 = fl.columnNames().get(2);
String c1 = fl.columnNames().get(3);
for (int i = 0; i < fl.rowCount(); i++) {
    int j = cs.indexOf(fl.stringColumn(1).get(i));
    double a = Data.col(fl, c0)[i];
    double b = Data.col(fl, c1)[i];
    sum0[j] += a;
    sum1[j] += b;
    if (fl.stringColumn(0).get(i).equals(fl.stringColumn(1).get(i))) { own0[j] = a; own1[j] = b; }
}
check("real GDP equals the formula of Arkolakis, Costinot and Rodriguez-Clare", IntStream.range(0, 12).allMatch(j -> near(Data.col(none.table(), "real_gdp")[j], 100 * (Math.pow(own1[j] / sum1[j] / (own0[j] / sum0[j]), 1.0 / (1 - 6)) - 1), 1e-5)));
check("a trade cost change of the size of the agreement does the same", near(Data.col(f.baseline().sigma(6).scenario("cost=" + 100 * (Math.exp(0.5 / 5) - 1) + " within ZMB ZWE ZAF TZA KEN").table(), "real_gdp")[0], Data.col(none.table(), "real_gdp")[0], 1e-6));
check("trade costs from the flows", near(Gravity.tradeCost(10, 10, 100, 100, 6), 100 * (Math.pow(100, 0.1) - 1), 1e-9));

// ----- exports
Table xs = Table.create("x", StringColumn.create("country", "A", "A", "A", "B", "B", "A", "A", "B", "B"), StringColumn.create("product", "cu", "tea", "fish", "cu", "tea", "cu", "tea", "cu", "tea"), IntColumn.create("year", 2001, 2001, 2001, 2001, 2001, 2000, 2000, 2000, 2000), DoubleColumn.create("value", 80, 10, 10, 20, 80, 50, 25, 10, 90));
Exports e = Exports.of(xs);
check("RCA by hand", near(Data.col(e.rca("A"), "rca")[0], 2, 1e-9) && near(Data.col(e.rca("B").where(e.rca("B").stringColumn("product").isEqualTo("tea")), "rca")[0], 0.8 / 0.45, 1e-9));
Exports.Growth gr = e.growth("A", 2000, 2001);
check("growth splits into old, new and lost products", near(gr.change(), 25, 1e-9) && near(gr.old(), 15, 1e-9) && near(gr.fresh(), 10, 1e-9) && gr.lost() == 0 && gr.gained().equals(List.of("fish")));
check("margins multiply to the world share", near(Data.col(e.margins(), "extensive")[1] * Data.col(e.margins(), "intensive")[1] / 100, Data.col(e.margins(), "world_share")[1], 1e-9));
check("similarity", near(e.similarity("A", "B"), 30, 1e-9));

// ----- tariffs and simulations
Table ts = Table.create("t", StringColumn.create("group", "a", "a", "b"), DoubleColumn.create("tariff", 0, 10, 50), DoubleColumn.create("imports", 100, 50, 10), DoubleColumn.create("bound", 20, 20, 60));
check("profile and Swiss formula", near(Tariffs.of(ts).get("water"), 40.0 / 3, 1e-9) && near(Tariffs.of(ts).get("duty_free"), 100.0 / 3, 1e-9) && near(Tariffs.of(ts).swiss(20).get("maximum"), 15, 1e-9));
Table one = Table.create("s", StringColumn.create("partner", "X", "Y"), DoubleColumn.create("imports", 60, 40), DoubleColumn.create("tariff", 25, 25));
Smart sm = Smart.of(one).elasticities(-2, 1.5).cut("X", 0);
check("SMART: creation and diversion by the published formulas", near(sm.get("creation"), 60 * 2 * 0.2, 1e-9) && near(sm.get("diversion"), 60.0 * 40 / 100 * 1.5 * 0.2, 1e-9));
check("SMART: equal cuts divert nothing, large ones no more than there is", near(Smart.of(one).cut("all", 0).get("diversion"), 0, 1e-9) && near(Smart.of(one).elasticities(1, 99).cut("X", 0).get("diversion"), 40, 1e-9));
check("SMART: buyers' gain and duties add up to the net gain", near(sm.get("consumers") + sm.get("new_duties") - sm.get("duties"), sm.get("welfare"), 1e-9));
Table w = Table.create("w", StringColumn.create("exporter", "A", "A", "B", "B", "C", "C"), StringColumn.create("importer", "B", "C", "A", "C", "A", "B"), DoubleColumn.create("trade", 10, 20, 30, 5, 8, 12), DoubleColumn.create("tariff", 10, 5, 20, 5, 20, 10));
Gsim gs = Gsim.of(w).free("A B");
double vol = 0;
double val = 0;
for (int i = 0; i < 6; i++) if (gs.trade().stringColumn("exporter").get(i).equals("B")) { vol += Data.col(gs.trade(), "volume")[i] * Data.col(gs.trade(), "trade")[i]; val += Data.col(gs.trade(), "trade")[i]; }
check("GSIM: every exporter's market clears", near(vol / val, gs.get("B", "exports"), 1e-9));
check("GSIM: elastic supply holds world prices", near(Gsim.of(w).elasticities(-1.25, 1e8, 5).free("A B").get("B", "price"), 0, 1e-5));
Households h = Households.of(Table.create("h", DoubleColumn.create("income", 1, 2), DoubleColumn.create("sold", 0.3, 0), DoubleColumn.create("bought", 0.1, 0.2), DoubleColumn.create("labour", 0, 0.5)), "income", null).price(10, "sold", "bought").wage(2, "labour");
check("households: first-order effects", near(h.effect()[0], 2, 1e-9) && near(h.effect()[1], -1, 1e-9));
// ----- economy-wide models
String[] acc = {"farm", "city", "work", "cap", "rural", "urban", "gov", "tar", "sales", "s-i", "row"};
double[][] raw = {
    {10, 30, 0, 0, 25, 40, 2, 0, 0, 5, 30}, {20, 60, 0, 0, 20, 90, 40, 0, 0, 60, 40}, {40, 90, 0, 0, 0, 0, 0, 0, 0, 0, 0}, {30, 80, 0, 0, 0, 0, 0, 0, 0, 0, 2},
    {0, 0, 45, 15, 0, 0, 4, 0, 0, 0, 1}, {0, 0, 85, 80, 0, 0, 6, 0, 0, 0, 3}, {0, 0, 0, 5, 3, 20, 0, 12, 20, 0, 6}, {3, 9, 0, 0, 0, 0, 0, 0, 0, 0, 0},
    {5, 15, 0, 0, 0, 0, 0, 0, 0, 0, 0}, {0, 0, 0, 0, 12, 30, 10, 0, 0, 0, 20}, {15, 75, 0, 10, 0, 2, 2, 0, 0, 0, 0}};
Table rough = Table.create("sam", StringColumn.create("account", acc));
for (int j = 0; j < 11; j++) { int jj = j; rough.addColumns(DoubleColumn.create(acc[j], IntStream.range(0, 11).mapToDouble(i -> raw[i][jj]).toArray())); }
Table sm2 = Cge.balance(rough);
double gapSam = 0;
for (int i = 0; i < 11; i++) { double r = 0; for (int j = 0; j < 11; j++) r += Data.col(sm2, acc[j])[i]; gapSam = Math.max(gapSam, Math.abs(r - Arrays.stream(Data.col(sm2, acc[i])).sum())); }
check("SAM: receipts equal payments after balancing", gapSam < 1e-8);
Cge cg = Cge.of(sm2, "sectors=farm city; factors=work cap; households=rural urban");
check("CGE repeats its SAM and has no money illusion", cg.check() && cg.specific("cap").fixedWage("work").balanced().check() && cg.longRun("cap").replaceRevenue("income").check());
check("CGE: saving equals investment after a shock, though it is not imposed", near(cg.tariffs(-100).worldPrice("farm", 10).get("walras"), 0, 1e-9));
check("CGE: nothing changes without a shock", near(cg.tariffs(0).get("welfare"), 0, 1e-9) && near(cg.quota("city", 100).get("welfare"), 0, 1e-9));
Cge lim = cg.quota("city", 80);
double same = Data.col(lim.sectorTable(), "tariff")[1];
check("CGE: a quota does the same as its tariff", near(cg.tariff("city", same).get("welfare"), lim.get("welfare"), 1e-7));
raw[8][0] = 0;
raw[8][1] = 0;
raw[6][8] = 0;
raw[7][0] = 0;
raw[7][1] = 0;
raw[6][7] = 0;                                    // no taxes on goods
raw[10][3] = 0;
raw[10][5] = 0;                                   // and no incomes that leave the country
Table rough2 = Table.create("sam", StringColumn.create("account", acc));
for (int j = 0; j < 11; j++) { int jj = j; rough2.addColumns(DoubleColumn.create(acc[j], IntStream.range(0, 11).mapToDouble(i -> raw[i][jj]).toArray())); }
Cge clean = Cge.of(Cge.balance(rough2), "sectors=farm city; factors=work cap; households=rural urban");
check("CGE: a small tariff in an undistorted small economy costs about nothing, a large one much more", Math.abs(clean.tariff("city", 1).get("welfare") - clean.get("welfare")) < 0.002 * Math.abs(clean.tariff("city", 50).get("welfare") - clean.get("welfare")));
check("CGE: the dollar value of a gift from abroad reaches the households", near(clean.foreignSaving(1).get("welfare_value") - clean.get("welfare_value"), 1, 0.1));
check("CGE: a fixed real wage raises the effect of better export prices", cg.fixedWage("work").exportPrice("farm", 10).get("real_gdp") > cg.exportPrice("farm", 10).get("real_gdp"));
Table yr = cg.tariffs(-100).path("cap", 3, 2, 1);
check("CGE year by year: 4 rows, and the first is the static model", yr.rowCount() == 4 && near(Data.col(yr, "welfare_change")[0], cg.balanced().tariffs(-100).get("welfare"), 1e-6));
Table wt = Table.create("w", StringColumn.create("exporter", "A", "A", "A", "B", "B", "B", "C", "C", "C"), StringColumn.create("importer", "A", "B", "C", "A", "B", "C", "A", "B", "C"), DoubleColumn.create("trade", 100, 20, 10, 20, 200, 25, 10, 25, 150));
WorldCge w1 = WorldCge.of(wt).elasticity("all", 5).valueAdded("all", 0.6);
double[] rw = Data.col(w1.tradeCosts("A B C", 900000).table(), "real_wage");
double ownA = 100.0 / 130;
check("world CGE: the loss from ending trade is the formula with inputs", near(rw[0], 100 * (Math.pow(ownA, 1 / (5 * 0.6)) - 1), 1e-3));
check("world CGE: with increasing returns the loss is larger, by the published formula", near(Data.col(w1.increasingReturns("all").tradeCosts("A B C", 900000).table(), "real_wage")[0], 100 * (Math.pow(ownA, 1 / (5 * 0.6 - 0.4)) - 1), 1e-3));
check("world CGE: without inputs both kinds of competition agree", near(w1.valueAdded("all", 1).tradeCosts("A B", -10).welfare("A"), w1.valueAdded("all", 1).increasingReturns("all").tradeCosts("A B", -10).welfare("A"), 1e-7));
check("world CGE: a free trade area helps its members and not the third", w1.tradeCosts("A B", -10).welfare("A") > 0 && w1.tradeCosts("A B", -10).welfare("C") < 0);
// ----- output targets, poverty and the paper
Cge aim = cg.specific("cap").balanced().target("farm=20", "productivity", 0);
check("CGE: a target is reached, and the shock it finds gives the same economy", near(Data.col(aim.activityTable(), "output")[0], 20, 1e-7) && near(cg.specific("cap").balanced().productivity("farm", Data.col(aim.targetTable(), "needed")[0]).get("welfare"), aim.get("welfare"), 1e-7));
Cge dug = cg.specific("cap").balanced().target("city=20", "cap", 0.5);
check("CGE: capital from abroad reaches the target, sends profits out and balances", near(Data.col(dug.activityTable(), "output")[1], 20, 1e-7) && dug.get("profits_abroad") > 0 && near(dug.get("walras"), 0, 1e-9) && dug.get("welfare") < cg.specific("cap").balanced().target("city=20", "cap", 0).get("welfare"));
check("CGE: a target by free capital is refused with a reason", err(() -> cg.target("city=20", "cap", 0)).contains("specific"));
double[] fgt = Poverty.measures(new double[]{1, 3, 6, 10}, null, 4);
check("poverty: rate, gap, severity and Gini by hand", near(fgt[0], 50, 1e-9) && near(fgt[1], 25, 1e-9) && near(fgt[2], 100 * (0.5625 + 0.0625) / 4, 1e-9) && near(fgt[3], 37.5, 1e-9));
Poverty zm = Poverty.area("Rural", 59.9, 78.8, 37.5, 44.4).and("Urban", 40.1, 31.9, 10.6, 44);
check("poverty: published figures repeated, national ones close", near(zm.get("headcount", "Rural"), 78.8, 0.02) && near(zm.get("gap", "Urban"), 10.6, 0.001) && near(zm.get("gini", "Rural"), 44.4, 0.001) && near(zm.get("headcount"), 60, 0.1) && near(zm.get("gap"), 26.8, 0.3) && near(zm.get("gini"), 50.7, 2));
check("poverty: growth for all leaves the Gini alone", near(zm.grow(20).get("gini"), zm.get("gini"), 1e-9) && zm.grow(20).get("headcount") < zm.get("headcount"));
Poverty give = zm.transfer(10, true, 100, 50, 0, 0, 0);
check("poverty: a transfer paid by the richest keeps the mean", near(give.get("mean"), zm.get("mean"), 1e-9) && give.get("gini") < zm.get("gini") && near(zm.transfer(10, false, 50).get("mean"), zm.get("mean") + 5, 1e-9));
Poverty few = Poverty.of(Table.create("p", DoubleColumn.create("c", 1, 3, 6, 10), StringColumn.create("place", "R", "R", "U", "U")), "c", 4, null, "place");
double[] evs = Data.col(aim.householdTable(), "welfare_pct");
check("poverty: the model's effects reach the persons", near(few.with(aim, "R=rural; U=urban").get("mean"), 100 * (4 * (1 + evs[0] / 100) + 16 * (1 + evs[1] / 100)) / 16, 1e-9));
check("poverty: impossible figures are refused", err(() -> Poverty.area("X", 1, 50, 49.9, 10)).contains("No distribution") && err(() -> few.with(aim, "R=rural")).contains("U"));
CgePaper pp = new CgePaper("A < B & 5%", "Me", "Here");
pp.summary("Short.", "a, b", "C68");
pp.heading("Method");
pp.model(cg);
pp.equation("P_{\\alpha} = \\frac{1}{N} \\sum_{i} (\\frac{z-y_{i}}{z})^{\\alpha}");
pp.results("One", aim, "Two", dug);
pp.poverty("Now", zm, "Then", zm.grow(10));
String to = java.nio.file.Files.createTempDirectory("paper").toString();
pp.save(to + "/p");
pp.save(to + "/p");
java.util.zip.ZipFile zf = new java.util.zip.ZipFile(to + "/p.docx");
org.w3c.dom.Document dx = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(zf.getInputStream(zf.getEntry("word/document.xml")));
check("paper: well-formed Word file with tables, figures and equations, and nothing is overwritten", dx.getElementsByTagName("w:tbl").getLength() == 6 && dx.getElementsByTagName("a:blip").getLength() == 2 && dx.getElementsByTagName("m:oMath").getLength() == 11 && new java.io.File(to + "/p_2.docx").exists());
check("paper: LaTeX escapes signs", java.nio.file.Files.readString(java.nio.file.Path.of(to, "p.tex")).contains("A $<$ B \\& 5\\%"));
check("paper: unknown signs in equations are explained", err(() -> { CgePaper b = new CgePaper("t", "a", "b"); b.equation("\\foo x"); b.save(to + "/q"); }).contains("does not know"));

System.out.println(failed == 0 ? "All " + done + " checks passed." : failed + " of " + done + " checks FAILED.");
