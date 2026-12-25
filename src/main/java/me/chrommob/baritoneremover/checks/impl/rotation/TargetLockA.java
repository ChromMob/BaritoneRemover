package me.chrommob.baritoneremover.checks.impl.rotation;

import me.chrommob.baritoneremover.checks.inter.CanonicalMiningTargetCheck;
import me.chrommob.baritoneremover.checks.inter.CanonicalTargeting;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.MiningTargeting;
import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;

@CheckData(name = "TargetLock", identifier = "A", checkType = CheckType.MINING,
        description = "Checks for repeated Baritone-style acquisition of canonical mining targets")
public final class TargetLockA extends CanonicalMiningTargetCheck {
    private static final long SNAP_HISTORY_MILLIS = 500L;

    public TargetLockA(PlayerData playerData) {
        super(playerData, 10, 12, 60_000L, 250L);
    }

    @Override
    protected CanonicalTargeting.Result evaluateResult(PacketDatas packets, PacketData action,
            long maxActionDelayMillis) {
        CanonicalTargeting.Result direct = MiningTargeting.evaluate(packets, action, maxActionDelayMillis);
        if (direct != null && isEvidence(direct)) {
            return direct;
        }
        return MiningTargeting.evaluateSnapLookback(packets, action, maxActionDelayMillis, SNAP_HISTORY_MILLIS);
    }

    @Override
    protected boolean isEvidence(CanonicalTargeting.Result result) {
        return result.isPreciseMiningApproach();
    }
}
