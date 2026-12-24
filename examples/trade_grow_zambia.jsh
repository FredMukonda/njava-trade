// Will the Grow Zambia Agenda reduce poverty and inequality? A CGE model with persons behind it, in NJava.
// Workbench: paste it into the console. Needs trade 1.2.0 and the file IFPRI_SAM_ZMB_2021.csv on your computer.
// The Agenda (September 2026) sets eight production targets for 2031. It has no target for poverty, so this program works it out.

// ===== Step 1: the model of the economy =============================================
Trade.folder("Trade Economics using Njava");
String GROUPS = "other_crops=rice puls root vege toba cott frui coff ocrp; other_livestock=poul oliv; forest_fish=fore fish; food=food beve; other_manuf=text wood chem nmet mach oman; trade_transport=trad tran; services=comm fsrv real bsrv osrv; public=padm educ heal watr";
Cge zambia = Cge.nexus(Trade.find("IFPRI_SAM_ZMB_2021.csv"), GROUPS);
zambia.describe();
zambia.check();

// ===== Step 2: the targets, and how far they are above the trend ====================
// Without the Agenda, output is assumed to grow with the economy: 4.9% a year (2027 budget). Years run from the latest figure to 2031.
double TREND = 4.9;
double above(double target, double latest, double years) { return 100 * (target / (latest * Math.pow(1 + TREND / 100, years)) - 1); }
double copper = above(3.0, 0.890, 6);         // million tonnes, 2025
double power = above(10000, 4722, 5);         // MW installed, October 2026
double maize = above(10, 5.1, 5);             // million tonnes, 2026 harvest
double soya = above(3, 0.77, 6);              // million tonnes, 2025
double wheat = above(1, 0.25, 6);             // million tonnes, 2025 (sources say 0.13 to 0.25)
double sugar = above(1, 0.45, 6);             // million tonnes, 2025
double cattle = above(11, 5.4, 5);            // million animals: the herd stands for the beef target
double tourists = above(5, 2.5, 6);           // million arrivals, 2025
// The model has wider sectors than the targets. OUR ASSUMPTIONS on the share of each target in its sector:
double SOYA = 0.6;                            // soya in oil crops
double WHEAT = 0.8;                           // wheat in other cereals
double SUGAR = 0.1;                           // sugar in food processing
double VISITORS = 0.6;                        // foreign visitors in hotels and restaurants (62% in the SAM)
System.out.println(String.format("Above trend in 2031, %%: copper %.0f, power %.0f, maize %.0f, soya %.0f, wheat %.0f, sugar %.0f, cattle %.0f, tourists %.0f", copper, power, maize, soya, wheat, sugar, cattle, tourists));

// ===== Step 3: how the economy adjusts by 2031 ======================================
// Goods are easy to replace over ten years (elasticity 6, bulk farm goods 20), capital stays in its sector unless a target adds to it.
// 60% of the return on new capital in mines, power and hotels goes to its foreign owners (our assumption).
double FOREIGN = 0.6;
Cge longRun = zambia.trade("all", 6, 6).trade("maiz oils ocer catt", 20, 20).specific("fcap").balanced();
Cge mining(Cge m, double k, double foreign) { return m.target("mine=" + k * copper + " metl=" + k * copper, "fcap", foreign).target("elec=" + k * power, "fcap", foreign); }
Cge crops(Cge m, double k) { return m.target("maiz=" + k * maize + " oils=" + k * SOYA * soya + " ocer=" + k * WHEAT * wheat, "productivity", 0); }
Cge others(Cge m, double k, double foreign) { return m.target("catt=" + k * cattle, "productivity", 0).target("food=" + k * SUGAR * sugar, "fcap", 0).target("hotl=" + k * VISITORS * tourists, "fcap", foreign); }
Cge agenda(Cge m, double k, double foreign) { return others(crops(mining(m, k, foreign), k), k, foreign); }

// ===== Step 4: the scenarios ========================================================
Cge copperOnly = mining(longRun, 1, FOREIGN);
Cge cropsOnly = crops(longRun, 1);
Cge othersOnly = others(longRun, 1, FOREIGN);
Cge full = agenda(longRun, 1, FOREIGN);       // all targets reached
Cge half = agenda(longRun, 0.5, FOREIGN);     // half of the way from the trend to the targets
full.summary();
Data.show(full.targetTable());                // the capital or productivity that the targets take
full.plot();

// ===== Step 5: from households to persons: poverty and inequality ===================
// Poverty rate, poverty gap and Gini by area: Living Conditions Monitoring Survey 2022 (ZamStats). People: 60% rural.
Poverty now = Poverty.area("Rural", 59.9, 78.8, 37.5, 44.4).and("Urban", 40.1, 31.9, 10.6, 44.0);
now.summary();                                // a test: published national figures are a gap of 26.8 and a Gini of 50.7
String HOUSEHOLDS = "Rural=hhd-r1 hhd-r2 hhd-r3 hhd-r4 hhd-r5; Urban=hhd-u1 hhd-u2 hhd-u3 hhd-u4 hhd-u5";
// Growth per person: 2.46, 0.94 and 2.51% in 2023 to 2025 (World Bank), 2.1% in 2026 (ours), then the trend less 2.8% population growth
double PEOPLE = 2.8;
double perPerson = 100 * (1.0246 * 1.0094 * 1.0251 * 1.021 * Math.pow((1 + TREND / 100) / (1 + PEOPLE / 100), 5) - 1);
Poverty trend = now.grow(perPerson);          // 2031 without the Agenda
Poverty withCopper = trend.with(copperOnly, HOUSEHOLDS);
Poverty withCrops = trend.with(cropsOnly, HOUSEHOLDS);
Poverty withOthers = trend.with(othersOnly, HOUSEHOLDS);
Poverty withHalf = trend.with(half, HOUSEHOLDS);
Poverty withFull = trend.with(full, HOUSEHOLDS);
withFull.summary();
Data.show(Poverty.compare("2022", now, "2031 trend", trend, "Copper and power", withCopper, "Crops", withCrops, "Cattle, sugar, tourism", withOthers, "Half way", withHalf, "All targets", withFull));
Poverty.plot("headcount", "2022", now, "2031 trend", trend, "Half way", withHalf, "All targets", withFull);

