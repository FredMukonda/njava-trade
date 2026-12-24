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
System.out.println(failed == 0 ? "All " + done + " checks passed." : failed + " of " + done + " checks FAILED.");
