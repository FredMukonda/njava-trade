// Zambia's trade in a gravity model of 66 countries, with live data, in NJava.
// Workbench: paste it into the console. Needs internet the first time (UNCTAD and World Bank, no key).

// ===== Step 1: trade, GDP and geography =============================================
String africa = "SADC KEN UGA RWA ETH GHA";
Table t = Trade.bilateral(Trade.LARGE + " " + africa, 2011, 2023);
Data.show(t.first(5));
Countries.pair("ZMB", "COD");

// ===== Step 2: members of the two trade agreements ==================================
// Zambia is in both free trade areas. Members that joined later or not at all are left out: check the lists for your own work.
String sadc = "ZMB ZWE ZAF BWA NAM LSO SWZ MOZ MWI TZA MUS MDG";
String comesa = "ZMB ZWE MWI KEN UGA RWA BDI MUS MDG EGY";
Gravity g = Gravity.of(t).every(4).agreement("SADC", sadc, 2008).agreement("COMESA", comesa, 2000);
g.describe();

// ===== Step 3: what drives trade? ===================================================
String terms = "ln(DIST) CNTG LANG CLNY SADC COMESA";
GravityFit m1 = g.ols("ln(GDP_EX) ln(GDP_IM) " + terms, "year");
GravityFit m2 = g.ppml(terms, "exporter-year importer-year");
Gravity.compare(m1, m2);
System.out.println(m2.percent("SADC"));
// The agreements began before these data do, so these are differences between pairs of countries, not effects over time.

// ===== Step 4: does Zambia trade more or less than its size suggests? ===============
Table f = g.years(2023).intensity().table();
Table z = f.where(f.stringColumn("exporter").isEqualTo("ZMB")).sortDescendingOn("INTENSITY");
Data.show(z.selectColumns("importer", "trade", "DIST", "INTENSITY").first(10));

// ===== Step 5: trade inside countries, for general equilibrium ======================
// Output of goods is a rough figure here: twice the value added of farming and industry.
Table y = Trade.output(Trade.LARGE + " " + africa, 2023, 2023);
Gravity h = g.years(2023).domestic(y, "output", "DIST").withOwnTrade();
GravityFit m3 = h.ppml(terms, "exporter importer intra");
m3.summary();

// ===== Step 6: what if trade inside SADC became 10% cheaper? ========================
TradeGE r = m3.baseline().sigma(7).scenario("cost=-10 within SADC");
r.summary();
r.plot("real_gdp", 12);

// ===== Step 7: trade costs that the flows themselves imply ==========================
Table c = h.tradeCosts(7);
Table zc = c.where(c.stringColumn("country").isEqualTo("ZMB").or(c.stringColumn("partner").isEqualTo("ZMB")));
Data.show(zc.sortOn("cost").first(10));            // % on top of the cost of trading at home
