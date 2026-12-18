package me.chrommob.baritoneremover.checks;

import com.github.retrooper.packetevents.util.Vector3d;
import me.chrommob.baritoneremover.checks.impl.general.CombinedA;
import me.chrommob.baritoneremover.checks.impl.interaction.AutoToolA;
import me.chrommob.baritoneremover.checks.impl.interaction.PlacementCursorA;
import me.chrommob.baritoneremover.checks.impl.movement.AutoWalkA;
import me.chrommob.baritoneremover.checks.impl.movement.GridPathA;
import me.chrommob.baritoneremover.checks.impl.movement.RepeatedB;
import me.chrommob.baritoneremover.checks.impl.movement.RepeatedD;
import me.chrommob.baritoneremover.checks.impl.rotation.Cinematic;
import me.chrommob.baritoneremover.checks.impl.rotation.FreeLookSnapA;
import me.chrommob.baritoneremover.checks.impl.rotation.PitchNudgeA;
import me.chrommob.baritoneremover.checks.impl.rotation.RepeatedA;
import me.chrommob.baritoneremover.checks.impl.rotation.RepeatedC;
import me.chrommob.baritoneremover.checks.impl.rotation.RotationSnapA;
import me.chrommob.baritoneremover.checks.impl.rotation.SmoothLookA;
import me.chrommob.baritoneremover.checks.impl.rotation.TargetLockA;
import me.chrommob.baritoneremover.checks.impl.rotation.TargetLockB;
import me.chrommob.baritoneremover.checks.impl.rotation.TargetLockC;
import me.chrommob.baritoneremover.checks.impl.rotation.TargetLockD;
import me.chrommob.baritoneremover.checks.impl.rotation.TimeBetweenA;
import me.chrommob.baritoneremover.checks.impl.rotation.TimeBetweenB;
import me.chrommob.baritoneremover.checks.impl.rotation.YawJitterA;
import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.PlayerDataAndCheckCoreTest;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class IndividualChecksTest {
    private static PlayerData newBot(AtomicLong clock) throws Exception {
        PlayerData pd = new PlayerData("TestBot", new Checks(null));
        PlayerDataAndCheckCoreTest.injectClock(pd.packetDataList(), clock::get);
        return pd;
    }

    private static <T extends Check> T getCheck(PlayerData pd, Class<T> cls) {
        for (Check c : pd.checks()) {
            if (cls.isInstance(c)) {
                return cls.cast(c);
            }
        }
        throw new AssertionError("Missing check " + cls.getName());
    }

    private static float[] aimAngles(double px, double py, double pz, double eyeHeight, double tx, double ty, double tz) {
        double dx = px - tx;
        double dy = (py + eyeHeight) - ty;
        double dz = pz - tz;
        float yaw = (float) Math.toDegrees(Math.atan2(dx, -dz));
        float pitch = (float) Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
        return new float[]{pitch, yaw};
    }

    @Test
    public void yawJitterAFlagsOscillationAndExemptsHumanAndCinematic() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        YawJitterA check = getCheck(pd, YawJitterA.class);

        // Smooth human dual-axis movement does not flag
        float yaw = 0.0f;
        float pitch = 10.0f;
        for (int i = 0; i < 40; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            yaw += 0.35f;
            pitch += 0.14f;
            pd.updateRotation(pitch, yaw);
        }
        assertEquals(0, check.totalFlags());

        // Baritone-like alternating yaw jitter with frozen pitch flags
        pd.resetChecks();
        check = getCheck(pd, YawJitterA.class);
        yaw = 45.0f;
        for (int i = 0; i < 35; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            yaw += (i % 2 == 0) ? 0.65f : -0.60f;
            pd.updateRotation(0.0f, yaw);
        }
        assertTrue("YawJitterA should flag pure-yaw negative-AC1 jitter", check.totalFlags() > 0);
    }

    @Test
    public void pitchNudgeAFlagsConstantOneDegreeRamp() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        PitchNudgeA check = getCheck(pd, PitchNudgeA.class);

        float pitch = 16.0f;
        for (int i = 0; i < 7; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(pitch, 0.0f);
            pitch -= 1.0f; // 16 -> 15 -> 14 -> 13 -> 12 -> 11 -> 10 (5 steps > 10.0, then stops)
        }
        clock.addAndGet(50L);
        pd.onFlyingTick(true);
        pd.updateRotation(10.0f, 0.0f); // breaks run so finalizeRun executes
        assertTrue("PitchNudgeA should flag 1-deg/tick ramp toward [-20, 10]", check.totalFlags() > 0);

        // Human irregular curve does not flag
        pd.resetChecks();
        check = getCheck(pd, PitchNudgeA.class);
        float[] humanPitches = {20.0f, 19.6f, 18.1f, 16.9f, 14.2f, 13.7f, 11.2f, 9.5f};
        for (float p : humanPitches) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(p, 1.0f);
        }
        assertEquals(0, check.totalFlags());
    }

    @Test
    public void rotationSnapAFlagsMultiDirectionSnapsWithDeadPitch() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        RotationSnapA check = getCheck(pd, RotationSnapA.class);

        float[] targets = {0.0f, 45.0f, 90.0f, 135.0f};
        for (float targetYaw : targets) {
            // Small pre-turn < 5 deg
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(15.0f, targetYaw - 30.0f);
            // Snap >= 10 deg
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(15.0f, targetYaw);
            // 2 dead-pitch ticks
            for (int t = 0; t < 2; t++) {
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                pd.updateRotation(15.0f, targetYaw + 0.2f);
            }
        }
        assertTrue("RotationSnapA should flag repeated 1-tick snaps + dead pitch", check.totalFlags() > 0);
    }

    @Test
    public void freeLookSnapAFlagsSilentExcursionAndReturn() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        FreeLookSnapA check = getCheck(pd, FreeLookSnapA.class);

        for (int rep = 0; rep < 2; rep++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(10.0f, 0.0f);
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(22.0f, 35.0f); // snap out >= 5 deg
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(10.2f, 0.3f); // snap back within 1.5 deg
            for (int pad = 0; pad < 4; pad++) {
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                pd.updateRotation(10.2f, 0.3f);
            }
        }
        assertTrue("FreeLookSnapA should flag A->B->A' snaps", check.totalFlags() > 0);
    }

    @Test
    public void smoothLookAFlagsBothPitchSnapYawRampAndNonGcdYaw() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        SmoothLookA check = getCheck(pd, SmoothLookA.class);

        // Sub-detector 1: pitch-snap + yaw-ramp (needs initial rotation + 5 delta samples)
        float yaw = 0.0f;
        float pitch = 0.0f;
        clock.addAndGet(50L);
        pd.onFlyingTick(true);
        pd.updateRotation(pitch, yaw);
        for (int ev = 0; ev < 2; ev++) {
            clock.addAndGet(50L); pd.onFlyingTick(true); yaw += 2.0f; pd.updateRotation(pitch, yaw);
            clock.addAndGet(50L); pd.onFlyingTick(true); yaw += 2.0f; pd.updateRotation(pitch, yaw);
            clock.addAndGet(50L); pd.onFlyingTick(true); yaw += 2.0f; pitch += 6.0f; pd.updateRotation(pitch, yaw);
            clock.addAndGet(50L); pd.onFlyingTick(true); yaw += 2.0f; pd.updateRotation(pitch, yaw);
            clock.addAndGet(50L); pd.onFlyingTick(true); yaw += 2.0f; pd.updateRotation(pitch, yaw);
            for (int pad = 0; pad < 5; pad++) {
                clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(pitch, yaw);
            }
        }
        assertTrue("SmoothLookA should flag pitch-snap + yaw-ramp", check.totalFlags() > 0);

        // Sub-detector 2: non-GCD yaw-only smoothing
        pd.resetChecks();
        check = getCheck(pd, SmoothLookA.class);
        yaw = 0.0f;
        double step = 3.5;
        for (int i = 0; i < 16; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            yaw += (float) step;
            pd.updateRotation(5.0f, yaw);
            step *= 0.813; // irrational multiplier produces non-GCD deltas
        }
        assertTrue("SmoothLookA should flag non-GCD yaw-only ramp", check.totalFlags() > 0);
    }

    @Test
    public void placementCursorAFlagsSideQuarterAndBuilderGrid() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        PlacementCursorA check = getCheck(pd, PlacementCursorA.class);

        // MovementHelper side-face cursorY=0.25 pattern across >=3 columns
        for (int i = 0; i < 6; i++) {
            clock.addAndGet(150L);
            pd.onFlyingTick(true);
            pd.blockPlace(BlockTargetData.placement(i, 64, 0, i + 1, 64, 0, 1.62, 1.0f, 0.25f, 0.5f));
        }
        assertTrue("PlacementCursorA should flag MovementHelper cursorY=0.25 side placements",
                check.totalFlags() > 0);

        // BuilderProcess UP-face grid + sneaking across >=3 columns and >=4 distinct cursors
        pd.resetChecks();
        check = getCheck(pd, PlacementCursorA.class);
        pd.setSneaking(true);
        float[][] builderCursors = {
                {0.50f, 1.0f, 0.50f}, {0.51f, 1.0f, 0.49f}, {0.10f, 1.0f, 0.50f},
                {0.90f, 1.0f, 0.50f}, {0.50f, 1.0f, 0.10f}, {0.50f, 1.0f, 0.90f}
        };
        for (int i = 0; i < 10; i++) {
            clock.addAndGet(150L);
            pd.onFlyingTick(true);
            float[] c = builderCursors[i % builderCursors.length];
            pd.blockPlace(BlockTargetData.placement(i, 63, i % 3, i, 64, i % 3, 1.27, c[0], c[1], c[2]));
        }
        assertTrue("PlacementCursorA should flag BuilderProcess grid/center + sneak cluster",
                check.totalFlags() > 0);

        // Human irregular bridge cursors do not flag
        pd.resetChecks();
        check = getCheck(pd, PlacementCursorA.class);
        for (int i = 0; i < 12; i++) {
            clock.addAndGet(200L);
            pd.onFlyingTick(true);
            float cx = 0.17f + (i * 0.061f) % 0.65f;
            float cz = 0.23f + (i * 0.073f) % 0.62f;
            pd.blockPlace(BlockTargetData.placement(i, 63, 0, i, 64, 0, 1.62, cx, 1.0f, cz));
        }
        assertEquals(0, check.totalFlags());
    }

    @Test
    public void autoToolAFlagsInstantSlotToDigSwaps() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        AutoToolA check = getCheck(pd, AutoToolA.class);

        for (int i = 0; i < 5; i++) {
            clock.addAndGet(200L);
            pd.onFlyingTick(true);
            pd.updateHotbarSlot(i % 3 == 0 ? 2 : 0);
            clock.addAndGet(5L);
            pd.startMining(BlockTargetData.mining(i, 64, 5, 0, 1, 0, 1.62));
        }
        assertTrue("AutoToolA should flag 0-tick slot->dig swaps", check.totalFlags() > 0);

        // Human slow swaps (> 100ms / multiple ticks) do not flag
        pd.resetChecks();
        check = getCheck(pd, AutoToolA.class);
        for (int i = 0; i < 5; i++) {
            clock.addAndGet(200L);
            pd.onFlyingTick(true);
            pd.updateHotbarSlot(i % 2 == 0 ? 2 : 0);
            for (int t = 0; t < 4; t++) {
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                pd.recordTick();
            }
            pd.startMining(BlockTargetData.mining(i, 64, 5, 0, 1, 0, 1.62));
        }
        assertEquals(0, check.totalFlags());
    }

    @Test
    public void gridPathAFlagsSprintDecouplingAndCenterAlignedTurns() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        GridPathA check = getCheck(pd, GridPathA.class);

        // (a) Sprint-direction decoupling (freeLook=T, antiCheat=F): moving +X while yaw=0 (+Z)
        pd.setSprinting(true);
        double x = 0.5;
        for (int i = 0; i < 14; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            x += 0.28;
            if (i == 0) {
                pd.updateBoth(new Vector3d(x, 64.0, 0.5), 0.0f, 0.0f);
            } else {
                pd.updatePosition(new Vector3d(x, 64.0, 0.5));
            }
        }
        assertTrue("GridPathA should flag ground sprint-direction decoupling", check.totalFlags() > 0);

        // (b) Block-center 45-degree quantized sharp path turns (8 steps per segment >= TURN_SPACING_TICKS=6)
        pd.resetChecks();
        check = getCheck(pd, GridPathA.class);
        double px = 0.5;
        double pz = 0.5;
        clock.addAndGet(50L);
        pd.onFlyingTick(true);
        pd.updatePosition(new Vector3d(px, 64.0, pz));
        double[][] dirs = {{0.0, 0.25}, {0.25, 0.0}, {0.0, -0.25}, {-0.25, 0.0}, {0.25, 0.25}};
        for (int seg = 0; seg < dirs.length; seg++) {
            for (int t = 0; t < 8; t++) {
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                px += dirs[seg][0];
                pz += dirs[seg][1];
                pd.updatePosition(new Vector3d(px, 64.0, pz));
            }
        }
        assertTrue("GridPathA should flag 45-deg block-center quantized turns", check.totalFlags() > 0);
    }

    @Test
    public void autoWalkAFlagsActiveYawSteeringWithFrozenPitch() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        AutoWalkA check = getCheck(pd, AutoWalkA.class);

        double z = 0.0;
        float yaw = 0.0f;
        for (int i = 0; i < 47; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            z += 0.25;
            yaw += 0.5f;
            pd.updateBoth(new Vector3d(0.5, 64.0, z), 15.0f, yaw);
        }
        assertTrue("AutoWalkA should flag active yaw + frozen pitch walking", check.totalFlags() > 0);

        // Exempt when looking straight down |pitch| >= 89.5
        pd.resetChecks();
        check = getCheck(pd, AutoWalkA.class);
        z = 0.0;
        yaw = 0.0f;
        for (int i = 0; i < 47; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            z += 0.25;
            yaw += 0.5f;
            pd.updateBoth(new Vector3d(0.5, 64.0, z), 89.7f, yaw);
        }
        assertEquals(0, check.totalFlags());
    }

    @Test
    public void timeBetweenAAndBFlagFastLargeRotationsBetweenActions() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        TimeBetweenA timeA = getCheck(pd, TimeBetweenA.class);
        TimeBetweenB timeB = getCheck(pd, TimeBetweenB.class);

        // TimeBetweenA: MINED -> 1 tick -> 40 deg snap -> MINING
        for (int i = 0; i < 3; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(10.0f, i * 40.0f);
            pd.finishMining(BlockTargetData.mining(i, 64, 2, 0, 1, 0, 1.62));

            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(10.0f, (i + 1) * 40.0f);
            pd.startMining(BlockTargetData.mining(i + 1, 64, 2, 0, 1, 0, 1.62));
        }
        assertTrue("TimeBetweenA should flag rapid MINED->MINING snaps", timeA.totalFlags() > 0);

        // TimeBetweenB: PLACE -> 1 tick -> 45 deg snap -> PLACE
        for (int i = 0; i < 3; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(20.0f, i * 45.0f);
            pd.blockPlace(BlockTargetData.placement(i, 63, 3, i, 64, 3, 1.62, 0.5f, 1.0f, 0.5f));
        }
        assertTrue("TimeBetweenB should flag rapid PLACE->PLACE snaps", timeB.totalFlags() > 0);
    }

    @Test
    public void targetLockBAndCFlagCanonicalPlaceSnapsAndSustainedMiningLock() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        TargetLockB lockB = getCheck(pd, TargetLockB.class);
        TargetLockC lockC = getCheck(pd, TargetLockC.class);

        // TargetLockB: 8 distinct UP-face placements within 5.25m snapping from >=5 deg away to exact (x+0.5, 64.0, z+0.5)
        double px = 0.5;
        double py = 64.0;
        double pz = 0.5;
        for (int i = 0; i < 8; i++) {
            int tx = 2 + (i % 3);
            int ty = 63;
            int tz = -1 + (i / 3);
            float[] expected = aimAngles(px, py, pz, 1.62, tx + 0.5, ty + 1.0, tz + 0.5);
            clock.addAndGet(200L);
            pd.onFlyingTick(true);
            pd.updateBoth(new Vector3d(px, py, pz), expected[0] + 6.0f, expected[1] + 8.0f);
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(expected[0] + 0.05f, expected[1] + 0.1f);
            clock.addAndGet(20L);
            pd.blockPlace(BlockTargetData.placement(tx, ty, tz, tx, ty + 1, tz, 1.62, 0.5f, 1.0f, 0.5f));
        }
        assertTrue("TargetLockB should flag canonical UP-face placements", lockB.totalFlags() > 0);

        // TargetLockC: 4 distinct mined blocks with frozen pitch (arbitrary 8.1 deg) & yaw jitter
        for (int b = 0; b < 4; b++) {
            clock.addAndGet(100L);
            pd.onFlyingTick(true);
            pd.startMining(BlockTargetData.mining(10 + b, 65, 10, 0, 0, -1, 1.62));
            for (int t = 0; t < 8; t++) {
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                pd.updateRotation(8.1f, (t % 2 == 0) ? 0.5f : -0.5f);
            }
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.finishMining(BlockTargetData.mining(10 + b, 65, 10, 0, 0, -1, 1.62));
        }
        assertTrue("TargetLockC should flag sustained frozen-pitch mining with yaw jitter",
                lockC.totalFlags() > 0);
    }

    @Test
    public void targetLockAAndDFireThroughPlayerDataPipeline() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        TargetLockA lockA = getCheck(pd, TargetLockA.class);
        TargetLockD lockD = getCheck(pd, TargetLockD.class);

        double px = 0.2;
        double py = 64.0;
        double pz = 0.2;
        pd.onFlyingTick(true);
        pd.updatePosition(new Vector3d(px, py, pz));

        for (int i = 0; i < 24; i++) {
            BlockTargetData target = BlockTargetData.mining(2 + i / 12, 63 + i % 4, i / 4 % 3, 0, 1, 0, 1.62);
            float[] exp = aimAngles(px, py, pz, 1.62, target.x() + 0.5, target.y() + 0.5, target.z() + 0.5);
            clock.addAndGet(500L);
            pd.onFlyingTick(true);
            if (i < 12) {
                pd.updateRotation(exp[0] + 4.0f, exp[1] + 5.0f);
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                pd.updateRotation(exp[0] + 0.05f, exp[1] + 0.7f);
            } else {
                pd.updateRotation(exp[0] + 0.04f, exp[1] + 0.5f);
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                pd.updateRotation(exp[0] + 0.05f, exp[1] + 0.7f);
            }
            clock.addAndGet(50L);
            pd.startMining(target);
        }
        assertTrue("TargetLockA should flag precise approach snaps", lockA.totalFlags() > 0);
        assertTrue("TargetLockD should flag precise held mining aim", lockD.totalFlags() > 0);
    }

    @Test
    public void combinedARequiresMultipleFamiliesAndDoesNotFlood() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        CombinedA combined = getCheck(pd, CombinedA.class);
        YawJitterA rot = getCheck(pd, YawJitterA.class);
        AutoWalkA move = getCheck(pd, AutoWalkA.class);

        // Single family VL=18 must NOT trigger CombinedA
        rot.increaseVl(18);
        pd.onFlyingTick(true);
        pd.recordTick();
        assertEquals(0, combined.totalFlags());

        // Add second family VL -> total 16 across 2 families (>= 15 threshold) -> triggers once
        rot.resetState();
        rot.increaseVl(8);
        move.increaseVl(8);
        pd.onFlyingTick(true);
        pd.recordTick();
        assertEquals(1, combined.totalFlags());

        // Immediate follow-up packets within 5s cooldown must NOT flood CombinedA
        for (int i = 0; i < 20; i++) {
            pd.onFlyingTick(true);
            pd.recordTick();
        }
        assertEquals(1, combined.totalFlags());
    }

    @Test
    public void repeatedABCDFlagSyntheticPeriodicSequences() throws Exception {
        AtomicLong clock = new AtomicLong(1000L);
        PlayerData pd = newBot(clock);
        RepeatedA repA = getCheck(pd, RepeatedA.class);
        RepeatedB repB = getCheck(pd, RepeatedB.class);
        RepeatedC repC = getCheck(pd, RepeatedC.class);
        RepeatedD repD = getCheck(pd, RepeatedD.class);
        assertNotNull(repA);
        assertNotNull(repB);
        assertNotNull(repC);
        assertNotNull(repD);

        // RepeatedA (exact positions/rotations) & RepeatedB (exact positions): cycle of 4 states across 300 packets
        double[][] posCycle = {{0.5, 64.0, 0.5}, {1.2, 64.1, 0.9}, {1.8, 64.2, 1.4}, {1.1, 64.05, 1.0}};
        float[][] rotCycle = {{5.0f, 10.0f}, {12.0f, 25.0f}, {19.0f, 45.0f}, {11.0f, 20.0f}};
        for (int i = 0; i < 300; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            double[] p = posCycle[i % 4];
            float[] r = rotCycle[i % 4];
            pd.updateBoth(new Vector3d(p[0], p[1], p[2]), r[0], r[1]);
        }
        assertTrue("RepeatedA should flag repeating 4-state rotation cycle", repA.totalFlags() > 0);
        assertTrue("RepeatedB should flag repeating 4-state position cycle", repB.totalFlags() > 0);

        // RepeatedC (repeating rotation delta cycle) & RepeatedD (repeating movement delta cycle)
        pd.resetChecks();
        repC = getCheck(pd, RepeatedC.class);
        repD = getCheck(pd, RepeatedD.class);
        double[] dxCycle = {0.125, 0.25, 0.1875, 0.3125};
        double[] dyCycle = {0.015625, 0.03125, 0.015625, 0.03125};
        double[] dzCycle = {0.0625, 0.125, 0.09375, 0.1875};
        float[] dYawCycle = {4.0f, 8.0f, 12.0f, -24.0f};
        float[] dPitchCycle = {1.0f, 2.0f, 3.0f, -6.0f};
        double x = 0.0, y = 64.0, z = 0.0;
        float yaw = 0.0f, pitch = 0.0f;
        for (int i = 0; i < 300; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            int k = i % 4;
            x += dxCycle[k];
            y += dyCycle[k];
            z += dzCycle[k];
            yaw += dYawCycle[k];
            pitch += dPitchCycle[k];
            pd.updateBoth(new Vector3d(x, y, z), pitch, yaw);
        }
        assertTrue("RepeatedC should flag repeating rotation-delta cycle", repC.totalFlags() > 0);
        assertTrue("RepeatedD should flag repeating movement-delta cycle", repD.totalFlags() > 0);

        // Sanity check Cinematic never records flags
        Cinematic cin = getCheck(pd, Cinematic.class);
        assertFalse(cin.totalFlags() > 0);
    }
}
