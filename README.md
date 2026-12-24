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
| A tariff cut by one importer: trade creation, diversion, duties, welfare (SMART) | `Smart` |
| Tariff changes in a world market for one product (GSIM) | `Gsim` |
| Who gains and loses at home from price and wage changes | `Households` |

The computable general equilibrium models of the Practical Guide's chapter 5 are described there but not built here.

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
- SMART and GSIM: the guide prints no complete example, so they are checked against their formulas and properties (markets
  clear, diversion adds up to zero). In GSIM the consumer gain is minus the area under demand for price rises and falls alike;
  the guide's printed formula has the wrong sign on the triangle when prices rise.

`tests/run_tests.jsh` repeats the checks that need no data from the guides.

## Data and licences

- Trade: UNCTADstat (CC BY 3.0 IGO), GDP: World Bank WDI (CC BY 4.0). Cite them when you publish.
- Capitals, areas and land borders: [GeoNames](https://www.geonames.org), CC BY 4.0. Distances are between capitals, not
  weighted by population. Languages and colonial ties are this package's own list.
- UNCTAD's trade matrix fills gaps with estimates, and `Trade.output` is a rough figure: use gross output if you have it.

This package is not endorsed by UNCTAD, the WTO or the World Bank.

## Examples

- `trade_gravity`: the guide's gravity models, trade agreements and the distance puzzle (needs the guide's data)
- `trade_equilibrium`: a world without borders, and NAFTA (needs the guide's data)
- `trade_zambia_gravity`: 70 countries with live data, SADC and COMESA, a cut in trade costs
- `trade_zambia_exports`: comparative advantage, concentration, new products and matching importers, live data
- `trade_tariffs`: effective protection, SMART, GSIM and households

Run one with `example("trade", "trade_gravity")`.

## For the author: changing the package

1. Edit the sources in `src/njava/trade/`.
2. Build `jar/trade.jar`: `build.bat` (Windows), or in NJava: `njava.Pkg.build("C:/.../njava-trade")`.
3. Test without internet: `/open tests/run_tests.jsh` in the console, started from this folder.
4. Raise `Version` in `DESCRIPTION`, commit and push.
