package me.chrommob.baritoneremover.checks.impl.movement;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.RotationMath;
import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.PositionData;
import me.chrommob.baritoneremover.data.types.RotationData;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

@CheckData(name = "AutoWalk", identifier = "A", description = "Checks if the player is walking while oscillating yaw with frozen pitch", checkType = CheckType.FLYING)
public class AutoWalkA extends Check {
    private static final int WINDOW_SIZE = 45;
    private static final int RECENT_SCAN_LIMIT = 180;
    private static final int MIN_ACTIVE_YAW_FROZEN_PITCH_TICKS = 38;
    private static final double MIN_ACTIVE_DISTANCE = 8.5;
    private static final int MAX_PITCH_CHANGED_TICKS = 2;
    private static final double MIN_TOTAL_YAW_DELTA = 8.0;
    private static final int MIN_YAW_SIGN_FLIPS = 8;
    private static final double MAX_NET_YAW_RATIO = 0.70;
    private static final int TELEPORT_GRACE_TICKS = 10;
    private static final long FLAG_COOLDOWN_TICKS = 25L;
    private static final int FLAG_VL = 4;

    private long lastFlagTick = -1L;

    public AutoWalkA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public void run() {
        if (playerData.isBedrock() || playerData.isInVehicle() || playerData.isGliding()
                || playerData.isCreativeFlying() || playerData.isSpectator()
                || playerData.isRecentTeleport(TELEPORT_GRACE_TICKS)) {
            return;
        }
        PacketDatas packetDataList = playerData.packetDataList();
        PacketData latest = packetDataList.getLatest(CheckType.FLYING);
        if (latest == null || latest.rotationData() == null || latest.positionData() == null) {
            return;
        }
        if (Math.abs(latest.rotationData().pitch()) >= 89.5f) {
            return;
        }

        List<PacketData> recent = packetDataList.getRecent(RECENT_SCAN_LIMIT);
        if (recent.size() < WINDOW_SIZE) {
            return;
        }

        long tpTick = playerData.lastTeleportTick();
        Deque<MoveSample> window = new ArrayDeque<>(WINDOW_SIZE);
        PositionData lastPos = null;
        RotationData lastRot = null;
        long lastTick = -1L;

        for (int i = 0; i < recent.size(); i++) {
            PacketData p = recent.get(i);
            if (p.positionData() == null) {
                if (p.rotationData() != null) {
                    lastRot = p.rotationData();
                }
                continue;
            }
            RotationData effectiveRot = p.rotationData() != null ? p.rotationData() : lastRot;
            if (lastPos != null && lastRot != null && effectiveRot != null) {
                long tickGap = lastTick >= 0L ? (p.tick() - lastTick) : 1L;
                double dist3d = p.positionData().distance(lastPos.location());
                boolean tpOverlap = tpTick >= 0L && p.tick() >= tpTick && (p.tick() - tpTick) <= TELEPORT_GRACE_TICKS;
                if (tickGap > 4L || tickGap < 0L || dist3d >= 4.0 || tpOverlap) {
                    window.clear();
                } else {
                    double dx = p.positionData().x() - lastPos.x();
                    double dz = p.positionData().z() - lastPos.z();
                    double hdist = Math.hypot(dx, dz);
                    if (hdist >= 0.05) {
                        double signedDyaw = p.rotationData() != null
                                ? RotationMath.signedDeltaYaw(lastRot.yaw(), p.rotationData().yaw())
                                : 0.0;
                        float dPitch = p.rotationData() != null ? p.rotationData().differencePitch(lastRot) : 0.0f;
                        boolean validPitch = Math.abs(effectiveRot.pitch()) < 89.5f;
                        boolean activeYawFrozenPitch = validPitch && dPitch == 0.0f && Math.abs(signedDyaw) > 0.0;
                        boolean pitchChanged = dPitch > 0.0f;
                        if (window.size() >= WINDOW_SIZE) {
                            window.pollFirst();
                        }
                        window.addLast(new MoveSample(hdist, activeYawFrozenPitch, pitchChanged, signedDyaw));
                    }
                }
            }
            lastPos = p.positionData();
            lastRot = effectiveRot;
            lastTick = p.tick();
        }

        if (window.size() < WINDOW_SIZE) {
            return;
        }

        int activeYawFrozenPitchTicks = 0;
        double activeYawFrozenPitchDist = 0.0;
        int pitchChangedTicks = 0;
        double totalYawDelta = 0.0;
        double netYaw = 0.0;
        int yawSignFlips = 0;
        double prevSignedDyaw = 0.0;
        boolean hasPrevSignedDyaw = false;
        for (MoveSample sample : window) {
            if (sample.activeYawFrozenPitch) {
                activeYawFrozenPitchTicks++;
                activeYawFrozenPitchDist += sample.hdist;
                totalYawDelta += Math.abs(sample.signedDyaw);
                netYaw += sample.signedDyaw;
                if (hasPrevSignedDyaw && sample.signedDyaw * prevSignedDyaw < 0.0) {
                    yawSignFlips++;
                }
                prevSignedDyaw = sample.signedDyaw;
                hasPrevSignedDyaw = true;
            }
            if (sample.pitchChanged) {
                pitchChangedTicks++;
            }
        }

        if (activeYawFrozenPitchTicks < MIN_ACTIVE_YAW_FROZEN_PITCH_TICKS
                || activeYawFrozenPitchDist < MIN_ACTIVE_DISTANCE
                || pitchChangedTicks > MAX_PITCH_CHANGED_TICKS
                || totalYawDelta < MIN_TOTAL_YAW_DELTA
                || yawSignFlips < MIN_YAW_SIGN_FLIPS
                || (Math.abs(netYaw) / totalYawDelta) > MAX_NET_YAW_RATIO) {
            return;
        }

        long currentTick = latest.tick();
        synchronized (this) {
            if (lastFlagTick >= 0L && (currentTick - lastFlagTick) < FLAG_COOLDOWN_TICKS) {
                return;
            }
            lastFlagTick = currentTick;
        }

        debug(String.format("activeYawFrozenPitch=%d/%d dist=%.2f dYawSum=%.2f netYaw=%.2f flips=%d pitchChanges=%d",
                activeYawFrozenPitchTicks, WINDOW_SIZE, activeYawFrozenPitchDist, totalYawDelta, netYaw,
                yawSignFlips, pitchChangedTicks));
        increaseVl(FLAG_VL);
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        lastFlagTick = -1L;
    }

    private static final class MoveSample {
        private final double hdist;
        private final boolean activeYawFrozenPitch;
        private final boolean pitchChanged;
        private final double signedDyaw;

        private MoveSample(double hdist, boolean activeYawFrozenPitch, boolean pitchChanged, double signedDyaw) {
            this.hdist = hdist;
            this.activeYawFrozenPitch = activeYawFrozenPitch;
            this.pitchChanged = pitchChanged;
            this.signedDyaw = signedDyaw;
        }
    }
}
