package me.chrommob.baritoneremover.data;

import me.chrommob.baritoneremover.checks.impl.rotation.Cinematic;
import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.data.types.PacketData;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PlayerDataTest {
    @CheckData(name = "TestCheck", identifier = "A", checkType = CheckType.TICK,
            description = "Synthetic test check")
    private static final class DummyCheck extends Check {
        private DummyCheck(PlayerData playerData) {
            super(playerData);
        }

        @Override
        public void run() {
        }
    }

    @Test
    public void checkVlDecayOverflowClampAndResetState() {
        PlayerData pd = new PlayerData("CoreTest", new Checks(null));
        DummyCheck check = new DummyCheck(pd);

        check.increaseVl(5);
        assertEquals(5, check.currentVl());
        assertEquals(1, check.totalFlags());
        long flagTime = check.latestFlagTime();
        assertTrue(flagTime > 0L);

        check.decayVl(flagTime + 15_000L);
        assertEquals(5, check.currentVl());

        check.decayVl(flagTime + 20_500L);
        assertEquals(4, check.currentVl());

        check.increaseVl(Integer.MAX_VALUE);
        assertEquals("Integer overflow must clamp VL to 0", 0, check.currentVl());

        check.increaseVl(3);
        check.resetState();
        assertEquals(0, check.currentVl());
        assertEquals(0, check.totalFlags());
        assertEquals(0L, check.latestFlagTime());

        Cinematic cinematic = null;
        for (Check c : pd.checks()) {
            if (c instanceof Cinematic) {
                cinematic = (Cinematic) c;
                break;
            }
        }
        assertNotNull(cinematic);
        cinematic.increaseVl(10);
        assertEquals(0, cinematic.currentVl());
        assertEquals(0, cinematic.totalFlags());
    }

    @Test
    public void pendingPlacementMatchesCursorAndFallsBackCleanly() {
        PlayerData pd = new PlayerData("CursorBot", null);
        pd.recordPendingBlockPlacement(4, 64, 4, 0, 0, 1, 0.51f, 0.25f, 1.0f, true, 1.62);
        pd.confirmBlockPlace(4, 64, 4, 4, 64, 5, 1.62);

        PacketData matched = pd.packetDataList().getLatest(CheckType.PLACE);
        assertNotNull(matched);
        assertNotNull(matched.blockTargetData());
        assertTrue(matched.blockTargetData().hasCursor());
        assertEquals(0.51f, matched.blockTargetData().cursorX(), 1e-6f);
        assertEquals(0.25f, matched.blockTargetData().cursorY(), 1e-6f);
        assertEquals(1.0f, matched.blockTargetData().cursorZ(), 1e-6f);
        assertEquals(0, matched.blockTargetData().faceX());
        assertEquals(0, matched.blockTargetData().faceY());
        assertEquals(1, matched.blockTargetData().faceZ());

        pd.confirmBlockPlace(7, 64, 7, 7, 65, 7, 1.27);
        PacketData fallback = pd.packetDataList().getLatest(CheckType.PLACE);
        assertNotNull(fallback);
        assertNotNull(fallback.blockTargetData());
        assertFalse(fallback.blockTargetData().hasCursor());
        assertEquals(1.27, fallback.blockTargetData().eyeHeight(), 1e-6);
    }

    @Test
    public void teleportAndVelocityGraceExpireAndLandingClearsGliding() {
        PlayerData pd = new PlayerData("GraceBot", null);
        pd.setGliding(true);
        pd.onFlyingTick(true);
        assertFalse("Landing on ground clears gliding", pd.isGliding());

        pd.markTeleport();
        pd.markVelocity();
        assertTrue(pd.isRecentTeleport(10));
        assertTrue(pd.isRecentVelocity(10));
        for (int i = 0; i < 10; i++) {
            pd.onFlyingTick(true);
            assertTrue(pd.isRecentTeleport(10));
            assertTrue(pd.isRecentVelocity(10));
        }
        pd.onFlyingTick(true);
        assertFalse(pd.isRecentTeleport(10));
        assertFalse(pd.isRecentVelocity(10));
    }
}
