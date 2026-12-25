package me.chrommob.baritoneremover.checks.inter;

import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import me.chrommob.baritoneremover.data.types.PacketData;

import java.util.List;

public abstract class CanonicalTargetLockCheck extends Check {
    private static final int RECENT_SCAN_LIMIT = 32;
    private static final int FLAG_AMOUNT = 5;
    private final long maxActionDelayMillis;
    private final long rotationHistoryMillis;
    private final int requiredDistinctTargets;
    private final DistinctTargetTracker targetTracker;
    private int lastProcessedIndex = -1;

    protected CanonicalTargetLockCheck(PlayerData playerData) {
        this(playerData, 8, 45_000L, 150L, 500L);
    }

    protected CanonicalTargetLockCheck(PlayerData playerData, int requiredDistinctTargets, long targetWindowMillis,
            long maxActionDelayMillis, long rotationHistoryMillis) {
        super(playerData);
        this.requiredDistinctTargets = requiredDistinctTargets;
        this.maxActionDelayMillis = maxActionDelayMillis;
        this.rotationHistoryMillis = rotationHistoryMillis;
        this.targetTracker = new DistinctTargetTracker(targetWindowMillis);
    }

    @Override
    public final synchronized void run() {
        PacketDatas packets = playerData.packetDataList();
        List<PacketData> recent = packets.getRecent(RECENT_SCAN_LIMIT);
        for (int i = 0; i < recent.size(); i++) {
            PacketData action = recent.get(i);
            if (action == null || action.index() <= lastProcessedIndex || action.checkType() != checkType()) {
                continue;
            }
            lastProcessedIndex = action.index();
            processAction(packets, action);
        }
    }

    private void processAction(PacketDatas packets, PacketData action) {
        if (playerData.isBedrock() || playerData.isSpectator() || playerData.isRecentTeleport(10)
                || playerData.isInVehicle() || playerData.isGliding()) {
            return;
        }
        BlockTargetData target = action.blockTargetData();
        if (target == null || (target.placement() && !target.hasValidFace())
                || (!target.includeBlockCenter() && !target.hasValidFace())) {
            return;
        }
        PacketData currentRotation = packets.getPrevious(action, CheckType.ROTATION, CheckType.FLYING);
        PacketData position = packets.getPrevious(action, CheckType.POSITION, CheckType.FLYING);
        if (currentRotation == null || currentRotation.rotationData() == null
                || position == null || position.positionData() == null) {
            if (playerData.isDebug()) {
                debug("candidate rejected: missing rotation or position");
            }
            return;
        }
        long actionDelay = action.timeStamp() - currentRotation.timeStamp();
        if (actionDelay < 0L || actionDelay > maxActionDelayMillis) {
            if (playerData.isDebug()) {
                debug("candidate rejected: actionDelay=" + actionDelay + " maxActionDelay=" + maxActionDelayMillis);
            }
            return;
        }

        CanonicalTargeting.Result result = null;
        CanonicalTargeting.Result diagnostic = null;
        PacketData cursor = currentRotation;
        boolean checkModernSneakEyeHeight = playerData.isSneaking() && target.eyeHeight() > 1.50;
        while (true) {
            PacketData previousRotation = packets.getPrevious(cursor, CheckType.ROTATION, CheckType.FLYING);
            if (previousRotation == null || previousRotation.rotationData() == null
                    || currentRotation.timeStamp() - previousRotation.timeStamp() > rotationHistoryMillis) {
                break;
            }
            CanonicalTargeting.Result candidate = CanonicalTargeting.evaluate(position.positionData(),
                    currentRotation.rotationData(), previousRotation.rotationData(), target);
            if (checkModernSneakEyeHeight) {
                CanonicalTargeting.Result sneakCandidate = CanonicalTargeting.evaluateWithEyeHeight(
                        position.positionData(), 1.27, currentRotation.rotationData(),
                        previousRotation.rotationData(), target);
                if (sneakCandidate != null && (candidate == null
                        || sneakCandidate.currentError() < candidate.currentError())) {
                    candidate = sneakCandidate;
                }
            }
            if (candidate != null && (diagnostic == null || candidate.previousError() > diagnostic.previousError())) {
                diagnostic = candidate;
            }
            if (candidate != null && isEvidence(candidate)
                    && (result == null || candidate.previousError() > result.previousError())) {
                result = candidate;
            }
            cursor = previousRotation;
        }
        if (result == null) {
            if (playerData.isDebug() && diagnostic != null) {
                debug("candidate rejected: error=" + diagnostic.currentError() + " yawError="
                        + diagnostic.currentYawError() + " pitchError=" + diagnostic.currentPitchError()
                        + " previousError=" + diagnostic.previousError() + " actionDelay=" + actionDelay);
            } else if (playerData.isDebug()) {
                debug("candidate rejected: no rotation history within " + rotationHistoryMillis + "ms");
            }
            return;
        }
        int distinctTargets = targetTracker.record(target.key(), action.timeStamp());
        if (distinctTargets == 0) {
            return;
        }
        debug("target evidence: error=" + result.currentError() + " yawError=" + result.currentYawError()
                + " pitchError=" + result.currentPitchError() + " previousError=" + result.previousError()
                + " targets=" + distinctTargets);
        if (distinctTargets < requiredDistinctTargets) {
            return;
        }
        targetTracker.clear();
        increaseVl(FLAG_AMOUNT);
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        targetTracker.clear();
        lastProcessedIndex = -1;
    }

    protected boolean isEvidence(CanonicalTargeting.Result result) {
        return result.isCanonicalSnap();
    }
}
