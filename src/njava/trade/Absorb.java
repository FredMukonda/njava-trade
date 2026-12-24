package njava.trade;

import java.util.*;

/**
 * Takes sets of fixed effects out of variables by weighted least squares, without making dummies: symmetric sweeps over the
 * sets of effects, speeded up by conjugate gradients. Used by the gravity estimators, where there are thousands of effects.
 */
final class Absorb {
    final int n;
    final int[][] id;               // id[set][observation]
    final int[] groups;             // number of effects in each set
    private double[] w;
    private double[][] sw;          // sum of weights of each effect

    Absorb(int n, List<int[]> ids) {
        this.n = n;
        id = new int[ids.size()][];
        groups = new int[ids.size()];
        for (int f = 0; f < id.length; f++) {                   // renumber 0, 1, 2 ...
            HashMap<Integer, Integer> m = new HashMap<>();
            int[] g = new int[n], old = ids.get(f);
            for (int i = 0; i < n; i++) { Integer c = m.get(old[i]); if (c == null) { c = m.size(); m.put(old[i], c); } g[i] = c; }
            id[f] = g; groups[f] = m.size();
        }
    }

    void weights(double[] w) {
        this.w = w;
        sw = new double[id.length][];
        for (int f = 0; f < id.length; f++) { sw[f] = new double[groups[f]]; for (int i = 0; i < n; i++) sw[f][id[f][i]] += w[i]; }
    }

    private void sweep(double[] x, int f) {
        double[] s = new double[groups[f]];
        int[] g = id[f];
        for (int i = 0; i < n; i++) s[g[i]] += w[i] * x[i];
        for (int j = 0; j < s.length; j++) s[j] = sw[f][j] > 0 ? s[j] / sw[f][j] : 0;
        for (int i = 0; i < n; i++) x[i] -= s[g[i]];
    }

    /** x minus its symmetric projection. */
    private double[] gap(double[] x) {
        double[] y = x.clone();
        for (int f = 0; f < id.length; f++) sweep(y, f);
        for (int f = id.length - 2; f >= 0; f--) sweep(y, f);
        for (int i = 0; i < n; i++) y[i] = x[i] - y[i];
        return y;
    }

    private double dot(double[] a, double[] b) { double s = 0; for (int i = 0; i < n; i++) s += w[i] * a[i] * b[i]; return s; }

    /** The part of x that the fixed effects do not explain. */
    double[] residual(double[] x, double tol) {
        double[] y = x.clone();
        if (id.length == 0) return y;
        if (id.length == 1) { sweep(y, 0); return y; }
        double[] r = gap(y);
        for (int i = 0; i < n; i++) r[i] = -r[i];
        double[] u = r.clone();
        double rr = dot(r, r), scale = Math.max(dot(x, x), 1e-300);
        for (int it = 0; it < 5000 && rr > tol * tol * scale; it++) {
            double[] v = gap(u);
            double uv = dot(u, v);
            if (!(uv > 0)) break;
            double a = rr / uv;
            for (int i = 0; i < n; i++) { y[i] += a * u[i]; r[i] -= a * v[i]; }
            double nr = dot(r, r), be = nr / rr;
            rr = nr;
            for (int i = 0; i < n; i++) u[i] = r[i] + be * u[i];
        }
        return y;
    }

    /** Splits d, a sum of fixed effects, into the effects of each set (each up to the usual normalisation). */
    double[][] effects(double[] d) {
        double[][] a = new double[id.length][];
        for (int f = 0; f < id.length; f++) a[f] = new double[groups[f]];
        double[] r = d.clone();
        double scale = 1e-300;
        for (double v : d) scale = Math.max(scale, Math.abs(v));
        for (int it = 0; it < 200000; it++) {
            double big = 0;
            for (int f = 0; f < id.length; f++) {
                double[] s = new double[groups[f]], c = new double[groups[f]];
                for (int i = 0; i < n; i++) { s[id[f][i]] += r[i]; c[id[f][i]]++; }
                for (int j = 0; j < s.length; j++) { s[j] /= c[j]; a[f][j] += s[j]; big = Math.max(big, Math.abs(s[j])); }
                for (int i = 0; i < n; i++) r[i] -= s[id[f][i]];
            }
            if (big < 1e-11 * scale) break;
        }
        return a;
    }

    /** Independent fixed effects: all of them, less the ones that repeat others. */
    int rank() {
        int k = 0;
        for (int f = 0; f < id.length; f++) {
            k += groups[f];
            if (f > 0) k -= Math.max(1, components(0, f));
        }
        return k;
    }

    /** Connected groups in the graph that links the effects of two sets. */
    private int components(int f, int g) {
        int[] p = new int[groups[f] + groups[g]];
        for (int i = 0; i < p.length; i++) p[i] = i;
        int c = p.length;
        for (int i = 0; i < n; i++) {
            int a = root(p, id[f][i]), b = root(p, groups[f] + id[g][i]);
            if (a != b) { p[a] = b; c--; }
        }
        return c;
    }

    private static int root(int[] p, int i) { while (p[i] != i) { p[i] = p[p[i]]; i = p[i]; } return i; }
}
