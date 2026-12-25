package me.chrommob.baritoneremover.checks.impl.rotation;

import com.github.retrooper.packetevents.util.Vector3d;
import me.chrommob.baritoneremover.checks.CheckTestSupport;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RotationChecksTest {
    @Test
    public void smoothLookFlagsUnquantizedYawAndPitchAndExemptsHighYawAndSingleSensChange() {
        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        SmoothLookA check = CheckTestSupport.getCheck(pd, SmoothLookA.class);

        // Non-GCD yaw-only smoothLook ramp flags
        float[] nonGcdDeltas = {
                0.43902f, -0.12592f, -1.45153f, 1.17073f, -0.79200f, -2.83574f, 2.92660f,
                5.11865f, 1.35265f, -20.13420f, -2.70971f, -1.03513f, -1.34757f
        };
        float yaw = 269.77502f;
        clock.addAndGet(50L);
        pd.onFlyingTick(true);
        pd.updateRotation(5.0f, yaw);
        for (float d : nonGcdDeltas) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            yaw += d;
            pd.updateRotation(5.0f, yaw);
        }
        assertTrue("SmoothLookA should flag non-GCD yaw-only ramp", check.totalFlags() > 0);

        // High-yaw float32 ULP region is exempted
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, SmoothLookA.class);
        yaw = 50000.0f;
        clock.addAndGet(50L);
        pd.onFlyingTick(true);
        pd.updateRotation(5.0f, yaw);
        for (float d : nonGcdDeltas) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            yaw += d;
            pd.updateRotation(5.0f, yaw);
        }
        assertEquals("High-yaw float32 ULP region must be exempt", 0, check.totalFlags());

        // Single transition between two valid sensitivities (50% -> 80%) does not flag
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, SmoothLookA.class);
        double g1 = CheckTestSupport.vanillaGcd(0.5);
        double g2 = CheckTestSupport.vanillaGcd(0.8);
        float pitch = 0.0f;
        pd.onFlyingTick(true);
        pd.updateRotation(pitch, 0.0f);
        for (int i = 0; i < 8; i++) {
            clock.addAndGet(50L);
            pitch += (float) ((i % 2 == 0 ? 1 : -1) * (2 + i % 3) * g1);
            pd.onFlyingTick(true);
            pd.updateRotation(pitch, 0.0f);
        }
        for (int i = 0; i < 8; i++) {
            clock.addAndGet(50L);
            pitch += (float) ((i % 2 == 0 ? 1 : -1) * (2 + i % 3) * g2);
            pd.onFlyingTick(true);
            pd.updateRotation(pitch, 0.0f);
        }
        assertEquals("Single sensitivity change must not flag SmoothLookA", 0, check.totalFlags());

        // Sustained unquantized pitch curve flags after failing two windows
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, SmoothLookA.class);
        for (int i = 0; i < 60; i++) {
            clock.addAndGet(50L);
            float p = (float) (20.0 * Math.sin(i * 0.13) + 5.0 * Math.cos(i * 0.07));
            pd.onFlyingTick(true);
            pd.updateRotation(p, 0.0f);
        }
        assertTrue("Sustained unquantized pitch curve must flag SmoothLookA", check.totalFlags() > 0);
    }

    @Test
    public void cinematicActivatesOnF8ExpiresAndCannotHideAttackingKillAura() {
        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        assertFalse(pd.isCinematic());

        float yaw = 0.0f;
        float pitch = 0.0f;
        pd.onFlyingTick(true);
        pd.updateRotation(pitch, yaw);
        double[] f8Yaw = {0.02429, 0.07144, 0.16074, 0.29886, 0.48421,
                0.71852, 0.99022, 1.29256, 1.60641, 1.92194};
        double[] f8Pitch = {-0.00375, -0.00928, -0.01556, -0.02582, -0.03780,
                -0.05034, -0.06661, -0.08432, -0.10608, -0.12930};
        for (int i = 0; i < f8Yaw.length; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            yaw += (float) f8Yaw[i];
            pitch += (float) f8Pitch[i];
            pd.updateRotation(pitch, yaw);
        }
        assertTrue("Smooth non-GCD dual-axis sweep should activate cinematic", pd.isCinematic());

        for (int i = 0; i < 65; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.recordTick();
        }
        assertFalse("Cinematic must expire after hold window", pd.isCinematic());

        // Smooth attacking KillAura must never hide behind F8 cinematic mode
        pd.resetChecks();
        SmoothLookA smoothLook = CheckTestSupport.getCheck(pd, SmoothLookA.class);
        for (int i = 0; i < 120; i++) {
            clock.addAndGet(50L);
            float y = (float) (25.0 * Math.sin(i * 0.11));
            float p = (float) (20.0 * Math.sin(i * 0.13) + 5.0 * Math.cos(i * 0.07));
            pd.onFlyingTick(true);
            pd.updateRotation(p, y);
            if (i % 15 == 0) {
                pd.recordAttack(200);
            }
            assertFalse("Attacking KillAura must not activate F8 cinematic", pd.isCinematic());
        }
        assertTrue("Attacking smooth KillAura must flag SmoothLookA", smoothLook.totalFlags() > 0);
    }

    @Test
    public void yawJitterFlagsMicroOscillationAndIgnoresSmoothOrWildTurns() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        YawJitterA check = CheckTestSupport.getCheck(pd, YawJitterA.class);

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

        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, YawJitterA.class);
        yaw = 0.0f;
        for (int i = 0; i < 35; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            yaw += (i % 2 == 0) ? 8.0f : -7.5f;
            pd.updateRotation(0.0f, yaw);
        }
        assertEquals(0, check.totalFlags());

        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, YawJitterA.class);
        yaw = 45.0f;
        for (int i = 0; i < 35; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            yaw += (i % 2 == 0) ? 0.65f : -0.60f;
            pd.updateRotation(0.0f, yaw);
        }
        assertTrue("YawJitterA should flag pure-yaw micro-oscillation burst", check.totalFlags() > 0);
    }

    @Test
    public void pitchNudgeRequiresStrictConsecutiveOneDegreeSteps() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        PitchNudgeA check = CheckTestSupport.getCheck(pd, PitchNudgeA.class);

        float pitch = 16.0f;
        for (int i = 0; i < 7; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(pitch, 0.0f);
            pitch -= 1.0f;
        }
        clock.addAndGet(50L);
        pd.onFlyingTick(true);
        pd.updateRotation(10.0f, 0.0f);
        assertTrue("PitchNudgeA should flag dt==1 1-deg/tick ramp toward [-20, 10]", check.totalFlags() > 0);

        // Non-adjacent dt=2 steps must not stitch into a run
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, PitchNudgeA.class);
        pitch = 16.0f;
        for (int i = 0; i < 7; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.recordTick();
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(pitch, 0.0f);
            pitch -= 1.0f;
        }
        assertEquals(0, check.totalFlags());

        // Irregular human curve does not flag
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, PitchNudgeA.class);
        float[] humanPitches = {20.0f, 19.6f, 18.1f, 16.9f, 14.2f, 13.7f, 11.2f, 9.5f};
        for (float p : humanPitches) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(p, 1.0f);
        }
        assertEquals(0, check.totalFlags());
    }

    @Test
    public void rotationSnapFlagsLargeStepSnapsAndIgnoresSmallFlicks() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        RotationSnapA check = CheckTestSupport.getCheck(pd, RotationSnapA.class);

        float[] smallTargets = {0.0f, 20.0f, 40.0f, 60.0f};
        for (float targetYaw : smallTargets) {
            clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(15.0f, targetYaw - 20.0f);
            clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(15.0f, targetYaw);
            clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(15.0f, targetYaw);
            clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(15.0f, targetYaw);
        }
        assertEquals(0, check.totalFlags());

        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, RotationSnapA.class);
        float[] targets = {0.0f, 45.0f, 90.0f, 135.0f};
        for (float targetYaw : targets) {
            clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(15.0f, targetYaw - 40.0f);
            clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(15.0f, targetYaw - 40.0f);
            clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(15.0f, targetYaw);
            clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(15.0f, targetYaw + 0.2f);
            clock.addAndGet(50L); pd.onFlyingTick(true); pd.updateRotation(15.0f, targetYaw - 0.1f);
        }
        assertTrue("RotationSnapA should flag repeated zero-accel step snaps", check.totalFlags() > 0);
    }

    @Test
    public void timeBetweenFlagsRapidNonInstantTurnsAndIgnoresInstamine() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        TimeBetweenA timeA = CheckTestSupport.getCheck(pd, TimeBetweenA.class);
        TimeBetweenB timeB = CheckTestSupport.getCheck(pd, TimeBetweenB.class);

        // Instamine (<50ms break duration) with rapid 40-deg flicks must not flag TimeBetweenA
        for (int i = 0; i < 8; i++) {
            BlockTargetData grass = BlockTargetData.mining(i, 64, 2, 0, 1, 0, 1.62);
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(15.0f, i * 40.0f);
            pd.startMining(grass);
            clock.addAndGet(25L);
            pd.finishMining(grass);
        }
        assertEquals("Instamine must not flag TimeBetweenA", 0, timeA.totalFlags());

        // Non-instant mining (250ms) -> 1 tick -> 45 deg snap -> MINING flags TimeBetweenA
        pd.resetChecks();
        timeA = CheckTestSupport.getCheck(pd, TimeBetweenA.class);
        timeB = CheckTestSupport.getCheck(pd, TimeBetweenB.class);
        for (int i = 0; i < 5; i++) {
            BlockTargetData block = BlockTargetData.mining(i, 64, 2, 0, 1, 0, 1.62);
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(10.0f, i * 45.0f);
            pd.startMining(block);
            clock.addAndGet(250L);
            pd.onFlyingTick(true);
            pd.finishMining(block);

            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(10.0f, (i + 1) * 45.0f);
            pd.startMining(BlockTargetData.mining(i + 10, 64, 2, 0, 1, 0, 1.62));
        }
        assertTrue("TimeBetweenA should flag rapid non-instant >=35 deg turns", timeA.totalFlags() > 0);

        // Rapid PLACE -> 45 deg snap -> PLACE across >=3 columns flags TimeBetweenB
        for (int i = 0; i < 5; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(20.0f, i * 45.0f);
            pd.blockPlace(BlockTargetData.placement(i, 63, i % 3, i, 64, i % 3, 1.62, 0.5f, 1.0f, 0.5f));
        }
        assertTrue("TimeBetweenB should flag rapid PLACE->PLACE >=35 deg snaps", timeB.totalFlags() > 0);
    }

    @Test
    public void targetLockBAndCFlagCanonicalSnapsAndOscillatingMining() {
        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        TargetLockB lockB = CheckTestSupport.getCheck(pd, TargetLockB.class);

        double px = 0.5;
        double py = 64.0;
        double pz = 0.5;
        // UP-face canonical center lock
        for (int i = 0; i < 8; i++) {
            int tx = 2 + (i % 3);
            int ty = 63;
            int tz = -1 + (i / 3);
            float[] expected = CheckTestSupport.aimAngles(px, py, pz, 1.62, tx + 0.5, ty + 1.0, tz + 0.5);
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

        // Side-face center (1.0, 0.5, 0.5) lock
        pd.resetChecks();
        lockB = CheckTestSupport.getCheck(pd, TargetLockB.class);
        for (int i = 0; i < 8; i++) {
            int tx = 2 + (i % 3);
            int ty = 64;
            int tz = -1 + (i / 3);
            float[] expected = CheckTestSupport.aimAngles(px, py, pz, 1.62, tx + 1.0, ty + 0.5, tz + 0.5);
            clock.addAndGet(150L);
            pd.onFlyingTick(true);
            pd.updateBoth(new Vector3d(px, py, pz), expected[0] + 5.0f, expected[1] + 8.0f);
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(expected[0] + 0.05f, expected[1] + 0.05f);
            pd.blockPlace(BlockTargetData.placement(tx, ty, tz, tx + 1, ty, tz, 1.62, 1.0f, 0.5f, 0.5f));
        }
        assertTrue("TargetLockB should flag side-face center placements", lockB.totalFlags() > 0);

        // TargetLockC: smooth monotonic horizontal sweep mining must NOT flag
        pd.resetChecks();
        TargetLockC lockC = CheckTestSupport.getCheck(pd, TargetLockC.class);
        double gcd = CheckTestSupport.vanillaGcd(0.5);
        float yaw = -30.0f;
        pd.onFlyingTick(true);
        pd.updateBoth(new Vector3d(0.5, 64.0, 0.5), 0.0f, yaw);
        for (int b = 0; b < 10; b++) {
            BlockTargetData target = BlockTargetData.mining(b, 65, 3, 0, 0, -1, 1.62);
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.startMining(target);
            for (int t = 0; t < 16; t++) {
                clock.addAndGet(50L);
                yaw += (float) (Math.round(0.45 / gcd) * gcd);
                pd.onFlyingTick(true);
                pd.updateRotation(0.0f, yaw);
            }
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.finishMining(target);
        }
        assertEquals("Smooth horizontal sweep mining must not flag TargetLockC", 0, lockC.totalFlags());

        // Frozen pitch + oscillating yaw across 4 mined blocks flags TargetLockC
        pd.resetChecks();
        lockC = CheckTestSupport.getCheck(pd, TargetLockC.class);
        for (int b = 0; b < 4; b++) {
            BlockTargetData target = BlockTargetData.mining(10 + b, 65, 10, 0, 0, -1, 1.62);
            clock.addAndGet(100L);
            pd.onFlyingTick(true);
            pd.startMining(target);
            for (int t = 0; t < 10; t++) {
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                pd.updateRotation(8.1f, (t % 2 == 0) ? 0.5f : -0.5f);
            }
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.finishMining(target);
        }
        assertTrue("TargetLockC should flag frozen-pitch oscillating-yaw mining", lockC.totalFlags() > 0);
    }

    @Test
    public void repeatedCFlagsPeriodicRotationDeltasWithInterleavedDigging() {
        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        RepeatedC repC = CheckTestSupport.getCheck(pd, RepeatedC.class);

        float[] dYawCycle = {4.0f, 8.0f, 12.0f, -24.0f};
        float[] dPitchCycle = {1.0f, 2.0f, 3.0f, -6.0f};
        float yaw = 0.0f;
        float pitch = 0.0f;
        for (int i = 0; i < 400; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            int k = i % 4;
            yaw += dYawCycle[k];
            pitch += dPitchCycle[k];
            pd.updateRotation(pitch, yaw);
            if (i % 7 == 0) {
                pd.startMining(BlockTargetData.mining(i, 64, 0, 0, 1, 0, 1.62));
            }
        }
        assertTrue("RepeatedC should flag periodic rotation deltas despite interleaved digging",
                repC.totalFlags() > 0);
    }
}
