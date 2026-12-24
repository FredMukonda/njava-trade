package njava.trade;

import njava.Plot;
import org.knowm.xchart.*;
import org.knowm.xchart.style.markers.SeriesMarkers;

import java.awt.Color;
import java.util.*;

/** The charts this package draws. */
final class Charts {
    private Charts() {}

    static XYChart base(String title, String x, String y) {
        XYChart c = Plot.small(title, x, y);
        c.getStyler().setChartTitleFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 16));
        c.getStyler().setMarkerSize(7);
        return c;
    }

    static void points(XYChart c, String name, double[] x, double[] y, Color col) {
        XYSeries s = c.addSeries(name, x, y);
        s.setXYSeriesRenderStyle(XYSeries.XYSeriesRenderStyle.Scatter);
        s.setMarker(SeriesMarkers.CIRCLE);
        s.setMarkerColor(col);
    }

    /** Shows bars for the k largest values in size, sorted. Large amounts are drawn in thousands, millions or billions. */
    static void bars(String title, String y, String[] names, double[] v, int k) {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < v.length; i++) if (!Double.isNaN(v[i])) l.add(i);
        l.sort(Comparator.comparingDouble(i -> -Math.abs(v[i])));
        if (l.size() > k) l = new ArrayList<>(l.subList(0, k));
        l.sort(Comparator.comparingDouble(i -> -v[i]));
        double m = l.stream().mapToDouble(i -> Math.abs(v[i])).max().orElse(0), u = m >= 1e10 ? 1e9 : m >= 1e7 ? 1e6 : m >= 1e4 ? 1e3 : 1;
        String[] n = new String[l.size()];
        double[] w = new double[n.length];
        for (int i = 0; i < n.length; i++) { n[i] = names[l.get(i)]; if (n[i].length() > 18) n[i] = n[i].substring(0, 16).strip() + ".."; w[i] = v[l.get(i)] / u; }
        draw(title, "", u == 1 ? y : y + (u == 1e9 ? ", billion" : u == 1e6 ? ", million" : ", thousand"), n, w);
    }

    static void draw(String title, String x, String y, String[] names, double[] v) {
        double m = Arrays.stream(v).map(Math::abs).max().orElse(1);
        double d = m >= 100 ? 1 : m >= 10 ? 10 : 100;
        CategoryChart c = Plot.bar(title.length() > 60 ? title.substring(0, 58).strip() + ".." : title, x, y, names, Arrays.stream(v).map(z -> Math.round(z * d) / d).toArray());
        c.getStyler().setXAxisMaxLabelCount(names.length);
        c.getStyler().setLabelsVisible(names.length <= 10 && Arrays.stream(v).allMatch(z -> Math.abs(z) > 0.06 * m));      // no room for a number on a thin bar
        c.getStyler().setChartTitleFont(new java.awt.Font(java.awt.Font.SANS_SERIF, java.awt.Font.BOLD, 16));
        Plot.show(c);
    }
}
