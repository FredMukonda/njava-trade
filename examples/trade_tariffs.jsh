// Tariffs and tariff cuts: protection, Zambia's imports, a world market and households, in NJava.
// Workbench: paste it into the console. Step 2 needs internet the first time (UNCTAD, no key).

// ===== Step 1: how much do tariffs protect? =========================================
// A shirt with a 15% tariff, made of fabric (60% of its value) with a 10% tariff.
System.out.println(String.format("Effective protection: %.1f%% at home, %.1f%% on exports", Tariffs.effectiveProtection(15, new double[]{10}, new double[]{0.6}), Tariffs.effectiveProtection(0, new double[]{10}, new double[]{0.6})));

// ===== Step 2: Zambia frees its car imports from SADC ===============================
// Imports are UNCTAD's, for 2023. The 25% tariff and the two elasticities are assumptions: put in your own.
Table cars = Trade.importsFrom("ZMB", "781", 2023, 25);
Smart s = Smart.of(cars).elasticities(-1.2, 1.5);
Smart sadc = s.cut("SADC", 0);
sadc.summary();
sadc.plot(8);
Smart all = s.cut("all", 0);
System.out.println(String.format("Net gain, million dollars: %.2f with SADC only, %.2f with free imports from all", sadc.get("welfare") / 1e6, all.get("welfare") / 1e6));

// ===== Step 3: a world market with four sellers and buyers ==========================
// Made-up numbers: trade in million dollars and tariffs in %.
String[] c = {"EU", "CHN", "TUR", "ROW"};
double[][] trade = {{0, 50, 10, 900}, {2500, 0, 60, 4200}, {1300, 5, 0, 150}, {900, 120, 40, 3000}};
double[][] tariff = {{0, 9, 12, 8}, {15, 0, 12, 8}, {0, 9, 0, 8}, {15, 9, 12, 8}};
StringColumn from = StringColumn.create("exporter");
StringColumn to = StringColumn.create("importer");
DoubleColumn v = DoubleColumn.create("trade");
DoubleColumn r = DoubleColumn.create("tariff");
for (int i = 0; i < 4; i++) {
    for (int j = 0; j < 4; j++) {
        from.append(c[i]);
        to.append(c[j]);
        v.append(trade[i][j] * 1e6);
        r.append(tariff[i][j]);
    }
}
Gsim g = Gsim.of(Table.create("socks", from, to, v, r)).elasticities(-1.25, 1.5, 5).free("EU CHN");
g.summary();
Data.show(g.trade());

// ===== Step 4: who gains at home when maize prices rise 10%? ========================
// Made-up households: poorer ones sell and buy more maize, relative to their income.
Random u = new Random(7);
int n = 1000;
double[] income = new double[n];
double[] sold = new double[n];
double[] bought = new double[n];
double[] labour = new double[n];
for (int i = 0; i < n; i++) {
    double k = u.nextGaussian();
    income[i] = 200 * Math.exp(0.7 * k);
    sold[i] = Math.max(0, 0.15 - 0.05 * k + 0.12 * u.nextGaussian());
    bought[i] = Math.max(0, 0.20 - 0.06 * k);
    labour[i] = Math.min(0.9, Math.max(0.1, 0.4 + 0.1 * k));
}
Table survey = Data.table("survey", "income", income, "sold", sold, "bought", bought, "labour", labour);
Households h = Households.of(survey, "income", null).price(10, "sold", "bought");
h.summary();
h.plot(10);
Households w = h.wage(1, "labour");                // and if wages rise 1% with it?
w.summary();
