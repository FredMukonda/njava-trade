// Writes the Grow Zambia results into a research paper: Word (.docx) and LaTeX (.tex), with tables, figures and equations, in NJava.
// Workbench: first run example trade_grow_zambia, then paste this into the same console. Every number comes from those results.
// Change the wording to your own. After new assumptions, check that the sentences still fit the numbers.

// ===== Step 1: title page and abstract ==============================================
String AUTHOR = "My name";
String PLACE = "My university, my e-mail";
String FILE = "output/grow_zambia/paper";
String n(double v) { return String.format("%.1f", v); }
double hc(Poverty p) { return p.get("headcount"); }
CgePaper paper = new CgePaper("Will the Grow Zambia Agenda reduce poverty and inequality? Evidence from a CGE model with microsimulation", AUTHOR, PLACE);
paper.summary("The Grow Zambia Agenda sets eight production targets for 2031, among them three million tonnes of copper, but no target for poverty. " +
    "This paper asks what the targets would mean for poverty and inequality. A computable general equilibrium model built from Zambia's 2021 social accounting matrix is linked to a simulated population that matches the poverty rate, poverty gap and inequality of the 2022 household survey. " +
    "Without the Agenda, the poverty rate falls from " + n(hc(now)) + "% in 2022 to " + n(hc(trend)) + "% in 2031. It falls to " + n(hc(withHalf)) + "% if the country gets half way to the targets and to " + n(hc(withFull)) + "% if it reaches all of them. " +
    "Inequality hardly changes: the Gini coefficient is " + n(trend.get("gini")) + " without the Agenda and " + n(withFull.get("gini")) + " with it. Copper and power bring most of the growth, but growth in crops cuts poverty more for each percent of GDP. " +
    "The targets alone leave more than half of the rural population in poverty, and larger, better targeted cash transfers would reach the poorest sooner.",
    "Grow Zambia Agenda, poverty, inequality, computable general equilibrium, microsimulation, copper", "C68, D31, I32, O13, O55");

// ===== Step 2: introduction and literature ==========================================
paper.heading("Introduction");
paper.text("Six in ten Zambians lived below the national poverty line in 2022, and almost eight in ten in rural areas (Zambia Statistics Agency, 2023). The poverty rate had risen from 54.4% in 2015. In September 2026 the government announced the Grow Zambia Agenda, which aims to more than double the size of the economy since 2021 through eight production targets for 2031 (Republic of Zambia, 2026a).");
paper.text("The Agenda has no numerical target for poverty or inequality. Growth that rests on mining may do little for the poor: mines employ few people, and much of their profit goes to investors abroad. Mining can still raise wages, public revenue and demand in the rest of the economy. Which of these effects is stronger cannot be read from the targets, because it depends on how all markets adjust together.");
paper.text("This paper answers three questions. By how much would poverty fall if the targets were reached, fully or half way? Would inequality fall? Which targets help the poor most? The contribution is to translate the Agenda into poverty and inequality with a transparent model whose data and code are open.");
paper.heading("Related literature");
paper.text("Lofgren, Thurlow and Robinson (2004) use a dynamic CGE model of Zambia and find that halving poverty would have taken growth of more than ten percent a year, that faster growth in agriculture could reduce poverty substantially, and that a bias from the dominant copper sector held agriculture back. Dorosh and Thurlow (2018) compare how strongly poverty responds to growth in different sectors of five African countries. It responds more to agriculture than to the rest of the economy as a whole, but trade, transport and agro-processing often come close. The approach here follows this tradition: a CGE model gives the change of each household group, and a microsimulation turns it into poverty.");

// ===== Step 3: the targets as scenarios =============================================
paper.heading("The Agenda and the scenarios");
paper.text("Table " + paper.nextTable() + " lists the targets and the latest figures. Output would also grow without the Agenda. The trend is growth of " + n(TREND) + "% a year, the growth projected in the 2027 budget (Republic of Zambia, 2026b), and the last column shows how far each target lies above it in 2031. Reviews of the Agenda judge several targets, among them copper, soya beans and wheat, as unlikely to be met by 2031 (Zambian Economist, 2026).");
String[][] targets = {
    {"Target for 2031", "Goal", "Latest", "Above trend, %"},
    {"Copper, million tonnes", "3.0", "0.89", n(copper)},
    {"Electricity capacity, MW", "10,000", "4,722", n(power)},
    {"Maize, million tonnes", "10.0", "5.1", n(maize)},
    {"Soya beans, million tonnes", "3.0", "0.77", n(soya)},
    {"Wheat, million tonnes", "1.0", "0.25", n(wheat)},
    {"Sugar, million tonnes", "1.0", "0.45", n(sugar)},
    {"Cattle, million animals", "11.0", "5.4", n(cattle)},
    {"Tourist arrivals, millions", "5.0", "2.5", n(tourists)}};
