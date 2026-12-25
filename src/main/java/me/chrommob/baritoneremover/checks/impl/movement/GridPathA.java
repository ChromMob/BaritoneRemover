package me.chrommob.baritoneremover.checks.impl.movement;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.PositionData;
import me.chrommob.baritoneremover.data.types.RotationData;

import java.util.ArrayList;
import java.util.List;

@CheckData(name = "GridPath", identifier = "A", checkType = CheckType.TICK,
        description = "Checks for flat-ground sprint-direction yaw decoupling (OmniSprint and FreeLook movement desync)")
public class GridPathA extends Check {
    private static final int TELEPORT_GRACE_TICKS = 10;
    private static final int VELOCITY_GRACE_TICKS = 20;
    private static final int MIN_FLAT_GROUND_TICKS = 4;
    private static final int MIN_DECOUPLED_STREAK = 10;
    private static final double MIN_DECOUPLE_ANGLE_DEG = 85.0;
    private static final double MIN_SPRINT_HDIST = 0.23;
    private static final double MAX_SPRINT_HDIST = 0.45;
    private static final double MAX_FLAT_DY = 1.0e-4;
    private static final double MAX_STEADY_YAW_DELTA = 2.0;
    private static final long SPRINT_FLAG_COOLDOWN_TICKS = 40L;
    private static final int FLAG_VL = 4;

    private int lastProcessedIndex = -1;
    private PositionData lastPos = null;
    private RotationData lastRot = null;
    private double lastYawDelta = 0.0;
    private double prevYawDelta = 0.0;
    private long lastTick = -1L;
    private int flatGroundTicks = 0;
    private int decoupledStreak = 0;
    private long lastSprintFlagTick = -999L;

    public GridPathA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public void run() {
        PacketDatas packets = playerData.packetDataList();
        PacketData latest = packets.getLatest();
        if (latest == null) {
            return;
        }

        int oldestIdx = packets.oldestIndex();
        int startIdx;
        int endIdx = latest.index();
        synchronized (this) {
            startIdx = oldestIdx >= 0 ? Math.max(oldestIdx, lastProcessedIndex + 1) : endIdx + 1;
            if (startIdx > endIdx) {
                return;
            }
            lastProcessedIndex = endIdx;
        }

        List<String> pendingFlags = null;
        boolean exempt = playerData.isBedrock() || playerData.isInVehicle() || playerData.isGliding()
                || playerData.isCreativeFlying() || playerData.isSpectator();
        boolean recentTeleport = playerData.isRecentTeleport(TELEPORT_GRACE_TICKS);
        boolean recentVelocity = playerData.isRecentVelocity(VELOCITY_GRACE_TICKS);

        synchronized (this) {
            for (int idx = startIdx; idx <= endIdx; idx++) {
                PacketData pkt = packets.get(idx);
                if (pkt == null) {
                    continue;
                }
                CheckType type = pkt.checkType();
                if (type == CheckType.ROTATION) {
                    if (pkt.rotationData() != null) {
                        prevYawDelta = lastYawDelta;
                        lastYawDelta = lastRot != null ? angleDiff(lastRot.yaw(), pkt.rotationData().yaw()) : 0.0;
                        lastRot = pkt.rotationData();
                    }
                    continue;
                }
                if (type != CheckType.POSITION && type != CheckType.FLYING) {
                    continue;
                }

                PositionData currPos = pkt.positionData();
                if (currPos == null) {
                    continue;
                }
                prevYawDelta = lastYawDelta;
                if (pkt.rotationData() != null) {
                    lastYawDelta = lastRot != null ? angleDiff(lastRot.yaw(), pkt.rotationData().yaw()) : 0.0;
                    lastRot = pkt.rotationData();
                } else {
                    lastYawDelta = 0.0;
                    if (lastRot == null) {
                        PacketData rotPacket = packets.getPrevious(pkt, CheckType.FLYING, CheckType.ROTATION);
                        if (rotPacket != null) {
                            lastRot = rotPacket.rotationData();
                        }
                    }
                }

                if (exempt || recentTeleport || recentVelocity) {
                    resetStreak();
                    lastPos = currPos;
                    lastTick = pkt.tick();
                    continue;
                }

                if (lastPos != null) {
                    long tickGap = lastTick >= 0L ? (pkt.tick() - lastTick) : 1L;
                    double dy = Math.abs(currPos.y() - lastPos.y());
                    double dx = currPos.x() - lastPos.x();
                    double dz = currPos.z() - lastPos.z();
                    double hdist = Math.hypot(dx, dz);

                    if (tickGap != 1L || !pkt.onGround() || dy > MAX_FLAT_DY || hdist >= 4.0) {
                        resetStreak();
                    } else {
                        flatGroundTicks++;
                        if (flatGroundTicks >= MIN_FLAT_GROUND_TICKS
                                && playerData.isSprinting()
                                && !playerData.isSneaking()
                                && hdist >= MIN_SPRINT_HDIST && hdist <= MAX_SPRINT_HDIST
                                && lastYawDelta <= MAX_STEADY_YAW_DELTA
                                && prevYawDelta <= MAX_STEADY_YAW_DELTA
                                && lastRot != null) {
                            double velocityHeading = Math.toDegrees(Math.atan2(-dx, dz));
                            double divergence = angleDiff(velocityHeading, lastRot.yaw());
                            if (divergence >= MIN_DECOUPLE_ANGLE_DEG) {
                                decoupledStreak++;
                                if (decoupledStreak >= MIN_DECOUPLED_STREAK
                                        && (pkt.tick() - lastSprintFlagTick) >= SPRINT_FLAG_COOLDOWN_TICKS) {
                                    lastSprintFlagTick = pkt.tick();
                                    int streak = decoupledStreak;
                                    decoupledStreak = 0;
                                    if (pendingFlags == null) {
                                        pendingFlags = new ArrayList<>(2);
                                    }
                                    pendingFlags.add(String.format("sprintDecoupleStreak=%d div=%.1f hdist=%.3f",
                                            streak, divergence, hdist));
                                }
                            } else {
                                decoupledStreak = 0;
                            }
                        } else {
                            decoupledStreak = 0;
                        }
                    }
                }

                lastPos = currPos;
                lastTick = pkt.tick();
            }
        }

        if (pendingFlags != null) {
            for (int i = 0; i < pendingFlags.size(); i++) {
                debug(pendingFlags.get(i));
                increaseVl(FLAG_VL);
            }
        }
    }

    private void resetStreak() {
        flatGroundTicks = 0;
        decoupledStreak = 0;
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        resetStreak();
        lastProcessedIndex = -1;
        lastPos = null;
        lastRot = null;
        lastYawDelta = 0.0;
        prevYawDelta = 0.0;
        lastTick = -1L;
        lastSprintFlagTick = -999L;
    }

    private static double angleDiff(double a, double b) {
        double diff = Math.abs(a - b) % 360.0;
        return diff > 180.0 ? 360.0 - diff : diff;
    }
}
