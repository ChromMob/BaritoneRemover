package me.chrommob.baritoneremover.checks.impl.movement;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.PositionData;
import me.chrommob.baritoneremover.data.types.RotationData;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

@CheckData(name = "GridPath", identifier = "A", checkType = CheckType.TICK,
        description = "Checks for block-center 45-degree quantized path turns and sprint-direction yaw decoupling")
public class GridPathA extends Check {
    private static final int TELEPORT_GRACE_TICKS = 10;
    private static final int TURN_BUFFER_SIZE = 8;
    private static final long TURN_WINDOW_MILLIS = 60_000L;
    private static final int MIN_CENTER_TURNS = 4;
    private static final long TURN_SPACING_TICKS = 6L;
    private static final long TURN_FLAG_COOLDOWN_TICKS = 40L;

    private static final int SPRINT_WINDOW_SIZE = 20;
    private static final long SPRINT_WINDOW_EXPIRY_TICKS = 60L;
    private static final int MIN_DECOUPLED_TICKS = 10;
    private static final double MIN_DECOUPLE_ANGLE_DEG = 55.0;
    private static final long SPRINT_FLAG_COOLDOWN_TICKS = 20L;

    private static final int FLAG_VL = 4;

    private final Deque<MoveStep> moveSteps = new ArrayDeque<>(TURN_BUFFER_SIZE);
    private final Deque<Long> centerTurnTimestamps = new ArrayDeque<>();
    private final Deque<DecoupleSample> sprintSamples = new ArrayDeque<>(SPRINT_WINDOW_SIZE);

    private int lastProcessedIndex = -1;
    private PositionData lastPos = null;
    private RotationData lastRot = null;
    private long lastTick = -1L;
    private long lastTurnTick = -999L;
    private long lastTurnFlagTick = -999L;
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
        boolean exempt = playerData.isBedrock() || playerData.isInVehicle() || playerData.isGliding();
        boolean recentTeleport = playerData.isRecentTeleport(TELEPORT_GRACE_TICKS);

