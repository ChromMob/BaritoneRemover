package me.chrommob.baritoneremover.checks.impl.general;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.PlayerData;

@CheckData(name = "Combined", identifier = "A", description = "Checks for combined violations across multiple check families", checkType = CheckType.ANY)
public class CombinedA extends Check {
    private static final int FAMILY_ROTATION = 1;
    private static final int FAMILY_MOVEMENT = 1 << 1;
    private static final int FAMILY_INTERACTION = 1 << 2;
    private static final int FAMILY_OTHER = 1 << 3;

    private static final int MIN_DISTINCT_FAMILIES = 2;
    private static final int MIN_ACTIVE_CHECKS = 2;
    private static final long MIN_COOLDOWN_MILLIS = 5_000L;
    private static final long PERIODIC_ESCALATION_MILLIS = 10_000L;
    private static final int MIN_VL_ESCALATION_DELTA = 3;
    private static final int MAX_STEP_VL = 5;

    private long lastAlertTime = 0L;
    private long lastTriggerMaxOtherFlagTime = 0L;
    private int lastTriggerTotalVl = 0;

    public CombinedA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public void run() {
        int totalOtherVl = 0;
        int familyMask = 0;
        int activeChecks = 0;
        long newestOtherFlagTime = 0L;

        for (Check check : playerData.checks()) {
            if (check == this || check.isHidden() || !check.isEnabled()) {
                continue;
            }
            int vl = check.currentVl();
            if (vl <= 0) {
                continue;
            }
            totalOtherVl += vl;
            activeChecks++;
            long flagTime = check.latestFlagTime();
            if (flagTime > newestOtherFlagTime) {
                newestOtherFlagTime = flagTime;
            }
            familyMask |= familyBit(check);
        }

        int distinctFamilies = Integer.bitCount(familyMask);
        int threshold = Math.max(12, (punishVl() * 3) / 4);
        if (distinctFamilies < MIN_DISTINCT_FAMILIES
                || activeChecks < MIN_ACTIVE_CHECKS
                || totalOtherVl < threshold) {
            return;
        }

        long now = System.currentTimeMillis();
        synchronized (this) {
            if (newestOtherFlagTime <= lastTriggerMaxOtherFlagTime) {
                return;
            }
            long elapsed = now - lastAlertTime;
            if (elapsed < MIN_COOLDOWN_MILLIS) {
                return;
            }
            boolean meaningfulEscalation = totalOtherVl >= lastTriggerTotalVl + MIN_VL_ESCALATION_DELTA
                    || elapsed >= PERIODIC_ESCALATION_MILLIS;
            if (!meaningfulEscalation) {
                return;
            }
            lastAlertTime = now;
            lastTriggerMaxOtherFlagTime = newestOtherFlagTime;
            lastTriggerTotalVl = totalOtherVl;
        }

        int step = Math.min(MAX_STEP_VL, Math.max(2, totalOtherVl / 5));
        debug("families=" + distinctFamilies + " activeChecks=" + activeChecks + " totalOtherVl=" + totalOtherVl);
        increaseVl(step);
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        lastAlertTime = 0L;
        lastTriggerMaxOtherFlagTime = 0L;
        lastTriggerTotalVl = 0;
    }

    private static int familyBit(Check check) {
        Package pkg = check.getClass().getPackage();
        String pkgName = pkg != null ? pkg.getName() : "";
        if (pkgName.endsWith(".rotation")) {
            return FAMILY_ROTATION;
        }
        if (pkgName.endsWith(".movement")) {
            return FAMILY_MOVEMENT;
        }
        if (pkgName.endsWith(".interaction")) {
            return FAMILY_INTERACTION;
        }
        return FAMILY_OTHER;
    }
}
