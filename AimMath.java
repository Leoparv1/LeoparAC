package com.leopar.ac;

/**
 * Bukkit'ten bagimsiz saf matematik: "hedefe orantili donus" (lerp aura) ve
 * "hedefe tam kilit" (elytra target) imzalarini tespit eder.
 */
public final class AimMath {
    private AimMath() {}

    private static final double TOL_BASE = 0.05;
    private static final double TOL_REL = 0.02;
    public static final int NO_INFO = 0;
    public static final int MATCH = 1;
    public static final int MISMATCH = 2;

    public static double wrap(double d) {
        d %= 360.0;
        if (d >= 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    public static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    public static double yawTo(double dx, double dz) {
        return Math.toDegrees(Math.atan2(dz, dx)) - 90.0;
    }

    public static double pitchTo(double dx, double dy, double dz) {
        return -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
    }

    /** path[k] = hedef merkezi, k tick onceki konum. Aralarda dogrusal interpolasyon yapilir. */
    private static void pointAt(double[][] path, int n, double lag, double[] out) {
        int i = (int) lag;
        double f = lag - i;
        if (i >= n - 1) {
            i = n - 1;
            f = 0;
        }
        out[0] = path[i][0];
        out[1] = path[i][1];
        out[2] = path[i][2];
        if (f > 0) {
            out[0] += (path[i + 1][0] - out[0]) * f;
            out[1] += (path[i + 1][1] - out[1]) * f;
            out[2] += (path[i + 1][2] - out[2]) * f;
        }
    }

    /**
     * Gercek donus (dyaw, dpitch), "beklenen = clamp(hata * factor, +-maxTurn)" ile uyusuyor mu?
     * Istemci gecikmesi bilinmedigi icin hedefin gecmis konumlari (lag) taranir.
     * out: [lag, kalan hata, beklenen yaw, beklenen pitch]
     */
    public static int lerp(double ex, double ey, double ez, float fromYaw, float fromPitch,
                           double dyaw, double dpitch, double[][] path, int n,
                           double factor, double maxTurn, double[] out) {
        double bestR = Double.MAX_VALUE;
        double bestLag = -1, bestY = 0, bestP = 0;
        double[] pt = new double[3];
        for (double lag = 0; lag <= n - 1 + 1.0E-9; lag += 0.1) {
            pointAt(path, n, lag, pt);
            double dx = pt[0] - ex, dy = pt[1] - ey, dz = pt[2] - ez;
            double errY = wrap(yawTo(dx, dz) - fromYaw);
            double errP = pitchTo(dx, dy, dz) - fromPitch;
            double expY = clamp(errY * factor, -maxTurn, maxTurn);
            double expP = clamp(errP * factor, -maxTurn, maxTurn);
            expP = clamp(fromPitch + expP, -90.0, 90.0) - fromPitch;
            double r = Math.hypot(dyaw - expY, dpitch - expP);
            if (r < bestR) {
                bestR = r;
                bestLag = lag;
                bestY = expY;
                bestP = expP;
            }
        }
        out[0] = bestLag;
        out[1] = bestR;
        out[2] = bestY;
        out[3] = bestP;
        double mag = Math.hypot(bestY, bestP);
        if (mag < 1.0) return NO_INFO;
        return bestR <= TOL_BASE + TOL_REL * mag ? MATCH : MISMATCH;
    }

    /**
     * Bakis yonunun, hedefin gecmis konumlarindan herhangi birine olan en kucuk acisi (derece).
     * outLag[0] = o acinin bulundugu lag.
     */
    public static double minLookError(double ex, double ey, double ez, float yaw, float pitch,
                                      double[][] path, int n, double step, double[] outLag) {
        double yr = Math.toRadians(yaw), pr = Math.toRadians(pitch);
        double lx = -Math.cos(pr) * Math.sin(yr), ly = -Math.sin(pr), lz = Math.cos(pr) * Math.cos(yr);
        double best = 180.0;
        double[] pt = new double[3];
        for (double lag = 0; lag <= n - 1 + 1.0E-9; lag += step) {
            pointAt(path, n, lag, pt);
            double dx = pt[0] - ex, dy = pt[1] - ey, dz = pt[2] - ez;
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1.0E-6) continue;
            double c = (lx * dx + ly * dy + lz * dz) / len;
            c = clamp(c, -1.0, 1.0);
            double a = Math.toDegrees(Math.acos(c));
            if (a < best) {
                best = a;
                if (outLag != null) outLag[0] = lag;
            }
        }
        return best;
    }
}
