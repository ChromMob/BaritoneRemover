package me.chrommob.baritoneremover.checks.impl.movement;

import com.github.retrooper.packetevents.util.Vector3d;
import me.chrommob.baritoneremover.checks.CheckTestSupport;
import me.chrommob.baritoneremover.data.PlayerData;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MovementChecksTest {
    @Test
    public void gridPathFlagsSprintDecouplingAndOmniSprintWithExemptions() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        GridPathA check = CheckTestSupport.getCheck(pd, GridPathA.class);

        // Flat-ground sprint decoupling flags
        sprintDecoupled(pd, clock, 16, false, 0.28, 0.0);
        assertTrue("GridPathA should flag sustained flat-ground sprint decoupling", check.totalFlags() > 0);

        // S-key OmniSprint (PLAYER_INPUT backward while sprinting at 180 deg) flags
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, GridPathA.class);
        pd.updatePlayerInput(false, true, false, false, false, true);
        sprintDecoupled(pd, clock, 16, false, 0.0, -0.28);
        assertTrue("S-key OmniSprint must flag GridPathA", check.totalFlags() > 0);

        // Velocity grace exempts
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, GridPathA.class);
        pd.markVelocity();
        sprintDecoupled(pd, clock, 16, false, 0.28, 0.0);
        assertEquals("Server velocity grace must exempt GridPathA", 0, check.totalFlags());

        // Creative flying exempts
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, GridPathA.class);
        pd.setCreativeFlying(true);
        sprintDecoupled(pd, clock, 16, false, 0.28, 0.0);
        assertEquals("Creative flying must exempt GridPathA", 0, check.totalFlags());

        // Spectator mode exempts
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, GridPathA.class);
        pd.setSpectator(true);
        sprintDecoupled(pd, clock, 16, false, 0.28, 0.0);
        assertEquals("Spectator mode must exempt GridPathA", 0, check.totalFlags());

        // Legit W+D diagonal sprinting (~45 deg) does not flag
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, GridPathA.class);
        sprintDecoupled(pd, clock, 20, true, 0.19, 0.19);
        assertEquals("Diagonal W+D sprinting must not flag GridPathA", 0, check.totalFlags());
    }

    @Test
    public void autoWalkFlagsOscillatingFrozenPitchAndExemptsCircularOrVertical() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        AutoWalkA check = CheckTestSupport.getCheck(pd, AutoWalkA.class);

        double z = 0.0;
        float yaw = 0.0f;
        for (int i = 0; i < 47; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            z += 0.25;
            yaw += (i % 2 == 0) ? 0.6f : -0.55f;
            pd.updateBoth(new Vector3d(0.5, 64.0, z), 15.0f, yaw);
        }
        assertTrue("AutoWalkA should flag oscillating yaw with frozen pitch", check.totalFlags() > 0);

        // Monotonic smooth circular walking with flat pitch does not flag
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, AutoWalkA.class);
        double gcd = CheckTestSupport.vanillaGcd(0.5);
        double x = 0.0;
        z = 0.0;
        yaw = 0.0f;
        for (int i = 0; i < 160; i++) {
            clock.addAndGet(50L);
            yaw += (float) (Math.round(1.5 / gcd) * gcd);
            double rad = Math.toRadians(yaw);
            x += -Math.sin(rad) * 0.22;
            z += Math.cos(rad) * 0.22;
            pd.onFlyingTick(true);
            pd.updateBoth(new Vector3d(x, 64.0, z), 0.0f, yaw);
        }
        assertEquals("Smooth circular walking must not flag AutoWalkA", 0, check.totalFlags());

        // Looking straight down (|pitch| >= 89.5) is exempt
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, AutoWalkA.class);
        z = 0.0;
        yaw = 0.0f;
        for (int i = 0; i < 47; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            z += 0.25;
            yaw += (i % 2 == 0) ? 0.6f : -0.55f;
            pd.updateBoth(new Vector3d(0.5, 64.0, z), 89.7f, yaw);
        }
        assertEquals("Vertical pitch must exempt AutoWalkA", 0, check.totalFlags());
    }

    private static void sprintDecoupled(PlayerData pd, AtomicLong clock, int ticks,
            boolean includeRotationEachTick, double dx, double dz) {
        pd.setSprinting(true);
        double x = 0.5;
        double z = 0.5;
        for (int i = 0; i < ticks; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            x += dx;
            z += dz;
            if (i == 0 || includeRotationEachTick) {
                pd.updateBoth(new Vector3d(x, 64.0, z), 0.0f, 0.0f);
            } else {
                pd.updatePosition(new Vector3d(x, 64.0, z));
            }
        }
    }
}
