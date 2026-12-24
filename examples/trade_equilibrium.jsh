// General equilibrium effects of trade policy, with the data of the UNCTAD/WTO Advanced Guide (chapter 2), in NJava.
// Workbench: paste it into the console. Needs the guide's data files on your computer (Step 1).

// ===== Step 1: data for 2006 ========================================================
Trade.folder("Trade Economics using Njava");
Table t = Trade.read("Chapter2Application2.dta");
Gravity g = Gravity.of(t).years(2006);

// ===== Step 2: how much do borders hold back trade? =================================
GravityFit m = g.ppml("ln(DIST) CNTG border", "exporter importer");
m.summary();

// ===== Step 3: a world without borders ==============================================
// Every country's output, spending and prices adjust until all markets clear. sigma is the elasticity of substitution.
TradeGE world = m.baseline().sigma(7).reference("DEU").scenario("border=0");
world.summary();
world.plot();

// ===== Step 4: what did NAFTA do? ===================================================
// Panel model: pair effects are the trade costs. The regression on distance fills in pairs that never trade.
GravityFit p = Gravity.of(t).every(4).ppml("RTA", "exporter-year importer-year pair");
p.summary();
TradeGE nafta = p.baseline(1994, "ln(DIST) CNTG LANG CLNY").reference("DEU").scenario("RTA=0 within CAN USA MEX");
nafta.summary();                                  // the world without NAFTA, so losses here are NAFTA's gains
nafta.plot("real_gdp", 10);

// ===== Step 5: the African countries in the data ====================================
TradeGE africa = m.baseline().reference("DEU").scenario("cost=-10 within ZAF TZA KEN MWI MUS NGA CMR SEN NER EGY MAR TUN");
Table r = africa.table();
Data.show(r.sortDescendingOn("real_gdp").first(12));
