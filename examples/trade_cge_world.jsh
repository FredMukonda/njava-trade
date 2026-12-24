// A world CGE model of 64 countries with Zambia, from live data, in NJava.
// Workbench: paste it into the console. Needs internet the first time (UNCTAD and World Bank, no key).

// ===== Step 1: trade, output and GDP in 2023 ========================================
String group = Trade.LARGE + " SADC KEN UGA RWA ETH GHA";
Table t = Trade.bilateral(group, 2023, 2023);
Table y = Trade.output(group, 2023, 2023);        // rough: twice the value added of farming and industry
Table own = Gravity.of(t).domestic(y, "output", "DIST").withOwnTrade().table();
Table gdp = WDI.get("all", "gdp=NY.GDP.MKTP.CD", 2023, 2023);

// ===== Step 2: the model ============================================================
// Goods are traded, everything else in GDP is the sector "other". Goods use goods and services as inputs.
WorldCge world = WorldCge.of(own, gdp).
    elasticity("goods", 5).
    valueAdded("goods", 0.5).
    inputs("goods", "goods=0.65 other=0.35").
    inputs("other", "goods=0.25 other=0.75");
world.describe();

// ===== Step 3: trade inside SADC becomes 10% cheaper ================================
WorldCge sadc = world.tradeCosts("SADC", -10);
sadc.summary();
sadc.country("ZMB");
sadc.plot("welfare", 14);

// ===== Step 4: the same with many firms and increasing returns ======================
WorldCge firms = world.increasingReturns("goods").tradeCosts("SADC", -10);
System.out.println(String.format("Zambia: %.2f%% with constant and %.2f%% with increasing returns", sadc.welfare("ZMB"), firms.welfare("ZMB")));

// ===== Step 5: Zambia puts 10% more on all imports ==================================
WorldCge tariff = world.tariffs("ZMB", "all", 10);
tariff.country("ZMB");
// Tariffs start from 0 here, because the data have no tariff column. Income can rise because buyers abroad and sellers to Zambia
// carry part of a small tariff; wages buy less, and other countries could answer in kind.
