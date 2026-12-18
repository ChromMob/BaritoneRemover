package me.chrommob.baritoneremover.checks.inter;

import me.chrommob.baritoneremover.data.types.PacketData;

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
        a = Math.abs(a);
        b = Math.abs(b);
        if (a < 1.0e-4 || b < 1.0e-4) {
            return 0.0;
        }
        for (int i = 0; i < 16; i++) {
            if (a < b) {
                double tmp = a;
                a = b;
                b = tmp;
            }
            if (b < 0.005) {
                return b;
            }
            double rem = a % b;
            if (rem < 0.002 || (b - rem) < 0.002) {
                return b;
            }
            a = b;
            b = rem;
        }
        return Math.min(a, b);
    }
}
