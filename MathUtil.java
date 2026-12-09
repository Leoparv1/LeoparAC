package com.leopar.ac;

import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.Collection;

public final class MathUtil {
    private MathUtil() {}

    /** Minecraft'in fare hassasiyetinden gelen olasi rotasyon adimlari (derece). */
    private static final double[] STEPS;

    static {
        double[] st = new double[201 * 3];
        int i = 0;
        for (int k = 0; k <= 200; k++) {
            double s = k / 200.0;
            double f = s * 0.6 + 0.2;
            double g = f * f * f * 8.0 * 0.15;
            st[i++] = g;
            st[i++] = g / 2.0;
            st[i++] = g / 4.0;
        }
        STEPS = st;
    }

    public static double normYaw(double d) {
        d %= 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    public static double mean(Collection<Double> c) {
        if (c.isEmpty()) return 0;
        double s = 0;
        for (double v : c) s += v;
        return s / c.size();
    }

    public static double std(Collection<Double> c) {
        if (c.size() < 2) return 0;
        double m = mean(c);
        double s = 0;
        for (double v : c) s += (v - m) * (v - m);
        return Math.sqrt(s / c.size());
    }

    public static double max(Collection<Double> c) {
        double m = -Double.MAX_VALUE;
        for (double v : c) m = Math.max(m, v);
        return m;
    }

    /** Bukkit Location.getDirection() ile ayni formul. */
    public static Vector dir(float yaw, float pitch) {
        double yr = Math.toRadians(yaw);
        double pr = Math.toRadians(pitch);
        double xz = Math.cos(pr);
        return new Vector(-xz * Math.sin(yr), -Math.sin(pr), xz * Math.cos(yr));
    }

    /** Iki vektor arasi aci (derece). */
    public static double angle(Vector a, Vector b) {
        double la = a.length();
        double lb = b.length();
        if (la < 1.0E-6 || lb < 1.0E-6) return 180.0;
        double c = a.dot(b) / (la * lb);
        c = Math.max(-1.0, Math.min(1.0, c));
        return Math.toDegrees(Math.acos(c));
    }

    public static Vector closestPoint(Vector p, BoundingBox b) {
        return new Vector(
                Math.max(b.getMinX(), Math.min(p.getX(), b.getMaxX())),
                Math.max(b.getMinY(), Math.min(p.getY(), b.getMaxY())),
                Math.max(b.getMinZ(), Math.min(p.getZ(), b.getMaxZ())));
    }

    public static double distToBox(Vector p, BoundingBox b) {
        return p.distance(closestPoint(p, b));
    }

    /**
     * Orneklerin (mutlak pitch deltalari) hangi orani gercek bir fare hassasiyetinin
     * tam katlari olarak aciklanabiliyor. Gercek istemci ~1.0 verir, rastgele/sahte rotasyon dusuk verir.
     */
    public static double bestSensitivityFit(Collection<Double> samples, double tol) {
        int n = samples.size();
        if (n == 0) return 1.0;
        double best = 0;
        for (double g : STEPS) {
            int ok = 0;
            for (double d : samples) {
                double m = d % g;
                double e = Math.min(m, g - m);
                if (e <= tol) ok++;
            }
            best = Math.max(best, ok / (double) n);
            if (best >= 0.999) break;
        }
        return best;
    }

    /**
     * Ardisik yaw deltalari sabit hiz/sabit ivme (aritmetik dizi) mi? Insan faresi bunu yapamaz.
     */
    public static boolean isMechanicalRotation(Collection<Double> c) {
        double[] a = new double[c.size()];
        int i = 0;
        for (double v : c) a[i++] = v;
        if (a.length < 8) return false;
        double sign = Math.signum(a[0]);
        for (double v : a) {
            if (Math.signum(v) != sign) return false;
            double av = Math.abs(v);
            if (av < 1.0 || av > 40.0) return false;
        }
        for (int k = 2; k < a.length; k++) {
            double second = (a[k] - a[k - 1]) - (a[k - 1] - a[k - 2]);
            if (Math.abs(second) > 0.02) return false;
        }
        return true;
    }
}
