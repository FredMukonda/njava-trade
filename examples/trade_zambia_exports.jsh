// What Zambia exports, and who could buy it, with live UNCTAD data, in NJava.
// Workbench: paste it into the console. Needs internet the first time (UNCTAD and World Bank, no key).

// ===== Step 1: exports by product, 20 countries and the world =======================
String who = "ZMB COD CHL PER ZAF BWA NAM ZWE MOZ MWI TZA KEN AGO NGA CHN IND CHE DEU USA AUS";
Table t = Trade.exports(who, 2010, 2023);
Exports x = Exports.of(t);

// ===== Step 2: comparative advantage ================================================
x.advantage("ZMB");
x.plot("ZMB", 8);

// ===== Step 3: how concentrated are exports? ========================================
x.concentration();

// ===== Step 4: old, new and lost products ===========================================
// Products below 100,000 dollars count as not exported.
x.growth("ZMB", 2010, 2023, 1e5);
System.out.println(String.format("Similarity of exports with DR Congo %.0f, with Chile %.0f, with Kenya %.0f (100 = the same)", x.similarity("ZMB", "COD"), x.similarity("ZMB", "CHL"), x.similarity("ZMB", "KEN")));

// ===== Step 5: do exports look like those of richer countries? ======================
Table gdp = WDI.get(who, "income=NY.GDP.PCAP.KD", 2010, 2023);
x.sophistication(gdp);

// ===== Step 6: whose imports match Zambia's exports? ================================
Table m = Trade.imports("ZMB COD ZAF BWA NAM ZWE MOZ MWI TZA KEN AGO CHN IND CHE", 2023, 2023);
Data.show(x.complementarity("ZMB", m));

// ===== Step 7: two-way trade in the same products ===================================
Table two = x.intraIndustry("ZMB", m);
Data.show(two.first(8));
System.out.println(String.format("Grubel-Lloyd index for all products: %.2f", Measures.grubelLloyd(Data.col(two, "exports"), Data.col(two, "imports"))));