// ===== Step 6: which growth helps the poor most? ====================================
double perPoint(Cge m, Poverty p) { return (trend.get("headcount") - p.get("headcount")) / m.get("real_gdp"); }
System.out.println(String.format("Fall of the poverty rate (points) for each 1%% of GDP: copper and power %.2f, crops %.2f, cattle, sugar and tourism %.2f", perPoint(copperOnly, withCopper), perPoint(cropsOnly, withCrops), perPoint(othersOnly, withOthers)));

// ===== Step 7: cash transfers beside the Agenda =====================================
// 2027 budget: K450 a month for 1.64 million households, about 10% of the poverty line per person and 38% of all people.
// Coverage by fifth of the population follows the pattern in the 2022 survey, scaled up to the 2027 programme. The richest fifth pays.
double[] TODAY = {53, 39, 51, 34, 13};
double[] BETTER = {100, 70, 20, 0, 0};        // the same number of people, but the poorest first
Poverty cash = withHalf.transfer(10, true, TODAY);
Poverty cashBetter = withHalf.transfer(10, true, BETTER);
Poverty cashDouble = withHalf.transfer(20, true, BETTER);
Data.show(Poverty.compare("Half way", withHalf, "plus cash 2027", cash, "same, poorest first", cashBetter, "twice the amount", cashDouble));

// ===== Step 8: how much depends on the assumptions? =================================
Cge slack = zambia.trade("all", 6, 6).trade("maiz oils ocer catt", 20, 20).specific("fcap").fixedWage("flab-n flab-p").balanced();
LinkedHashMap<String, Cge> tests = new LinkedHashMap<>();
tests.put("As above", full);
tests.put("30% of new returns go abroad", agenda(longRun, 1, 0.3));
tests.put("80% of new returns go abroad", agenda(longRun, 1, 0.8));
tests.put("Unemployed workers find jobs", agenda(slack, 1, FOREIGN));
tests.put("Trade elasticities of 8", agenda(longRun.trade("all", 8, 8), 1, FOREIGN));
tests.put("Factors hard to replace (0.5)", agenda(longRun.factors("all", 0.5), 1, FOREIGN));
tests.put("Factors easy to replace (1.2)", agenda(longRun.factors("all", 1.2), 1, FOREIGN));
tests.put("Low-skilled workers stay in their sector", agenda(longRun.specific("flab-n flab-p"), 1, FOREIGN));
String[][] sensitivity = new String[tests.size() + 2][];
sensitivity[0] = new String[]{"All targets reached", "Real GDP, %", "Poverty rate, %", "Rural poverty, %", "Gini"};
int line = 1;
for (String k : tests.keySet()) {
    Poverty p = trend.with(tests.get(k), HOUSEHOLDS);
    sensitivity[line++] = new String[]{k, String.format("%.1f", tests.get(k).get("real_gdp")), String.format("%.1f", p.get("headcount")), String.format("%.1f", p.get("headcount", "Rural")), String.format("%.1f", p.get("gini"))};
}
Poverty weak = now.grow(perPerson / 2).with(full, HOUSEHOLDS);   // only half of the growth on trend reaches households
sensitivity[line] = new String[]{"Half of trend growth reaches households", String.format("%.1f", full.get("real_gdp")), String.format("%.1f", weak.get("headcount")), String.format("%.1f", weak.get("headcount", "Rural")), String.format("%.1f", weak.get("gini"))};
for (String[] r : sensitivity) System.out.println(String.format("%-42s %12s %16s %17s %6s", r[0], r[1], r[2], r[3], r[4]));

// ===== Step 9: the answer ===========================================================
double grow = Math.pow(1 + PEOPLE / 100, 9);  // people in 2031 for each person in 2022
System.out.println(String.format("Poverty rate: %.0f%% in 2022, %.0f%% in 2031 on trend, %.0f%% half way to the targets, %.0f%% with all targets.", now.get("headcount"), trend.get("headcount"), withHalf.get("headcount"), withFull.get("headcount")));
System.out.println(String.format("Rural poverty with all targets: %.0f%%. Gini: %.1f on trend, %.1f with all targets.", withFull.get("headcount", "Rural"), trend.get("gini"), withFull.get("gini")));
System.out.println(String.format("Number of poor people in 2031 against 2022: trend %+.0f%%, half way %+.0f%%, all targets %+.0f%%.", 100 * (grow * trend.get("headcount") / now.get("headcount") - 1), 100 * (grow * withHalf.get("headcount") / now.get("headcount") - 1), 100 * (grow * withFull.get("headcount") / now.get("headcount") - 1)));