paper.table("The targets of the Grow Zambia Agenda", targets, "Goals: Republic of Zambia (2026a). Latest figures refer to 2025 or 2026 and come from the same address and from Zambian Economist (2026). Cattle: the goal is a herd that more than doubles to 11 million, which stands in for the target of US$1 billion of beef exports.");
paper.text("Five scenarios are compared with the trend: copper and power together, because the mines need the power; crops; cattle, sugar and tourism; all targets; and all targets half way, which moves each sector half of the distance between the trend and its target. New capital brings the output of mines, metals, power, food processing and hotels to the target, and higher productivity that of crops and cattle. " +
    Math.round(100 * FOREIGN) + "% of the return on the new capital in mines, power and hotels goes to its foreign owners. The sectors of the model are wider than the targets. Soya beans are taken as " + Math.round(100 * SOYA) + "% of oil crops, wheat as " + Math.round(100 * WHEAT) + "% of other cereals, sugar as " + Math.round(100 * SUGAR) + "% of food processing and foreign visitors as " + Math.round(100 * VISITORS) + "% of hotels and restaurants. These shares are assumptions.");

// ===== Step 4: data and model: written by the package ===============================
paper.names("maiz=Maize; other_crops=Other crops; ocer=Other cereals; oils=Oil crops; sugr=Sugar cane; catt=Cattle; other_livestock=Other livestock; forest_fish=Forestry and fishing; mine=Mining; food=Food and beverages; other_manuf=Other manufacturing; metl=Metals; elec=Electricity; public=Public services and water; cons=Construction; trade_transport=Trade and transport; hotl=Hotels and restaurants; services=Other services");
paper.names("flab-n=Labour, 0-6 years of school; flab-p=Labour, 7-11 years; flab-s=Labour, 12 years or more; flnd=Land; fcap=Capital");
paper.names("hhd-r1=Rural, poorest fifth; hhd-r2=Rural, 2nd; hhd-r3=Rural, 3rd; hhd-r4=Rural, 4th; hhd-r5=Rural, richest; hhd-u1=Urban, poorest fifth; hhd-u2=Urban, 2nd; hhd-u3=Urban, 3rd; hhd-u4=Urban, 4th; hhd-u5=Urban, richest");
paper.heading("Data");
paper.text("The model uses the 2021 social accounting matrix of Zambia (International Food Policy Research Institute, 2022). It has ten household groups: rural and urban households in five groups by consumption per person.");
paper.data(zambia);
paper.text("Poverty and inequality come from the 2022 Living Conditions Monitoring Survey (Zambia Statistics Agency, 2023). A Singh-Maddala distribution (Singh and Maddala, 1976) is fitted to each area so that it has exactly the published poverty rate, poverty gap and Gini coefficient. National figures were not used and serve as a test: the simulated population has a poverty gap of " + n(now.get("gap")) + "% and a Gini of " + n(now.get("gini")) + ", against published values of 26.8% and 50.7.");
paper.heading("Method");
paper.model(longRun);
paper.subheading("From households to poverty");
paper.text("Each simulated person i belongs to a household group h. The living standard y grows on trend by g and then changes with the welfare effect of the scenario for the group, in percent of its consumption C:");
paper.equation("y^{1}_{i} = y^{0}_{i} (1+g) (1 + \\frac{EV_{h}}{C_{h}})");
paper.text("The trend is growth of " + n(perPerson) + "% per person from 2022 to 2031. Poverty is measured with the indices of Foster, Greer and Thorbecke (1984), where z is the poverty line, N the population, and \\alpha is 0 for the poverty rate, 1 for the gap and 2 for the severity:");
paper.equation("P_{\\alpha} = \\frac{1}{N} \\sum_{i: y_{i} < z} (\\frac{z-y_{i}}{z})^{\\alpha}");

