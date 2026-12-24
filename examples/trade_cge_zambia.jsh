// An economy-wide (CGE) model of Zambia built from its social accounting matrix, in NJava.
// Workbench: paste it into the console. Needs the file IFPRI_SAM_ZMB_2021.csv on your computer (IFPRI Nexus project, free).

// ===== Step 1: the social accounting matrix and the model ===========================
Trade.folder("Trade Economics using Njava");
String sam = Trade.find("IFPRI_SAM_ZMB_2021.csv");
Cge zambia = Cge.nexus(sam, Cge.SECTORS);         // 42 activities added up into 15; Cge.nexus(sam) keeps all 42
zambia.describe();
zambia.check();                                   // does the model repeat the data?

// ===== Step 2: how the economy adjusts ==============================================
// Short run: capital stays where it is, and workers with little schooling find jobs at a fixed real wage.
// Households, government and investment share gains and losses.
Cge shortRun = zambia.
    specific("fcap").
    fixedWage("flab-n flab-p").
    balanced();
Cge longer = zambia.balanced();                   // full employment, capital moves between sectors

// ===== Step 3: metals (copper) sell for 10% more ====================================
Cge copper = shortRun.worldPrice("metals", 10);
copper.summary();
copper.activities();                              // mines make most of the metals
copper.plot("exports");

// ===== Step 4: no tariffs, with a sales tax that makes up the lost revenue ==========
Cge free = longer.tariffs(-100).replaceRevenue("sales");
free.summary();                                   // small effects: duties are only 1 to 3% of import values

// ===== Step 5: better harvests ======================================================
Cge harvest = shortRun.productivity("crops", 10);
harvest.households();                             // poor rural households gain most, in % of what they spend

// ===== Step 6: a limit on textile imports, and the tariff that does the same ========
Cge limit = shortRun.quota("textiles", 80);
limit.summary();

// ===== Step 7: how much depends on the elasticities? ================================
for (double s : new double[]{1.5, 2, 4}) {
    Cge m = shortRun.trade("all", s, s).worldPrice("metals", 10);
    System.out.println(String.format("elasticity %.1f: welfare %.2f%%, real GDP %.2f%%, exchange rate %.2f%%", s, m.get("welfare"), m.get("real_gdp"), m.get("exchange_rate")));
}

// ===== Step 8: ten years with the higher copper price ===============================
// Investment builds capital. Workers grow by 3% and productivity by 1% a year (our assumptions).
Table path = longer.specific("fcap").worldPrice("metals", 10).path("fcap", 10, 3, 1);
Data.show(path);
