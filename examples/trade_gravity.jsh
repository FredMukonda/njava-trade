// The gravity model with the data of the UNCTAD/WTO Advanced Guide (chapter 1), in NJava.
// Workbench: paste it into the console. Needs the guide's data files on your computer (Step 1).

// ===== Step 1: read the Stata file ==================================================
// The folder is looked for in Documents. Change the name if yours is elsewhere, for example "D:/data/guide".
Trade.folder("Trade Economics using Njava");
Table t = Trade.read("Chapter1Application3.dta");
Data.show(Stata.variables(Trade.find("Chapter1Application3.dta")));

// ===== Step 2: every fourth year, 69 countries ======================================
// Gaps between years give trade time to adjust. The data include each country's trade with itself.
Gravity g = Gravity.of(t).every(4);
g.describe();
Gravity abroad = g.international();

// ===== Step 3: the traditional model, four ways =====================================
Gravity s = g.size().remoteness("DIST").international();
String basic = "ln(DIST) CNTG LANG CLNY";
GravityFit a1 = s.ols(basic + " ln(Y) ln(E)", "");
GravityFit a2 = s.ols(basic + " ln(Y) ln(E) ln(REM_EXP) ln(REM_IMP)", "");
GravityFit a3 = s.ols(basic, "exporter-year importer-year");
GravityFit a4 = s.ppml(basic, "exporter-year importer-year");
Gravity.compare(a1, a2, a3, a4);
System.out.println(a4.reset());                    // a high probability: no sign that something is missing

// ===== Step 4: what the numbers mean ================================================
System.out.println(String.format("Sharing a border goes with %.0f%% more trade.", a4.percent("CNTG").value()));
System.out.println(String.format("10%% more distance goes with %.1f%% less trade.", -100 * (Math.pow(1.1, a4.coef("ln(DIST)")) - 1)));

// ===== Step 5: do trade agreements work? ============================================
// Pair effects take out everything about two countries that does not change, so RTA is no longer a stand-in for being close.
String fx = "exporter-year importer-year";
GravityFit b1 = abroad.ppml(basic + " RTA", fx);
GravityFit b2 = g.ppml("RTA", fx + " pair");
GravityFit b3 = g.ppml("RTA RTA_LAG4 RTA_LAG8 RTA_LAG12", fx + " pair");
Gravity.compare(b1, b2, b3);
// The sum is the effect after 12 years.
System.out.println(b3.sum("RTA RTA_LAG4 RTA_LAG8 RTA_LAG12"));

// ===== Step 6: has distance lost its power? =========================================
GravityFit d = g.ppml("ln(DIST)*border@year CNTG LANG CLNY ln(DIST)*intra", fx);
d.summary();
System.out.println(d.change("ln(DIST)*border@1986", "ln(DIST)*border@2006"));