// ===== Step 5: results: tables and figures straight from the scenarios ==============
paper.heading("Results");
paper.subheading("The economy and households");
paper.results("Copper and power", copperOnly, "Crops", cropsOnly, "Cattle, sugar, tourism", othersOnly, "Half way", half, "All targets", full);
paper.text("With all targets, GDP is " + n(full.get("real_gdp")) + "% above the trend, and household welfare " + n(full.get("welfare")) + "% of consumption. Copper and power alone account for " + n(copperOnly.get("real_gdp")) + "%. The copper boom makes the currency appreciate by " + n(-full.get("exchange_rate")) + "% in real terms, which hurts other exports: this is Dutch disease. Added profits worth " + n(full.get("profits_abroad")) + "% of GDP leave the country.");
paper.text("Wages rise with the demand for workers. The poorest households live mainly from work, so they gain about as much in percent as others. The return to land falls, because the strong currency makes farm exports less profitable. The crop targets on their own would raise it: the copper boom works against farmers.");
paper.subheading("Poverty and inequality");
paper.poverty("2022", now, "2031 trend", trend, "Copper and power", withCopper, "Crops", withCrops, "Cattle, sugar, tourism", withOthers, "Half way", withHalf, "All targets", withFull);
paper.text("On trend, the poverty rate falls to " + n(hc(trend)) + "% in 2031, but the number of poor people grows with the population. Half way to the targets it is " + n(hc(withHalf)) + "%, and with all targets " + n(hc(withFull)) + "%. Rural poverty is still " + n(withFull.get("headcount", "Rural")) + "% then, against " + n(withFull.get("headcount", "Urban")) + "% in towns. The Gini coefficient falls by only " + n(trend.get("gini") - withFull.get("gini")) + " points.");
paper.text("For each percent of GDP, crops reduce the poverty rate by " + String.format("%.2f", perPoint(cropsOnly, withCrops)) + " points and copper and power by " + String.format("%.2f", perPoint(copperOnly, withCopper)) + " points. Crops are a small part of the economy, however, so the targets for crops alone lower poverty by only " + n(hc(trend) - hc(withCrops)) + " points.");
paper.subheading("Cash transfers");
paper.text("The 2027 budget pays K450 a month to 1.64 million households, about 10% of the poverty line per person. In the 2022 survey, households in the middle fifth by income received transfers almost as often as those in the poorest fifth. Table " + paper.nextTable() + " adds the programme to the scenario half way to the targets, paid for by the richest fifth. The poorest-first variants reach the same number of people.");
paper.table("Cash transfers beside the Agenda (%)", Poverty.compare("Half way", withHalf, "plus the 2027 programme", cash, "Poorest first", cashBetter, "Poorest first, twice the amount", cashDouble), 1, "The survey of 2022 already contains the smaller transfers of that year, so the effect of the programme is somewhat overstated.");
paper.text("Reaching the poorest first cuts the poverty gap to " + n(cashBetter.get("gap")) + "%, against " + n(cash.get("gap")) + "% with today's coverage. The poverty rate falls less, because the poorest move closer to the line without crossing it. Twice the amount brings the poverty rate to " + n(hc(cashDouble)) + "% and the Gini to " + n(cashDouble.get("gini")) + ": more equality than any production target brings.");
paper.subheading("Sensitivity");
paper.text("Table " + paper.nextTable() + " changes the main assumptions one at a time.");
paper.table("Results with all targets under other assumptions", sensitivity, "GDP is the change against the trend. The poverty rate and the Gini refer to 2031.");
paper.text("Poverty is below the trend in all cases. It depends most on whether growth reaches households, on how much profit stays in the country and on how easily workers and capital replace each other. The trade elasticities matter little.");

// ===== Step 6: discussion, conclusion and references ================================
paper.heading("Discussion");
paper.text("The results are an upper bound for the targets they assume. Three limitations deserve attention.");
paper.item("Nobody at home pays for the new capital or for the better harvests. The model says what the targets would do, not whether they can be reached or what they cost.");
paper.item("The structure of the economy and the pattern of household income are those of 2021. Workers of one skill level earn one wage and can change sector, so the gains of rural workers from copper may be overstated. Agriculture is only 3% of GDP in the data, so the gains of farmers may be understated.");
paper.item("The elasticities, the share of profits that goes abroad and the share of each target in its sector are assumptions. Growth on trend is assumed to reach all households alike, although poverty rose between 2015 and 2022 while the economy grew.");
paper.heading("Conclusion");
paper.text("The Grow Zambia Agenda can reduce poverty if its targets are reached, but it is not a policy against inequality, and it leaves rural poverty high. Three recommendations follow. The government should add targets for poverty and rural incomes to the eight production targets. It should give crops, which reduce poverty most for each percent of growth, a priority beyond their share of GDP. And it should use mining revenue to raise cash transfers and to reach the poorest households first.");
paper.text("Further research could use the persons of the household survey instead of a fitted distribution, follow the economy year by year, and compare the costs of the targets with those of transfers.");
paper.reference("Dorosh, P. and Thurlow, J. (2018). Beyond agriculture versus non-agriculture: Decomposing sectoral growth-poverty linkages in five African countries. World Development, 109, 440-451.");
paper.reference("Foster, J., Greer, J. and Thorbecke, E. (1984). A class of decomposable poverty measures. Econometrica, 52(3), 761-766.");
paper.reference("International Food Policy Research Institute (2022). 2021 Social Accounting Matrix for Zambia: A Nexus Project SAM. Washington, DC: IFPRI.");
paper.reference("Lofgren, H., Thurlow, J. and Robinson, S. (2004). Prospects for growth and poverty reduction in Zambia, 2001-2015. DSGD Discussion Paper 11. Washington, DC: IFPRI.");
paper.reference("Republic of Zambia (2026a). Address by the President, Mr Hakainde Hichilema, at the opening of the 14th National Assembly, October 2026. Lusaka.");
paper.reference("Republic of Zambia (2026b). 2027 Budget Address by the Minister of Finance and National Planning. Lusaka.");
paper.reference("Singh, S. K. and Maddala, G. S. (1976). A function for size distribution of incomes. Econometrica, 44(5), 963-970.");
paper.reference("Zambia Statistics Agency (2023). Highlights of the 2022 poverty assessment in Zambia. Lusaka.");
paper.reference("Zambian Economist (2026). Grow Zambia Agenda: which of the eight 2031 targets can Zambia hit? zambianeconomist.com, November 2026.");

// ===== Step 7: save it ==============================================================
paper.save(FILE);
