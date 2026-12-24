package njava.trade;

import tech.tablesaw.api.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Reads Stata data files (.dta, formats 113 to 119: Stata 8 to 19) into a table, in pure Java.
 * Text variables become text columns, daily, monthly and quarterly dates become dates, and all other numbers become columns of
 * doubles. Stata's missing values are missing, and value labels are not read: coded variables keep their numbers.
 */
public final class Stata {
    private Stata() {}

    /** The data of a .dta file. */
    public static Table read(String path) { return new Reader(path).table(); }

    /** The variables of a .dta file: name, type and Stata's variable label. */
    public static Table variables(String path) {
        Reader r = new Reader(path);
        StringColumn n = StringColumn.create("name"), y = StringColumn.create("type"), l = StringColumn.create("label");
        for (int i = 0; i < r.k; i++) { n.append(r.names[i]); y.append(r.kind(i)); l.append(r.labels[i]); }
        return Table.create(Path.of(path).getFileName().toString(), n, y, l);
    }

    private static final class Reader {
        final String file;
        final ByteBuffer b;
        int format, k, dataAt;
        long n;
        int[] type;                 // 1..2045 text of that width, or the codes below
        String[] names, labels, formats;
        int strls;                  // where long strings start
        Charset cs;
        static final int BYTE = -1, INT = -2, LONG = -3, FLOAT = -4, DOUBLE = -5, STRL = -6;

        Reader(String path) {
            Path p = Path.of(path);
            file = p.getFileName().toString();
            try { b = ByteBuffer.wrap(Files.readAllBytes(p)); }
            catch (NoSuchFileException e) { throw new IllegalArgumentException("There is no file " + path); }
            catch (IOException e) { throw new UncheckedIOException("Could not read " + path, e); }
            if (b.capacity() < 120) throw bad("it is too short");
            try { if (b.get(0) == '<') modern(); else old(); }
            catch (IndexOutOfBoundsException | java.nio.BufferUnderflowException | IllegalArgumentException e) {
                if (e instanceof IllegalArgumentException && e.getMessage() != null && e.getMessage().startsWith(file)) throw e;
                throw bad("its header is damaged");
            }
        }

        IllegalArgumentException bad(String why) { return new IllegalArgumentException(file + " is not a Stata file this package can read: " + why + "."); }

        String kind(int i) {
            return switch (type[i]) { case BYTE -> "byte"; case INT -> "int"; case LONG -> "long"; case FLOAT -> "float"; case DOUBLE -> "double"; case STRL -> "strL"; default -> "str" + type[i]; };
        }

        String str(int at, int len) {
            int e = 0;
            while (e < len && b.get(at + e) != 0) e++;
            return new String(b.array(), at, e, cs);
        }

