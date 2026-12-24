# njava-trade

**Trade economics: gravity models, general equilibrium, tariffs, simulations and export indicators**, a package for
[NJava](https://github.com/FredMukonda), the pure-Java econometrics platform.

It covers the methods of the UNCTAD/WTO books *A Practical Guide to Trade Policy Analysis* (2012) and *An Advanced Guide to
Trade Policy Analysis: The Structural Gravity Model* (2016). It works with the guides' Stata files, with your own data, and
with live data from the NJava packages `unctad` and `wdi`.

## Install

In the NJava Workbench (or the `njava` console), type:

```java
xenoInstall("trade");          // brings unctad and wdi with it
Trade.guide();                 // what there is
```

## What is in it

| task | class |
|---|---|
| Read Stata, csv and Excel files; bilateral trade, exports and imports from the web | `Trade`, `Stata` |
| Distance between capitals, borders, language, colonial ties, members of SADC, COMESA ... | `Countries` |
| Comparative advantage, concentration, new products, PRODY and EXPY, match with importers | `Exports`, `Measures` |
| Tariff averages, peaks, bound rates, Swiss formula, effective protection, restrictiveness | `Tariffs` |
| Gravity models: least squares and PPML, any fixed effects, clustered errors, RESET test | `Gravity`, `GravityFit` |
| General equilibrium effects of agreements, borders and trade costs | `TradeGE` |
| The whole economy of one country, from its social accounting matrix (CGE) | `Cge` |
| Poverty and inequality behind a CGE model, growth, cash transfers | `Poverty` |
| A research paper in Word and LaTeX from CGE results | `CgePaper` |
| The world economy, many countries and sectors (CGE) | `WorldCge` |
| A tariff cut by one importer: trade creation, diversion, duties, welfare (SMART) | `Smart` |
| Tariff changes in a world market for one product (GSIM) | `Gsim` |
| Who gains and loses at home from price and wage changes | `Households` |

## A gravity model in five lines

```java
Table t = Trade.bilateral(Trade.LARGE + " SADC KEN UGA", 2015, 2023);      // UNCTAD trade, World Bank GDP, geography
Gravity g = Gravity.of(t).every(4).agreement("SADC", "SADC", 2008);
GravityFit m = g.ppml("ln(DIST) CNTG LANG CLNY SADC", "exporter-year importer-year");
m.summary();
System.out.println(m.percent("SADC"));
```

Terms are separated by spaces: a column (`RTA`), its log (`ln(DIST)`), `ln(1+TARIFF)`, a square (`sq(X)`), a product
(`ln(DIST)*border`), or one coefficient per year (`ln(DIST)@year`). Fixed effects are `exporter`, `importer`, `year`,
`exporter-year`, `importer-year`, `pair`, `direction` (each direction of a pair apart), `intra` (each country's trade with
itself) or any column. Effects are absorbed, not added as dummies, so large panels take seconds.

## General equilibrium

```java
TradeGE r = m.baseline().sigma(7).scenario("RTA=0 within CAN USA MEX");
r.summary();  r.table();  r.flows();  r.plot();
```

A scenario sets a variable (`border=0`, `RTA=1 from ZMB to KEN`, `TARIFF*0.5`) or changes trade costs directly
(`cost=-10 within SADC`, in %). The model needs each country's trade with itself; `Gravity.domestic` adds it from output.

The package solves the market-clearing equations exactly. The guide's Stata code repeats an estimation until prices change by
less than 0.01, which stops a little earlier; `asPublished()` repeats that procedure.

## The whole economy of one country

```java
Cge zambia = Cge.nexus("IFPRI_SAM_ZMB_2021.csv", Cge.SECTORS);             // an IFPRI Nexus social accounting matrix
Cge shortRun = zambia.specific("fcap").fixedWage("flab-n flab-p").balanced();   // how the economy adjusts
Cge r = shortRun.worldPrice("metals", 10);
r.summary();  r.activities();  r.households();  r.plot("exports");
```

`Cge.nexus` reads the matrices of IFPRI's Nexus project, which exist for many countries. `Cge.of(table, "sectors=...; factors=...;
households=...")` takes any other matrix, `Cge.read` reads one from csv and `Cge.balance` closes small gaps.

- **Changes**: `tariff`, `tariffs`, `quota` (with the tariff that does the same), `exportTax`, `salesTax`, `worldPrice`,
  `exportPrice`, `importPrice`, `productivity`, `supply`, `foreignSaving`. They can be chained.
- **Output targets**: `target("mining=50", "fcap", 0.6)` raises output by 50% with new capital, of whose return 60% goes abroad;
  `target("crops=20", "productivity", 0)` does it with better yields. `targetTable()` shows how much capital or productivity it takes.
- **How the economy adjusts**: factors move freely (default), stay in their activity (`specific`), work at a fixed real wage
  (`fixedWage`), or grow until their return is back (`longRun`); investment is fixed (default), follows saving
  (`investmentFollowsSaving`) or shares gains and losses with households and government (`balanced`); lost revenue can be made
  up (`replaceRevenue`). The choice matters as much as the elasticities, so try more than one.
- **Year by year**: `path("fcap", 10, 3, 1)` lets investment build capital for ten years, with and without the policy.
- **Elasticities** are not in a social accounting matrix. The defaults (2 for trade, 0.8 between factors) are conventions, not
  estimates: set your own with `trade`, `factors` and `demand`.
- When a country exports more of a good than it makes, exports are taken to hold home goods and imports in the proportion of
  supply, and the imported part passes through at world prices.
- With all factors mobile, small sectors that export most of their output react very strongly. Use `specific("fcap")` or
  grouped sectors for price changes.

### Poverty, inequality and a paper

```java
Poverty now = Poverty.area("Rural", 59.9, 78.8, 37.5, 44.4).and("Urban", 40.1, 31.9, 10.6, 44.0);   // people, poverty rate, gap, Gini
Poverty then = now.grow(10).with(r, "Rural=hhd-r1 hhd-r2 hhd-r3 hhd-r4 hhd-r5; Urban=hhd-u1 hhd-u2 hhd-u3 hhd-u4 hhd-u5");
Data.show(Poverty.compare("Now", now, "Then", then));

CgePaper p = new CgePaper("Copper prices and poverty in Zambia", "My name", "My university");
p.heading("Data");     p.data(zambia);              // tables of the base year
p.heading("Model");    p.model(shortRun);           // equations, closure, elasticities
p.heading("Results");  p.results("Copper +10%", r); p.poverty("Now", now, "Then", then);
p.save("output/paper");                             // paper.docx and paper.tex
```

`Poverty.area` fits a distribution that has exactly the published poverty rate, poverty gap and Gini; `Poverty.of` takes a survey
instead. The examples `trade_grow_zambia` and `trade_grow_zambia_paper` study the eight targets of Zambia's Grow Zambia Agenda.

## The world economy

```java
WorldCge w = WorldCge.of(trade, gdp).elasticity("goods", 5).valueAdded("goods", 0.5);
w.tradeCosts("SADC", -10).summary();
w.tariffs("ZMB", "all", 10).country("ZMB");
```

`trade` has exporter, importer and trade, with each country's sales to itself, and if known sector and tariff (%). Goods are
made with labour and inputs from all sectors, tariffs pay into income, and `increasingReturns` adds firms that enter and leave.

## Your own files

```java
Trade.folder("Trade Economics using Njava");        // looked for in Documents, with its subfolders
Table t = Trade.read("Chapter1Application3.dta");
```

Stata formats 113 to 119 (Stata 8 and later) are read without Stata. The guides' data sets are not part of this package. Their
publishers offer them for download with the books, for example at
[wto.org](https://www.wto.org/english/res_e/publications_e/practical_guide12_e.htm).

## How it was checked

- Advanced Guide, chapter 1: tables 1, 2 and 3 and both exercises give the same coefficients, standard errors and numbers of
  observations to the three decimals printed (one standard error in table 1 and one total in table 3 differ by
  0.001). The R-squared of PPML is not the one in table 1 (0.946 against 0.614); here it covers the rows of the regression only.
  In the WTO exercise the standard errors agree when they are clustered by `direction`.
- Advanced Guide, chapter 2: with `asPublished()`, the border experiments and both NAFTA experiments agree with the guide's Stata result files
  for all 69 countries to within 0.0001 percentage points. The exact solution differs from them by up to 0.6 points in real GDP.
- Practical Guide: the worked examples of tables 1.3, 1.4, 1.5, 2.1 and 2.3.
- General equilibrium also satisfies the welfare formula of Arkolakis, Costinot and Rodriguez-Clare.
- `Cge`: repeats its matrix exactly, has no money illusion, and saving equals investment without being imposed. A second program,
  written separately in Python, gives the same welfare, output, wages and household effects for Zambia to four decimals. A quota
  does the same as its tariff, and small tariffs cost next to nothing in an economy without other distortions.
- `WorldCge`: the loss from ending trade follows the published formulas (with inputs, with constant and with increasing
  returns), and a second program in Python gives the same welfare effects of a tariff cut with two sectors and inputs.
- SMART and GSIM: the guide prints no complete example, so they are checked against their formulas and properties (markets
  clear, diversion adds up to zero). In GSIM the consumer gain is minus the area under demand for price rises and falls alike;
  the guide's printed formula has the wrong sign on the triangle when prices rise.

`tests/run_tests.jsh` repeats the checks that need no data from the guides.

## Data and licences

- Trade: UNCTADstat (CC BY 3.0 IGO), GDP: World Bank WDI (CC BY 4.0). Cite them when you publish.
- Capitals, areas and land borders: [GeoNames](https://www.geonames.org), CC BY 4.0. Distances are between capitals, not
  weighted by population. Languages and colonial ties are this package's own list.
- UNCTAD's trade matrix fills gaps with estimates, and `Trade.output` is a rough figure: use gross output if you have it.

- Social accounting matrices are not part of this package. IFPRI offers its Nexus matrices for download; cite them.

This package is not endorsed by UNCTAD, the WTO, the World Bank or IFPRI.

## Examples

- `trade_gravity`: the guide's gravity models, trade agreements and the distance puzzle (needs the guide's data)
- `trade_equilibrium`: a world without borders, and NAFTA (needs the guide's data)
- `trade_zambia_gravity`: 70 countries with live data, SADC and COMESA, a cut in trade costs
- `trade_cge_zambia`: copper prices, tariffs, harvests, a quota and ten years ahead in an economy-wide model of Zambia (needs
  IFPRI's matrix for 2021)
- `trade_cge_world`: trade inside SADC and a Zambian tariff in a world model of 64 countries, live data
- `trade_zambia_exports`: comparative advantage, concentration, new products and matching importers, live data
- `trade_tariffs`: effective protection, SMART, GSIM and households

Run one with `example("trade", "trade_gravity")`.

## For the author: changing the package

1. Edit the sources in `src/njava/trade/`.
2. Build `jar/trade.jar`: `build.bat` (Windows), or in NJava: `njava.Pkg.build("C:/.../njava-trade")`.
3. Test without internet: `/open tests/run_tests.jsh` in the console, started from this folder.
4. Raise `Version` in `DESCRIPTION`, commit and push.
