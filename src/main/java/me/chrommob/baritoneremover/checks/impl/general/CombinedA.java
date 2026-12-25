package me.chrommob.baritoneremover.checks.impl.general;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.PlayerData;

@CheckData(name = "Combined", identifier = "A",
        description = "Escalates when multiple independent check families reach high confidence together",
        checkType = CheckType.ANY)
public class CombinedA extends Check {
    private static final int MIN_PER_CHECK_VL = 6;
    private static final int MIN_PER_FAMILY_VL = 8;
    private static final int MIN_DISTINCT_FAMILIES = 2;
    private static final int MIN_ACTIVE_CHECKS_THREE_CHECK_RULE = 3;
    private static final long MIN_COOLDOWN_MILLIS = 10_000L;
    private static final long PERIODIC_ESCALATION_MILLIS = 15_000L;
    private static final int MIN_VL_ESCALATION_DELTA = 3;
    private static final int MAX_STEP_VL = 3;

    private long lastAlertTime = 0L;
    private long lastTriggerMaxOtherFlagTime = 0L;
    private int lastTriggerTotalVl = 0;
    private boolean hasAlerted = false;

    public CombinedA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public void run() {
        int totalOtherVl = 0;
        int rotVl = 0;
        int movVl = 0;
        int intVl = 0;
        int otherVl = 0;
        int activeChecks = 0;
        long newestOtherFlagTime = 0L;

        for (Check check : playerData.checks()) {
            if (check == this || check.isHidden() || !check.isEnabled()) {
                continue;
            }
            int vl = check.currentVl();
            if (vl < MIN_PER_CHECK_VL) {
                continue;
            }
            totalOtherVl += vl;
            activeChecks++;
            long flagTime = check.latestFlagTime();
            if (flagTime > newestOtherFlagTime) {
                newestOtherFlagTime = flagTime;
            }
            int family = familyIndex(check);
            if (family == 0) {
                rotVl += vl;
            } else if (family == 1) {
                movVl += vl;
            } else if (family == 2) {
                intVl += vl;
            } else {
                otherVl += vl;
            }
        }

        int distinctFamilies = (rotVl > 0 ? 1 : 0) + (movVl > 0 ? 1 : 0)
                + (intVl > 0 ? 1 : 0) + (otherVl > 0 ? 1 : 0);
        int strongFamilies = (rotVl >= MIN_PER_FAMILY_VL ? 1 : 0)
                + (movVl >= MIN_PER_FAMILY_VL ? 1 : 0)
                + (intVl >= MIN_PER_FAMILY_VL ? 1 : 0)
                + (otherVl >= MIN_PER_FAMILY_VL ? 1 : 0);
        boolean familyRule = strongFamilies >= MIN_DISTINCT_FAMILIES
                || (distinctFamilies >= MIN_DISTINCT_FAMILIES && activeChecks >= MIN_ACTIVE_CHECKS_THREE_CHECK_RULE);
        int threshold = Math.max(18, punishVl());
        if (!familyRule || totalOtherVl < threshold) {
            return;
        }

        long now = playerData.packetDataList().currentTimeMillis();
        synchronized (this) {
            if (hasAlerted) {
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
            }
            hasAlerted = true;
            lastAlertTime = now;
            lastTriggerMaxOtherFlagTime = newestOtherFlagTime;
            lastTriggerTotalVl = totalOtherVl;
        }

        int step = Math.min(MAX_STEP_VL, Math.max(1, totalOtherVl / 8));
        debug("families=" + distinctFamilies + " strongFamilies=" + strongFamilies
                + " activeChecks=" + activeChecks + " totalOtherVl=" + totalOtherVl);
        increaseVl(step);
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        hasAlerted = false;
        lastAlertTime = 0L;
        lastTriggerMaxOtherFlagTime = 0L;
        lastTriggerTotalVl = 0;
    }

    private static int familyIndex(Check check) {
        Package pkg = check.getClass().getPackage();
        String pkgName = pkg != null ? pkg.getName() : "";
        if (pkgName.endsWith(".rotation")) {
            return 0;
        }
        if (pkgName.endsWith(".movement")) {
            return 1;
        }
        if (pkgName.endsWith(".interaction")) {
            return 2;
        }
        return 3;
    }
}
