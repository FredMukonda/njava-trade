package njava.trade;

import tech.tablesaw.api.*;
import tech.tablesaw.columns.Column;

import java.util.*;

/** Finds and reads columns of a table, whatever case or usual name they have. */
final class Cols {
    private Cols() {}

    static final String[] EXPORTER = {"exporter", "exp", "iso3_o", "iso_o", "origin", "iso3_exporter", "reporter", "ccode"},
            IMPORTER = {"importer", "imp", "iso3_d", "iso_d", "destination", "iso3_importer", "partner", "pcode"},
            YEAR = {"year", "period", "time", "date"},
            TRADE = {"trade", "flow", "exports", "tradevalue", "trade_value", "value", "x"},
            COUNTRY = {"iso3", "country", "reporter", "exporter", "ccode", "economy"},
            PRODUCT = {"product", "sector", "hs6", "hs", "sitc", "commodity", "good", "line"},
            VALUE = {"value", "exports", "trade", "imports", "tradevalue", "trade_value", "exp_tv"};

    /** The first of these names the table has (any case), or null. */
    static String find(Table t, String... names) {
        for (String n : names) for (String c : t.columnNames()) if (c.equalsIgnoreCase(n)) return c;
        return null;
    }

    /** Like find, but explains what is missing. */
    static String need(Table t, String what, String... names) {
        String c = find(t, names);
        if (c == null) throw new IllegalArgumentException("The table needs a column for the " + what + " (for example \"" + names[0] + "\"). It has: "
                + String.join(", ", t.columnNames()) + ". Rename one with t.column(\"old\").setName(\"" + names[0] + "\").");
        return c;
    }

    static double[] num(Table t, String name) {
        String c = find(t, name);
        if (c == null) throw new IllegalArgumentException("The table has no column \"" + name + "\". It has: " + String.join(", ", t.columnNames()) + ".");
        Column<?> col = t.column(c);
        if (col instanceof NumericColumn<?> n) return n.asDoubleArray();
        if (col instanceof BooleanColumn b) { double[] v = new double[b.size()]; for (int i = 0; i < v.length; i++) v[i] = b.isMissing(i) ? Double.NaN : b.get(i) ? 1 : 0; return v; }
        double[] v = new double[col.size()];
        for (int i = 0; i < v.length; i++) {
            String s = col.isMissing(i) ? "" : col.getString(i).strip();
            try { v[i] = s.isEmpty() ? Double.NaN : Double.parseDouble(s.matches("\\d{4}-.*") ? s.substring(0, 4) : s); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("Column \"" + c + "\" is not numeric (row " + (i + 1) + " is \"" + s + "\")."); }
        }
        return v;
    }

    static String[] text(Table t, String name) {
        Column<?> col = t.column(name);
        String[] v = new String[col.size()];
        for (int i = 0; i < v.length; i++) {
            if (col.isMissing(i)) { v[i] = ""; continue; }
            if (col instanceof DoubleColumn d) { double x = d.getDouble(i); v[i] = x == Math.rint(x) ? String.valueOf((long) x) : String.valueOf(x); }
            else v[i] = col.getString(i).strip();
        }
        return v;
    }

    static int[] years(Table t, String name) {
        if (name == null) return new int[t.rowCount()];
        double[] v = num(t, name);
        int[] y = new int[v.length];
        for (int i = 0; i < v.length; i++) y[i] = Double.isNaN(v[i]) ? 0 : (int) Math.floor(v[i]);
        return y;
    }

    static String[] words(String s) {
        String x = s == null ? "" : s.strip();
        return x.isEmpty() ? new String[0] : x.split("[\\s,;]+");
    }

    static double sum(double[] v) { double s = 0; for (double x : v) if (!Double.isNaN(x)) s += x; return s; }

    static void put(Table t, String name, double[] v) {
        String c = find(t, name);
        if (c != null) t.removeColumns(c);
        t.addColumns(DoubleColumn.create(name, v));
    }

    /** Sets how numbers of a result table print: no decimals for amounts, a few for the rest. The values stay as they are. */
    static Table nice(Table t) {
        for (Column<?> c : t.columns()) if (c instanceof DoubleColumn d) {
            double m = 0, r = 0;
            for (double v : d.asDoubleArray()) if (!Double.isNaN(v) && !Double.isInfinite(v)) { m = Math.max(m, Math.abs(v)); r = Math.max(r, Math.abs(v - Math.rint(v))); }
            d.setPrintFormatter(tech.tablesaw.columns.numbers.NumberColumnFormatter.fixedWithGrouping(m >= 1e5 || r < 1e-12 ? 0 : m >= 1000 ? 1 : 3));
        }
        return t;
    }
}