        synchronized (this) {
            for (int idx = startIdx; idx <= endIdx; idx++) {
                PacketData pkt = packets.get(idx);
                if (pkt == null) {
                    continue;
                }
                CheckType type = pkt.checkType();
                if (type == CheckType.ROTATION) {
                    if (pkt.rotationData() != null) {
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
                if (pkt.rotationData() != null) {
                    lastRot = pkt.rotationData();
                } else if (lastRot == null) {
                    PacketData rotPacket = packets.getPrevious(pkt, CheckType.FLYING, CheckType.ROTATION);
                    if (rotPacket != null) {
                        lastRot = rotPacket.rotationData();
                    }
                }

                if (exempt || recentTeleport) {
                    clearMotionWindows();
                    lastPos = currPos;
                    lastTick = pkt.tick();
                    continue;
                }

                if (lastPos != null) {
                    long tickGap = lastTick >= 0L ? (pkt.tick() - lastTick) : 1L;
                    double dist3d = currPos.distance(lastPos.location());
                    if (tickGap > 4L || tickGap < 0L || dist3d >= 4.0) {
                        clearMotionWindows();
                    } else {
                        double dx = currPos.x() - lastPos.x();
                        double dz = currPos.z() - lastPos.z();
                        double hdist = Math.hypot(dx, dz);

                        if (hdist >= 0.08 && hdist <= 1.5) {
                            double velocityHeading = Math.toDegrees(Math.atan2(-dx, dz));

                            // (b) freeLook=true, antiCheatCompatibility=false sprint-direction decoupling
                            if (pkt.onGround() && playerData.isSprinting() && !playerData.isSneaking()
                                    && hdist >= 0.16 && hdist <= 0.65 && lastRot != null) {
                                double divergence = angleDiff(velocityHeading, lastRot.yaw());
                                boolean decoupled = divergence > MIN_DECOUPLE_ANGLE_DEG;
                                sprintSamples.addLast(new DecoupleSample(pkt.tick(), decoupled));
                                while (sprintSamples.size() > SPRINT_WINDOW_SIZE
                                        || (!sprintSamples.isEmpty()
                                                && pkt.tick() - sprintSamples.peekFirst().tick > SPRINT_WINDOW_EXPIRY_TICKS)) {
                                    sprintSamples.pollFirst();
                                }
                                int decoupledCount = 0;
                                for (DecoupleSample sample : sprintSamples) {
                                    if (sample.decoupled) {
                                        decoupledCount++;
                                    }
                                }
                                if (decoupledCount >= MIN_DECOUPLED_TICKS
                                        && (pkt.tick() - lastSprintFlagTick) >= SPRINT_FLAG_COOLDOWN_TICKS) {
                                    lastSprintFlagTick = pkt.tick();
                                    if (pendingFlags == null) {
                                        pendingFlags = new ArrayList<>(2);
                                    }
                                    pendingFlags.add(String.format("sprintDecouple=%d/%d div=%.1f hdist=%.3f",
                                            decoupledCount, sprintSamples.size(), divergence, hdist));
                                }
                            }

                            // (a) block-center aligned 45-degree quantized sharp path turns
                            if (moveSteps.size() >= TURN_BUFFER_SIZE) {
                                moveSteps.pollFirst();
                            }
                            moveSteps.addLast(new MoveStep(pkt.tick(), currPos.x(), currPos.z(), velocityHeading));
                            String turnDebug = detectCenterTurn(pkt.timeStamp(), pkt.tick());
                            if (turnDebug != null) {
                                if (pendingFlags == null) {
                                    pendingFlags = new ArrayList<>(2);
                                }
                                pendingFlags.add(turnDebug);
                            }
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

    private String detectCenterTurn(long nowMs, long currentTick) {
        int n = moveSteps.size();
        if (n < 6) {
            return null;
        }
        MoveStep[] steps = moveSteps.toArray(new MoveStep[n]);
        for (int gap = 1; gap <= 3; gap++) {
            int preIdx = n - 2 - gap - 2;
            if (preIdx < 0) {
                continue;
            }
            MoveStep hb0 = steps[preIdx];
            MoveStep hb1 = steps[preIdx + 1];
            MoveStep ha0 = steps[n - 2];
            MoveStep ha1 = steps[n - 1];
            if (angleDiff(hb0.heading, hb1.heading) > 5.0 || angleDiff(ha0.heading, ha1.heading) > 5.0) {
                continue;
            }
            double turnDelta = angleDiff(hb1.heading, ha0.heading);
            if (turnDelta < 35.0 || mod45Error(ha0.heading) > 3.0 || mod45Error(ha1.heading) > 3.0) {
                continue;
            }
            boolean centerAligned = false;
            for (int k = preIdx + 1; k < n - 1; k++) {
                double cx = Math.abs(steps[k].x - Math.floor(steps[k].x) - 0.5);
                double cz = Math.abs(steps[k].z - Math.floor(steps[k].z) - 0.5);
                if (cx <= 0.10 && cz <= 0.10) {
                    centerAligned = true;
                    break;
                }
            }
            long turnTick = steps[n - 2 - gap].tick;
            if (centerAligned && (turnTick - lastTurnTick) >= TURN_SPACING_TICKS) {
                lastTurnTick = turnTick;
                centerTurnTimestamps.addLast(nowMs);
                while (!centerTurnTimestamps.isEmpty()
                        && (nowMs - centerTurnTimestamps.peekFirst()) > TURN_WINDOW_MILLIS) {
                    centerTurnTimestamps.pollFirst();
                }
                if (centerTurnTimestamps.size() >= MIN_CENTER_TURNS
                        && (currentTick - lastTurnFlagTick) >= TURN_FLAG_COOLDOWN_TICKS) {
                    lastTurnFlagTick = currentTick;
                    return String.format("centerTurns=%d turnDelta=%.1f postHdg=%.1f",
                            centerTurnTimestamps.size(), turnDelta, ha0.heading);
                }
            }
            break;
        }
        return null;
    }

    private void clearMotionWindows() {
        moveSteps.clear();
        sprintSamples.clear();
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        moveSteps.clear();
        centerTurnTimestamps.clear();
        sprintSamples.clear();
        lastProcessedIndex = -1;
        lastPos = null;
        lastRot = null;
        lastTick = -1L;
        lastTurnTick = -999L;
        lastTurnFlagTick = -999L;
        lastSprintFlagTick = -999L;
    }

    private static double angleDiff(double a, double b) {
        double diff = Math.abs(a - b) % 360.0;
        return diff > 180.0 ? 360.0 - diff : diff;
    }

    private static double mod45Error(double angle) {
        double mod = ((angle + 22.5) % 45.0 + 45.0) % 45.0 - 22.5;
        return Math.abs(mod);
    }

    private static final class MoveStep {
        private final long tick;
        private final double x;
        private final double z;
        private final double heading;

        private MoveStep(long tick, double x, double z, double heading) {
            this.tick = tick;
            this.x = x;
            this.z = z;
            this.heading = heading;
        }
    }

    private static final class DecoupleSample {
        private final long tick;
        private final boolean decoupled;

        private DecoupleSample(long tick, boolean decoupled) {
            this.tick = tick;
            this.decoupled = decoupled;
        }
    }
}
