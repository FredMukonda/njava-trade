package njava.trade;

import njava.Out;
import tech.tablesaw.api.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Facts about countries for the gravity model: distance between capitals, common borders, languages and colonial ties, and
 * the members of trade agreements. Nothing is downloaded.
 *
 * <pre>
 *   Countries.distance("ZMB", "KEN");              // km between Lusaka and Nairobi
 *   Table t = Countries.addTo(bilateral);          // adds DIST CNTG LANG CLNY
 *   Countries.members("SADC");
 * </pre>
 *
 * Capitals, areas and land borders come from GeoNames (geonames.org, CC BY 4.0). Languages and colonial ties are the package's
 * own list: the official or main language of government, and the last overseas colonial power (since about 1750).
 */
public final class Countries {
    private Countries() {}

    private record C(String iso, String name, String capital, double lat, double lon, double area, Set<String> near) {}

    private static final Map<String, C> ALL = new TreeMap<>();
    private static final Map<String, Set<String>> SPEAK = new HashMap<>();
    private static final Map<String, Set<String>> RULER = new HashMap<>();
    private static final Map<String, String> GROUPS = new TreeMap<>();

    static {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(Objects.requireNonNull(Countries.class.getResourceAsStream("/countries.csv")), StandardCharsets.UTF_8))) {
            r.readLine();
            for (String s; (s = r.readLine()) != null; ) {
                String[] f = s.split(";", -1);
                ALL.put(f[0], new C(f[0], f[1], f[2], Double.parseDouble(f[3]), Double.parseDouble(f[4]), Double.parseDouble(f[5]), Set.of(Cols.words(f[6]))));
            }
        } catch (IOException e) { throw new UncheckedIOException(e); }

        speak("English", "USA GBR CAN AUS NZL IRL ZAF NGA GHA KEN UGA TZA ZMB ZWE MWI BWA NAM LSO SWZ GMB SLE LBR SSD RWA CMR MUS SYC IND PAK PHL SGP HKG MLT JAM TTO BRB BHS BLZ GUY ATG DMA GRD KNA LCA VCT FJI PNG SLB VUT WSM TON KIR FSM MHL PLW");
        speak("French", "FRA BEL CHE LUX CAN MCO SEN CIV MLI BFA NER BEN TGO GIN CMR GAB COG COD CAF TCD MDG BDI RWA DJI COM MUS SYC HTI VUT");
        speak("Spanish", "ESP MEX ARG COL CHL PER VEN ECU BOL PRY URY CRI PAN NIC HND SLV GTM CUB DOM GNQ");
        speak("Portuguese", "PRT BRA AGO MOZ CPV GNB STP TLS MAC");
        speak("Arabic", "SAU ARE QAT KWT BHR OMN YEM IRQ SYR JOR LBN PSE EGY SDN LBY TUN DZA MAR MRT DJI SOM COM TCD");
        speak("German", "DEU AUT CHE LUX LIE BEL");
        speak("Dutch", "NLD BEL SUR ABW CUW");
        speak("Italian", "ITA CHE SMR");
        speak("Chinese", "CHN TWN HKG MAC SGP");
        speak("Malay", "MYS BRN SGP IDN");
        speak("Tamil", "IND LKA SGP");
        speak("Swahili", "TZA KEN UGA");
        speak("Setswana", "BWA ZAF"); speak("Sesotho", "LSO ZAF"); speak("Siswati", "SWZ ZAF");
        speak("Russian", "RUS BLR KAZ KGZ");
        speak("Greek", "GRC CYP"); speak("Turkish", "TUR CYP"); speak("Korean", "KOR PRK"); speak("Romanian", "ROU MDA");
        speak("Swedish", "SWE FIN"); speak("Albanian", "ALB XKX"); speak("Persian", "IRN AFG TJK"); speak("Serbian", "SRB BIH MNE"); speak("Croatian", "HRV BIH");

        ruler("GBR", "ZAF NGA GHA KEN UGA TZA ZMB ZWE MWI BWA LSO SWZ GMB SLE EGY SDN MUS SYC IND PAK BGD LKA MMR MYS SGP HKG BRN MDV CYP MLT IRQ KWT QAT ARE BHR JOR ISR PSE JAM TTO BRB BHS BLZ GUY ATG DMA GRD KNA LCA VCT FJI SLB TON KIR AUS NZL CAN IRL USA");
        ruler("FRA", "HTI SEN CIV MLI BFA NER BEN TGO GIN CMR GAB COG CAF TCD MDG DJI COM MRT DZA TUN MAR SYR LBN VNM LAO KHM");
        ruler("PRT", "BRA AGO MOZ CPV GNB STP TLS MAC"); ruler("BEL", "COD RWA BDI"); ruler("ESP", "GNQ ARG BOL CHL COL CRI CUB DOM ECU SLV GTM HND MEX NIC PAN PRY PER PHL URY VEN"); ruler("NLD", "IDN SUR ABW CUW");
        ruler("USA", "PHL"); ruler("JPN", "KOR PRK TWN"); ruler("ITA", "LBY ERI SOM"); ruler("ZAF", "NAM"); ruler("AUS", "PNG");

        GROUPS.put("SADC", "AGO BWA COM COD SWZ LSO MDG MWI MUS MOZ NAM SYC ZAF TZA ZMB ZWE");
        GROUPS.put("COMESA", "BDI COM COD DJI EGY ERI SWZ ETH KEN LBY MDG MWI MUS RWA SYC SOM SDN TUN UGA ZMB ZWE");
        GROUPS.put("EAC", "BDI COD KEN RWA SOM SSD TZA UGA");
        GROUPS.put("SACU", "BWA SWZ LSO NAM ZAF");
        GROUPS.put("ECOWAS", "BEN CPV CIV GMB GHA GIN GNB LBR NGA SEN SLE TGO");
        GROUPS.put("EU", "AUT BEL BGR HRV CYP CZE DNK EST FIN FRA DEU GRC HUN IRL ITA LVA LTU LUX MLT NLD POL PRT ROU SVK SVN ESP SWE");
        GROUPS.put("USMCA", "CAN MEX USA");
        GROUPS.put("MERCOSUR", "ARG BRA PRY URY");
        GROUPS.put("ASEAN", "BRN KHM IDN LAO MYS MMR PHL SGP THA VNM");
        GROUPS.put("GCC", "BHR KWT OMN QAT SAU ARE");
    }

    private static void speak(String language, String codes) { for (String c : Cols.words(codes)) SPEAK.computeIfAbsent(c, k -> new HashSet<>()).add(language); }
    private static void ruler(String power, String codes) { for (String c : Cols.words(codes)) RULER.computeIfAbsent(c, k -> new HashSet<>()).add(power); }

    /** Codes that older data sets use. */
    private static String now(String code) {
        String k = code.strip().toUpperCase(Locale.ROOT);
        return switch (k) { case "ROM" -> "ROU"; case "ZAR" -> "COD"; case "TMP" -> "TLS"; case "BUR" -> "MMR"; default -> k; };
    }

    private static C c(String code) {
        C c = ALL.get(now(code));
        if (c == null) for (C x : ALL.values()) if (x.name.equalsIgnoreCase(code.strip())) return x;
        if (c == null) throw new IllegalArgumentException("No country \"" + code + "\". Use codes of three letters (ZMB) or see Countries.table().");
        return c;
    }

    /** All countries: iso3, name, capital, lat, lon, area (km2). */
    public static Table table() {
        List<C> l = new ArrayList<>(ALL.values());
        return Table.create("Countries", StringColumn.create("iso3", l.stream().map(C::iso).toList()), StringColumn.create("country", l.stream().map(C::name).toList()),
                StringColumn.create("capital", l.stream().map(C::capital).toList()), DoubleColumn.create("lat", l.stream().mapToDouble(C::lat).toArray()),
                DoubleColumn.create("lon", l.stream().mapToDouble(C::lon).toArray()), DoubleColumn.create("area", l.stream().mapToDouble(C::area).toArray()));
    }

    /** The English name: name("ZMB") is Zambia. */
    public static String name(String code) { return c(code).name; }

    /** Area, km2. */
    public static double area(String code) { return c(code).area; }

    /** Distance between two capitals in km, along the surface of the earth; for one country, 0.67 times the square root of area over pi. */
    public static double distance(String a, String b) {
        C x = c(a), y = c(b);
        if (x == y) return 0.67 * Math.sqrt(x.area / Math.PI);
        double p = Math.toRadians(x.lat), q = Math.toRadians(y.lat), u = Math.sin((q - p) / 2), v = Math.sin(Math.toRadians(y.lon - x.lon) / 2);
        return 2 * 6371 * Math.asin(Math.sqrt(u * u + Math.cos(p) * Math.cos(q) * v * v));
    }

    /** Whether two countries share a land border. */
    public static boolean border(String a, String b) { C x = c(a), y = c(b); return x.near.contains(y.iso) || y.near.contains(x.iso); }

    /** Whether two countries share an official or main language of government. */
    public static boolean language(String a, String b) {
        String x = c(a).iso, y = c(b).iso;
        return !x.equals(y) && !Collections.disjoint(SPEAK.getOrDefault(x, Set.of()), SPEAK.getOrDefault(y, Set.of()));
    }

    /** Whether one country ruled the other as an overseas colony, protectorate or mandate (since about 1750). */
    public static boolean colony(String a, String b) { String x = c(a).iso, y = c(b).iso; return RULER.getOrDefault(x, Set.of()).contains(y) || RULER.getOrDefault(y, Set.of()).contains(x); }

    /**
     * The members of a group, as codes: members("SADC"). Known groups: SADC COMESA EAC SACU ECOWAS EU USMCA MERCOSUR ASEAN GCC,
     * with their members today, and "neighbours of ZMB". For past years, or a free trade area that only some members have
     * joined, type the codes yourself.
     */
    public static String members(String group) {
        String g = group.strip();
        String m = GROUPS.get(g.toUpperCase(Locale.ROOT));
        if (m != null) return m;
        if (g.toLowerCase(Locale.ROOT).startsWith("neighbours of ")) return String.join(" ", new TreeSet<>(c(g.substring(14)).near));
        throw new IllegalArgumentException("No group \"" + group + "\". Known: " + String.join(" ", GROUPS.keySet()) + ", or \"neighbours of ZMB\".");
    }

    /** Codes from a list that may hold codes, group names or both: "SADC KEN" (each country once). */
    static List<String> codes(String s) {
        if (s.strip().toLowerCase(Locale.ROOT).startsWith("neighbours of ")) return List.of(Cols.words(members(s)));
        Set<String> r = new LinkedHashSet<>();
        for (String w : Cols.words(s)) { String m = GROUPS.get(w.toUpperCase(Locale.ROOT)); if (m == null) r.add(w); else r.addAll(List.of(Cols.words(m))); }
        return new ArrayList<>(r);
    }

    /**
     * Adds to bilateral data the distance between capitals in km (DIST), and 0/1 columns for a common land border (CNTG), a
     * common language (LANG) and a colonial tie (CLNY). Rows with a country not in the list get missing values.
     */
    public static Table addTo(Table t) {
        String[] a = Cols.text(t, Cols.need(t, "exporter", Cols.EXPORTER)), b = Cols.text(t, Cols.need(t, "importer", Cols.IMPORTER));
        double[][] v = new double[4][a.length];
        Set<String> miss = new TreeSet<>();
        for (int i = 0; i < a.length; i++) {
            for (String x : new String[]{a[i], b[i]}) if (!ALL.containsKey(now(x))) miss.add(x);
            if (!ALL.containsKey(now(a[i])) || !ALL.containsKey(now(b[i]))) { for (double[] w : v) w[i] = Double.NaN; continue; }
            v[0][i] = distance(a[i], b[i]);
            v[1][i] = border(a[i], b[i]) ? 1 : 0; v[2][i] = language(a[i], b[i]) ? 1 : 0; v[3][i] = colony(a[i], b[i]) ? 1 : 0;
        }
        if (!miss.isEmpty()) System.out.println("No location for: " + String.join(" ", miss) + ". Their distances are missing.");
        Table r = t.copy();
        String[] n = {"DIST", "CNTG", "LANG", "CLNY"};
        for (int k = 0; k < 4; k++) Cols.put(r, n[k], v[k]);
        return r;
    }

    /** Prints what is known about a pair of countries. */
    public static void pair(String a, String b) {
        Out.print(new StringBuilder(Out.title(name(a) + " and " + name(b))).append('\n')
                .append(Out.kv("capitals", c(a).capital + ", " + c(b).capital)).append('\n')
                .append(Out.kv("distance", String.format(Locale.US, "%.0f km", distance(a, b)))).append('\n')
                .append(Out.kv("land border", border(a, b) ? "yes" : "no", "common language", language(a, b) ? "yes" : "no")).append('\n')
                .append(Out.kv("colonial tie", colony(a, b) ? "yes" : "no")));
    }
}
