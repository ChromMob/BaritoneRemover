package me.chrommob.baritoneremover.checks.impl.interaction;

import com.github.retrooper.packetevents.util.Vector3d;
import me.chrommob.baritoneremover.checks.CheckTestSupport;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class InteractionChecksTest {
    @Test
    public void placementCursorFlagsBotClustersAndExemptsFixedPitchAndSlabs() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        PlacementCursorA check = CheckTestSupport.getCheck(pd, PlacementCursorA.class);

        // MovementHelper side-face cursorY=0.25, u=0.5 with pitchSpread >= 3 deg flags
        for (int i = 0; i < 6; i++) {
            clock.addAndGet(150L);
            pd.onFlyingTick(true);
            pd.updateRotation(10.0f + i * 2.0f, 0.0f);
            pd.blockPlace(BlockTargetData.placement(i, 64, 0, i + 1, 64, 0, 1.62, 1.0f, 0.25f, 0.5f));
        }
        assertTrue("MovementHelper side-face cluster must flag PlacementCursorA", check.totalFlags() > 0);

        // Exact center lock (0.5, 1.0, 0.5) flags
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, PlacementCursorA.class);
        for (int i = 0; i < 8; i++) {
            int tx = 2 + (i % 3);
            int tz = -1 + (i / 3);
            float[] expected = CheckTestSupport.aimAngles(0.5, 64.0, 0.5, 1.62, tx + 0.5, 64.0, tz + 0.5);
            clock.addAndGet(150L);
            pd.onFlyingTick(true);
            pd.updateRotation(expected[0], expected[1]);
            pd.blockPlace(BlockTargetData.placement(tx, 63, tz, tx, 64, tz, 1.62, 0.5f, 1.0f, 0.5f));
        }
        assertTrue("Exact (0.5, 1.0, 0.5) lock must flag PlacementCursorA", check.totalFlags() > 0);

        // BuilderProcess sneak + grid cluster flags
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, PlacementCursorA.class);
        pd.setSneaking(true);
        float[][] builderCursors = {
                {0.50f, 1.0f, 0.50f}, {0.51f, 1.0f, 0.49f}, {0.10f, 1.0f, 0.50f},
                {0.90f, 1.0f, 0.50f}, {0.50f, 1.0f, 0.10f}, {0.50f, 1.0f, 0.90f}
        };
        for (int i = 0; i < 10; i++) {
            clock.addAndGet(150L);
            pd.onFlyingTick(true);
            pd.updateRotation(20.0f + i * 1.5f, i * 5.0f);
            float[] c = builderCursors[i % builderCursors.length];
            pd.blockPlace(BlockTargetData.placement(i, 63, i % 3, i, 64, i % 3, 1.27, c[0], c[1], c[2]));
        }
        assertTrue("BuilderProcess grid + sneak cluster must flag PlacementCursorA", check.totalFlags() > 0);

        // Fixed-pitch sideways placing does not flag
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, PlacementCursorA.class);
        for (int i = 0; i < 18; i++) {
            clock.addAndGet(150L);
            pd.onFlyingTick(true);
            pd.updateBoth(new Vector3d(0.5 + i * 0.3, 64.0, 0.5), 18.0f, 0.0f);
            pd.blockPlace(BlockTargetData.placement(i, 64, 0, i + 1, 64, 0, 1.62, 1.0f, 0.25f, 0.5f));
        }
        assertEquals("Fixed-pitch sideways placing must not flag", 0, check.totalFlags());

        // Non-full slab/stair placements (cursorY=0.5 with varied x/z) do not flag
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, PlacementCursorA.class);
        float[][] slabCursors = {
                {0.31f, 0.5f, 0.62f}, {0.72f, 0.5f, 0.28f}, {0.44f, 0.5f, 0.77f},
                {0.23f, 0.5f, 0.18f}, {0.81f, 0.5f, 0.59f}, {0.56f, 0.5f, 0.34f}
        };
        for (int i = 0; i < 16; i++) {
            clock.addAndGet(180L);
            pd.onFlyingTick(true);
            pd.updateRotation(20.0f + i * 1.3f, i * 6.0f);
            float[] c = slabCursors[i % slabCursors.length];
            pd.blockPlace(BlockTargetData.placement(i, 63, i % 3, i, 64, i % 3, 1.62, c[0], c[1], c[2]));
        }
        assertEquals("Non-full slab/stair placements must not flag", 0, check.totalFlags());
    }

    @Test
    public void autoToolFlagsZeroTickMultiSlotSwapsAndExemptsRetriesAndPaletteBuilding() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        AutoToolA check = CheckTestSupport.getCheck(pd, AutoToolA.class);

        int[] slots = {0, 1, 2};
        for (int i = 0; i < 6; i++) {
            clock.addAndGet(200L);
            pd.onFlyingTick(true);
            pd.updateHotbarSlot(slots[i % 3]);
            clock.addAndGet(5L);
            pd.startMining(BlockTargetData.mining(i, 64, 5, 0, 1, 0, 1.62));
        }
        assertTrue("AutoToolA should flag 6-block 3-slot 0-tick swaps", check.totalFlags() > 0);

        // Wrong-tool CANCELLED_DIGGING retries are exempt
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, AutoToolA.class);
        for (int i = 0; i < 6; i++) {
            BlockTargetData block = BlockTargetData.mining(i, 64, 5, 0, 1, 0, 1.62);
            clock.addAndGet(200L);
            pd.onFlyingTick(true);
            pd.startMining(block);
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.cancelMining(block);
            pd.updateHotbarSlot(slots[i % 3]);
            clock.addAndGet(5L);
            pd.startMining(block);
        }
        assertEquals("Wrong-tool cancel retry must be exempt", 0, check.totalFlags());

        // Fast palette-texturing building does not flag
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, AutoToolA.class);
        double gcd = CheckTestSupport.vanillaGcd(0.5);
        int[] palette = {0, 2, 1, 3};
        float yaw = 0.0f;
        float pitch = 22.0f;
        for (int i = 0; i < 20; i++) {
            clock.addAndGet(150L);
            pd.onFlyingTick(true);
            yaw += (float) (Math.round(3.2 / gcd) * gcd);
            pitch += (float) (Math.round(((i % 2 == 0) ? 1.5 : -1.2) / gcd) * gcd);
            pd.updateBoth(new Vector3d(0.5 + i * 0.25, 64.0, 0.5), pitch, yaw);
            pd.updateHotbarSlot(palette[i % palette.length]);
            clock.addAndGet(10L);
            float cx = 0.19f + (i * 0.067f) % 0.61f;
            float cz = 0.21f + (i * 0.053f) % 0.58f;
            pd.blockPlace(BlockTargetData.placement(i, 63, i % 4, i, 64, i % 4, 1.62, cx, 1.0f, cz));
        }
        assertEquals("Fast palette-texturing building must not flag", 0, check.totalFlags());
    }

    @Test
    public void autoAttackFlagsMetronomeAndExemptsJitteredHuman() {
        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        AutoAttackA check = CheckTestSupport.getCheck(pd, AutoAttackA.class);

        attackAtFixedInterval(pd, clock, 24, 12, 101);
        assertTrue("12-tick mob-farm metronome must flag AutoAttackA", check.totalFlags() > 0);

        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, AutoAttackA.class);
        attackAtFixedInterval(pd, clock, 36, 4, 102);
        assertTrue("4-tick macro auto-clicker must flag AutoAttackA", check.totalFlags() > 0);

        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, AutoAttackA.class);
        int[] slowDeltas = {12, 13, 11, 14, 12, 10, 13, 15, 11, 12, 14, 13, 11, 12, 15, 10, 13, 12, 14, 11, 13, 12, 15, 11, 12};
        for (int dt : slowDeltas) {
            advanceTicks(pd, clock, dt);
            pd.recordAttack(55);
        }
        int[] fastDeltas = {4, 5, 3, 4, 6, 4, 5, 3, 5, 4, 4, 6, 3, 5, 4, 5, 3, 4, 6, 5, 4, 3, 5, 4, 6, 4, 3, 5, 4, 5, 4, 3, 6, 4, 5, 4, 5};
        for (int dt : fastDeltas) {
            advanceTicks(pd, clock, dt);
            pd.recordAttack(56);
        }
        assertEquals("Weber-jittered human attacks must not flag AutoAttackA", 0, check.totalFlags());
    }

    @Test
    public void inventoryBotFlagsOpenWindowRotationAndSprintWithExemptions() {
        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        InventoryBotA check = CheckTestSupport.getCheck(pd, InventoryBotA.class);

        // Multi-packet rotation inside same open window flags
        pd.recordWindowClick(1, false);
        for (int c = 0; c < 4; c++) {
            for (int t = 0; t < 3; t++) {
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                pd.updateRotation(10.0f, c * 15.0f + t * 5.0f);
            }
            pd.recordWindowClick(1, false);
        }
        assertTrue("Multi-packet camera rotation in open window must flag InventoryBotA",
                check.totalFlags() > 0);

        // Single-packet 12-deg flick between clicks flags
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, InventoryBotA.class);
        clock.addAndGet(50L);
        pd.onFlyingTick(true);
        pd.updateRotation(10.0f, 0.0f);
        pd.recordWindowClick(1, false);
        for (int c = 1; c <= 4; c++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(10.0f, c * 12.0f);
            pd.recordWindowClick(1, false);
        }
        assertTrue("Single-packet flicks in open window must flag InventoryBotA", check.totalFlags() > 0);

        // Sustained flat-ground sprinting in open window flags
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, InventoryBotA.class);
        pd.setSprinting(true);
        double x = 0.5;
        pd.recordWindowClick(2, false);
        for (int c = 0; c < 2; c++) {
            for (int t = 0; t < 10; t++) {
                clock.addAndGet(50L);
                x += 0.28;
                pd.onFlyingTick(true);
                pd.updatePosition(new Vector3d(x, 64.0, 0.5));
            }
            pd.recordWindowClick(2, false);
        }
        assertTrue("Sustained flat-ground sprinting in open window must flag InventoryBotA",
                check.totalFlags() > 0);

        // Window close between clicks, QUICK_CRAFT drag, and blue-ice coasting do not flag
        pd.resetChecks();
        check = CheckTestSupport.getCheck(pd, InventoryBotA.class);
        for (int i = 0; i < 6; i++) {
            pd.recordWindowClick(1, false);
            pd.invalidateWindowSession();
            for (int t = 0; t < 3; t++) {
                clock.addAndGet(50L);
                pd.onFlyingTick(true);
                pd.updateRotation(10.0f, i * 20.0f + t * 5.0f);
            }
        }
        for (int i = 0; i < 10; i++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.updateRotation(10.0f, i * 5.0f);
            pd.recordWindowClick(1, true);
        }
        pd.setSprinting(true);
        x = 0.5;
        double speed = 0.42;
        pd.recordWindowClick(3, false);
        for (int c = 0; c < 2; c++) {
            for (int t = 0; t < 10; t++) {
                clock.addAndGet(50L);
                x += speed;
                speed *= 0.90;
                pd.onFlyingTick(true);
                pd.updatePosition(new Vector3d(x, 64.0, 0.5));
            }
            pd.recordWindowClick(3, false);
        }
        assertEquals("Closed window, QUICK_CRAFT drag, and blue-ice coast must not flag",
                0, check.totalFlags());
    }

    private static void attackAtFixedInterval(PlayerData pd, AtomicLong clock, int hits, int ticksApart, int entityId) {
        for (int i = 0; i < hits; i++) {
            advanceTicks(pd, clock, ticksApart);
            pd.recordAttack(entityId);
        }
    }

    private static void advanceTicks(PlayerData pd, AtomicLong clock, int ticks) {
        for (int t = 0; t < ticks; t++) {
            clock.addAndGet(50L);
            pd.onFlyingTick(true);
            pd.recordTick();
        }
    }
}
