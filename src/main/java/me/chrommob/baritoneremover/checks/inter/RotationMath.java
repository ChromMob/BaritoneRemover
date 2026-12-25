package me.chrommob.baritoneremover.checks.inter;

import me.chrommob.baritoneremover.data.types.PacketData;

import java.util.Arrays;

public final class RotationMath {
    private RotationMath() {
    }

    public static boolean isTickPacket(PacketData packet) {
        if (packet == null) {
            return false;
        }
        CheckType type = packet.checkType();
        return type == CheckType.TICK
                || type == CheckType.POSITION
                || type == CheckType.ROTATION
                || type == CheckType.FLYING;
    }

    public static float signedDeltaYaw(float previousYaw, float currentYaw) {
        float diff = (currentYaw - previousYaw + 180.0f) % 360.0f;
        if (diff < 0.0f) {
            diff += 360.0f;
        }
        return diff - 180.0f;
    }

    public static float absDeltaYaw(float yawA, float yawB) {
        float diff = Math.abs(yawA - yawB) % 360.0f;
        return diff > 180.0f ? 360.0f - diff : diff;
    }

    public static double euclideanGcd(double a, double b) {
        return euclideanGcd(a, b, 0.002);
    }

    public static double euclideanGcd(double a, double b, double tolerance) {
        a = Math.abs(a);
        b = Math.abs(b);
        if (a < 1.0e-4 || b < 1.0e-4) {
            return 0.0;
        }
        double minStop = Math.max(0.003, tolerance * 2.0);
        for (int i = 0; i < 16; i++) {
            if (a < b) {
                double tmp = a;
                a = b;
                b = tmp;
            }
            if (b < minStop) {
                return b;
            }
            double rem = a % b;
            if (rem < tolerance || (b - rem) < tolerance) {
                return b;
            }
            a = b;
            b = rem;
        }
        return Math.min(a, b);
    }

    public static boolean hasValidSensitivityGrid(double[] deltas, int length, double minGrid, double eps) {
        if (deltas == null || length < 3) {
            return true;
        }
        int n = Math.min(length, deltas.length);
        double[] sorted = new double[n];
        for (int i = 0; i < n; i++) {
            sorted[i] = Math.abs(deltas[i]);
        }
        Arrays.sort(sorted);

        double[] anchors = new double[6];
        int anchorCount = 0;
        for (int i = 0; i < 3 && i < n; i++) {
            if (sorted[i] >= minGrid) {
                anchors[anchorCount++] = sorted[i];
            }
        }
        double[] diffs = new double[n - 1];
        int diffCount = 0;
        for (int i = 1; i < n; i++) {
            double diff = sorted[i] - sorted[i - 1];
            if (diff >= minGrid) {
                diffs[diffCount++] = diff;
            }
        }
        if (diffCount > 0) {
            Arrays.sort(diffs, 0, diffCount);
            double lastAdded = -1.0;
            for (int i = 0; i < diffCount && anchorCount < 6; i++) {
                if (lastAdded < 0.0 || Math.abs(diffs[i] - lastAdded) > 1.0e-5) {
                    anchors[anchorCount++] = diffs[i];
                    lastAdded = diffs[i];
                }
            }
        }

        int bestInliers = 0;
        int minRequired = n - 2;
        for (int a = 0; a < anchorCount; a++) {
            double d0 = anchors[a];
            int maxK = Math.min(800, (int) (d0 / minGrid));
            for (int k = 1; k <= maxK; k++) {
                double g0 = d0 / k;
                if (g0 < minGrid) {
                    break;
                }
                int inliers = 0;
                double sumKd = 0.0;
                double sumKk = 0.0;
                for (int i = 0; i < n; i++) {
                    double d = sorted[i];
                    long m = Math.round(d / g0);
                    if (m > 0 && Math.abs(d - m * g0) <= Math.max(eps, m * 2.0e-5)) {
                        inliers++;
                        sumKd += m * d;
                        sumKk += (double) m * (double) m;
                    }
                }
                if (inliers >= minRequired && sumKk > 0.0) {
                    double gRef = sumKd / sumKk;
                    if (gRef >= minGrid) {
                        int refInliers = 0;
                        for (int i = 0; i < n; i++) {
                            double d = sorted[i];
                            long m = Math.round(d / gRef);
                            if (m > 0 && Math.abs(d - m * gRef) <= eps) {
                                refInliers++;
                            }
                        }
                        if (refInliers > bestInliers) {
                            bestInliers = refInliers;
                            if (bestInliers >= n - 1) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return bestInliers >= minRequired;
    }
}
