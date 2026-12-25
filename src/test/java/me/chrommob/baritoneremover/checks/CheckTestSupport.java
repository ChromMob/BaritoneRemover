package me.chrommob.baritoneremover.checks;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.data.PlayerData;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

public final class CheckTestSupport {
    private CheckTestSupport() {
    }

    public static PlayerData newPlayer(AtomicLong clock) {
        return new PlayerData("TestPlayer", new Checks(null), clock::get);
    }

    public static <T extends Check> T getCheck(PlayerData pd, Class<T> cls) {
        for (Check check : pd.checks()) {
            if (cls.isInstance(check)) {
                return cls.cast(check);
            }
        }
        throw new AssertionError("Missing check " + cls.getName());
    }

    public static Map<String, Integer> flagsByCheck(PlayerData pd) {
        Map<String, Integer> flags = new LinkedHashMap<>();
        for (Check check : pd.checks()) {
            if (check.totalFlags() > 0) {
                flags.put(check.name() + check.identifier(), check.totalFlags());
            }
        }
        return flags;
    }

    public static int totalFlags(PlayerData pd) {
        int total = 0;
        for (Check check : pd.checks()) {
            total += check.totalFlags();
        }
        return total;
    }

    public static float[] aimAngles(double px, double py, double pz, double eyeHeight,
            double tx, double ty, double tz) {
        double dx = px - tx;
        double dy = (py + eyeHeight) - ty;
        double dz = pz - tz;
        float yaw = (float) Math.toDegrees(Math.atan2(dx, -dz));
        float pitch = (float) Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        return new float[]{pitch, yaw};
    }

    public static double vanillaGcd(double sensitivity) {
        double f = sensitivity * 0.6 + 0.2;
        return f * f * f * 8.0 * 0.15;
    }
}