        /** Formats 113 to 115: fixed binary layout. */
        void old() {
            format = b.get(0) & 255;
            if (format < 113 || format > 115) throw bad("it has format " + format + "; save it again in Stata with saveold");
            b.order(b.get(1) == 1 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
            cs = Charset.forName("windows-1252");
            k = b.getShort(4) & 0xffff;
            n = b.getInt(6) & 0xffffffffL;
            int at = 10 + 81 + 18;
            setup();
            for (int i = 0; i < k; i++) {
                int c = b.get(at + i) & 255;
                type[i] = switch (c) { case 251 -> BYTE; case 252 -> INT; case 253 -> LONG; case 254 -> FLOAT; case 255 -> DOUBLE; default -> c; };
            }
            at += k;
            for (int i = 0; i < k; i++) names[i] = str(at + 33 * i, 33);
            at += 33 * k + 2 * (k + 1);
            int fw = format == 113 ? 12 : 49;
            for (int i = 0; i < k; i++) formats[i] = str(at + fw * i, fw);
            at += fw * k + 33 * k;
            for (int i = 0; i < k; i++) labels[i] = str(at + 81 * i, 81);
            at += 81 * k;
            while (true) {                                      // expansion fields
                int t = b.get(at), len = b.getInt(at + 1);
                at += 5;
                if (t == 0 && len == 0) break;
                at += len;
            }
            dataAt = at;
        }

        /** Formats 117 to 119: tagged sections with a map of offsets. */
        void modern() {
            String head = new String(b.array(), 0, Math.min(200, b.capacity()), StandardCharsets.ISO_8859_1);
            int r = head.indexOf("<release>");
            if (r < 0) throw bad("it has no release number");
            format = Integer.parseInt(head.substring(r + 9, r + 12));
            if (format < 117 || format > 119) throw bad("it has format " + format);
            b.order(head.contains("<byteorder>MSF") ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
            cs = format == 117 ? Charset.forName("windows-1252") : StandardCharsets.UTF_8;
            int kAt = head.indexOf("<K>") + 3, nAt = kAt + (format == 119 ? 4 : 2) + "</K><N>".length();
            k = format == 119 ? b.getInt(kAt) : b.getShort(kAt) & 0xffff;
            n = format == 117 ? b.getInt(nAt) & 0xffffffffL : b.getLong(nAt);
            int map = new String(b.array(), 0, Math.min(1000, b.capacity()), StandardCharsets.ISO_8859_1).indexOf("<map>") + 5;
            int[] at = new int[14];
            for (int i = 0; i < 14; i++) at[i] = Math.toIntExact(b.getLong(map + 8 * i));
            setup();
            int nw = format == 117 ? 33 : 129, lw = format == 117 ? 81 : 321;
            int t = at[2] + "<variable_types>".length(), v = at[3] + "<varnames>".length(), l = at[7] + "<variable_labels>".length(), f = at[5] + "<formats>".length(), fw = format == 117 ? 49 : 57;
            for (int i = 0; i < k; i++) {
                int c = b.getShort(t + 2 * i) & 0xffff;
                type[i] = switch (c) { case 65530 -> BYTE; case 65529 -> INT; case 65528 -> LONG; case 65527 -> FLOAT; case 65526 -> DOUBLE; case 32768 -> STRL; default -> c; };
                names[i] = str(v + nw * i, nw);
                labels[i] = str(l + lw * i, lw);
                formats[i] = str(f + fw * i, fw);
            }
            strls = at[10] + "<strls>".length();
            dataAt = at[9] + "<data>".length();
        }

        void setup() { type = new int[k]; names = new String[k]; labels = new String[k]; formats = new String[k]; }

        static int width(int t) { return switch (t) { case BYTE -> 1; case INT -> 2; case LONG, FLOAT -> 4; case DOUBLE, STRL -> 8; default -> t; }; }

        Table table() {
            int rows = Math.toIntExact(n), w = 0;
            for (int t : type) w += width(t);
            if ((long) dataAt + n * w > b.capacity()) throw bad("it is cut short: copy or download it again");
            Table out = Table.create(file.replaceAll("(?i)\\.dta$", ""));
            int off = dataAt;
            for (int i = 0; i < k; i++) {
                if (type[i] > 0 || type[i] == STRL) {
                    String[] v = new String[rows];
                    Map<String, String> pool = new HashMap<>();
                    for (int r = 0; r < rows; r++) v[r] = type[i] == STRL ? longText(off + r * w) : pool.computeIfAbsent(str(off + r * w, type[i]), s -> s);
                    out.addColumns(StringColumn.create(names[i], v));
                } else {
                    double[] v = new double[rows];
                    for (int r = 0; r < rows; r++) v[r] = value(off + r * w, type[i]);
                    out.addColumns(dated(formats[i]) ? dates(names[i], v, formats[i]) : DoubleColumn.create(names[i], v));
                }
                off += width(type[i]);
            }
            return out;
        }

        Map<String, String> texts;

        /** A long string (strL): the cell holds the variable and row under which the text is stored after the data. */
        String longText(int at) {
            if (texts == null) {
                texts = new HashMap<>();
                int q = strls, ow = format == 117 ? 4 : 8;
                while (b.get(q) == 'G' && b.get(q + 1) == 'S' && b.get(q + 2) == 'O') {
                    int v = b.getInt(q + 3), kind = b.get(q + 7 + ow) & 255, len = b.getInt(q + 8 + ow);
                    long o = ow == 4 ? b.getInt(q + 7) : b.getLong(q + 7);
                    if (kind == 130) len--;                     // text ends with a zero
                    texts.put(v + "|" + o, kind == 130 ? new String(b.array(), q + 12 + ow, len, cs) : "");
                    q += 12 + ow + len + (kind == 130 ? 1 : 0);
                }
            }
            int vw = format == 117 ? 4 : format == 118 ? 2 : 3;
            return texts.getOrDefault(whole(at, vw) + "|" + whole(at + vw, 8 - vw), "");
        }

        long whole(int at, int bytes) {
            long v = 0;
            for (int i = 0; i < bytes; i++) v = v << 8 | b.get(b.order() == ByteOrder.BIG_ENDIAN ? at + i : at + bytes - 1 - i) & 255;
            return v;
        }

        static boolean dated(String f) { return f.matches("%-?(td|d|tm|tq).*"); }

        /** Days, months or quarters since 1960 as dates (the first day of a month or quarter). */
        static DateColumn dates(String name, double[] v, String f) {
            java.time.LocalDate z = java.time.LocalDate.of(1960, 1, 1);
            DateColumn d = DateColumn.create(name);
            for (double x : v) {
                if (Double.isNaN(x)) d.appendMissing();
                else d.append(f.matches("%-?tm.*") ? z.plusMonths((long) x) : f.matches("%-?tq.*") ? z.plusMonths(3 * (long) x) : z.plusDays((long) x));
            }
            return d;
        }

        double value(int at, int t) {
            switch (t) {
                case BYTE: { int v = b.get(at); return v > 100 ? Double.NaN : v; }
                case INT: { int v = b.getShort(at); return v > 32740 ? Double.NaN : v; }
                case LONG: { int v = b.getInt(at); return v > 2147483620 ? Double.NaN : v; }
                case FLOAT: { float v = b.getFloat(at); return v > 1.7014118e38f ? Double.NaN : v; }
                default: { double v = b.getDouble(at); return v > 8.98846567431157e307 ? Double.NaN : v; }
            }
        }
    }
}
