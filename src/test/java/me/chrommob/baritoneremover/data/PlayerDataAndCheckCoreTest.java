package me.chrommob.baritoneremover.data;

import com.github.retrooper.packetevents.util.Vector3d;
import me.chrommob.baritoneremover.checks.impl.rotation.Cinematic;
import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.config.ConfigData;
import me.chrommob.baritoneremover.config.ConfigManager;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.webhook.Sender;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PlayerDataAndCheckCoreTest {
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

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
    public void checkVlDecayWraparoundAndResetState() throws Exception {
        PlayerData pd = new PlayerData("CoreTestBot", new Checks(null));
        DummyCheck check = new DummyCheck(pd);

        assertEquals(0, check.currentVl());
        assertEquals(0, check.totalFlags());
        assertEquals(0L, check.latestFlagTime());

        check.increaseVl(5);
        assertEquals(5, check.currentVl());
        assertEquals(1, check.totalFlags());
        long flagTime = check.latestFlagTime();
        assertTrue(flagTime > 0L);

        // Within 20s grace window: no decay
        check.decayVl(flagTime + 15_000L);
        assertEquals(5, check.currentVl());

        // Past 20s grace window: decays by 1
        check.decayVl(flagTime + 20_500L);
        assertEquals(4, check.currentVl());

        // resetVl clears VL only; totalFlags remains
        check.resetVl();
        assertEquals(0, check.currentVl());
        assertEquals(1, check.totalFlags());

        // Integer overflow wraparound clamps cleanly to 0 instead of negative VL
        check.increaseVl(10);
        assertEquals(10, check.currentVl());
        check.increaseVl(Integer.MAX_VALUE);
        assertEquals(0, check.currentVl());

        // resetState clears VL, totalFlags, and latestFlagTime
        check.increaseVl(3);
        assertTrue(check.totalFlags() > 0);
        check.resetState();
        assertEquals(0, check.currentVl());
        assertEquals(0, check.totalFlags());
        assertEquals(0L, check.latestFlagTime());

        // Hidden Cinematic check never increments VL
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
    public void blockTargetDataAndPendingPlacementPreserveCursorCoordinates() {
        BlockTargetData mine = BlockTargetData.mining(10, 64, -5, 0, 1, 0, 1.62);
        assertTrue(mine.includeBlockCenter());
        assertFalse(mine.placement());
        assertFalse(mine.hasCursor());
        assertTrue(mine.hasValidFace());
        assertEquals("10:64:-5", mine.key());

        BlockTargetData placeWithCursor = BlockTargetData.placement(10, 64, -5, 10, 65, -5, 1.62,
                0.5f, 1.0f, 0.25f);
        assertFalse(placeWithCursor.includeBlockCenter());
        assertTrue(placeWithCursor.placement());
        assertTrue(placeWithCursor.hasCursor());
        assertTrue(placeWithCursor.hasValidFace());
        assertEquals(0, placeWithCursor.faceX());
        assertEquals(1, placeWithCursor.faceY());
        assertEquals(0, placeWithCursor.faceZ());
        assertEquals(0.5f, placeWithCursor.cursorX(), 1e-6f);
        assertEquals(1.0f, placeWithCursor.cursorY(), 1e-6f);
        assertEquals(0.25f, placeWithCursor.cursorZ(), 1e-6f);

        BlockTargetData invalidFace = BlockTargetData.placement(10, 64, -5, 10, 64, -5, 1.62);
        assertFalse(invalidFace.hasValidFace());

        PlayerData pd = new PlayerData("CursorBot", null);
        pd.recordPendingBlockPlacement(4, 64, 4, 0, 0, 1, 0.51f, 0.25f, 1.0f, true, 1.62);
        pd.confirmBlockPlace(4, 64, 4, 4, 64, 5, 1.62);

        PacketData latest = pd.packetDataList().getLatest(CheckType.PLACE);
        assertNotNull(latest);
        assertNotNull(latest.blockTargetData());
        assertTrue(latest.blockTargetData().hasCursor());
        assertEquals(0.51f, latest.blockTargetData().cursorX(), 1e-6f);
        assertEquals(0.25f, latest.blockTargetData().cursorY(), 1e-6f);
        assertEquals(1.0f, latest.blockTargetData().cursorZ(), 1e-6f);
        assertEquals(0, latest.blockTargetData().faceX());
        assertEquals(0, latest.blockTargetData().faceY());
        assertEquals(1, latest.blockTargetData().faceZ());

        // Unmatched confirm falls back cleanly without cursor
        pd.confirmBlockPlace(7, 64, 7, 7, 65, 7, 1.27);
        PacketData fallback = pd.packetDataList().getLatest(CheckType.PLACE);
        assertNotNull(fallback);
        assertNotNull(fallback.blockTargetData());
        assertFalse(fallback.blockTargetData().hasCursor());
        assertEquals(1.27, fallback.blockTargetData().eyeHeight(), 1e-6);
    }

    @Test
    public void teleportGraceTicksAndEyeHeightStates() {
        PlayerData pd = new PlayerData("TeleportBot", null);
        assertFalse(pd.isRecentTeleport(10));
        assertEquals(1.62, PlayerData.resolveEyeHeight(null, pd), 1e-6);

        pd.setSneaking(true);
        assertEquals(1.27, PlayerData.resolveEyeHeight(null, pd), 1e-6);

        pd.setGliding(true);
        assertEquals(0.4, PlayerData.resolveEyeHeight(null, pd), 1e-6);

        pd.onFlyingTick(true);
        assertFalse("Landing on ground clears gliding", pd.isGliding());

        pd.markTeleport();
        assertTrue(pd.isRecentTeleport(10));
        for (int i = 0; i < 10; i++) {
            pd.onFlyingTick(true);
            assertTrue("Tick " + (i + 1) + " should still be within 10-tick grace", pd.isRecentTeleport(10));
        }
        pd.onFlyingTick(true);
        assertFalse("Tick 11 should exit 10-tick teleport grace", pd.isRecentTeleport(10));
    }

    @Test
    public void cinematicStartsFalseActivatesOnSmoothDualAxisAndExpires() {
        PlayerData pd = new PlayerData("CinBot", new Checks(null));
        assertFalse(pd.isCinematic());

        // Normal human-like GCD quantized movement keeps cinematic false
        float yaw = 0.0f;
        float pitch = 10.0f;
        for (int i = 0; i < 15; i++) {
            pd.onFlyingTick(true);
            yaw += 0.15f * (1 + (i % 3));
            pitch += 0.15f * (1 + ((i + 1) % 2));
            pd.updateRotation(pitch, yaw);
        }
        assertFalse("Quantized normal movement must not trigger cinematic", pd.isCinematic());

        // Smooth exponential non-GCD F8 dual-axis sweep (captured F8 dynamics) activates cinematic
        pd.resetChecks();
        yaw = 0.0f;
        pitch = 0.0f;
        pd.onFlyingTick(true);
        pd.updateRotation(pitch, yaw);
        double[] f8Yaw = {0.02429, 0.07144, 0.16074, 0.29886, 0.48421,
                0.71852, 0.99022, 1.29256, 1.60641, 1.92194};
        double[] f8Pitch = {-0.00375, -0.00928, -0.01556, -0.02582, -0.03780,
                -0.05034, -0.06661, -0.08432, -0.10608, -0.12930};
        for (int i = 0; i < f8Yaw.length; i++) {
            pd.onFlyingTick(true);
            yaw += (float) f8Yaw[i];
            pitch += (float) f8Pitch[i];
            pd.updateRotation(pitch, yaw);
        }
        assertTrue("Smooth non-GCD dual-axis sweep should activate cinematic", pd.isCinematic());

        // Idle ticks beyond CINEMATIC_HOLD_TICKS (60) expire cinematic back to false
        for (int i = 0; i < 65; i++) {
            pd.onFlyingTick(true);
            pd.recordTick();
        }
        assertFalse("Cinematic must expire back to false after hold window", pd.isCinematic());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void configManagerOmitsHiddenCheckParsesNumbersAndPreservesMerge() throws Exception {
        File cfgFile = new File(tempFolder.getRoot(), "config.yml");
        File debugDir = tempFolder.newFolder("debug");
        Checks checks = new Checks(null);

        ConfigManager cm = new ConfigManager(cfgFile, debugDir, checks);
        try {
            assertTrue(cfgFile.exists());
            Yaml yaml = new Yaml();
            Map<String, Object> generated;
            try (InputStreamReader r = new InputStreamReader(new FileInputStream(cfgFile), StandardCharsets.UTF_8)) {
                generated = (Map<String, Object>) yaml.load(r);
            }
            assertNotNull(generated);
            assertEquals(Boolean.FALSE, generated.get("log-debug-to-file"));
            Map<String, Object> checksSection = (Map<String, Object>) generated.get("checks");
            assertNotNull(checksSection);
            assertEquals(20, checksSection.size());
            assertFalse("Hidden Cinematic check must not appear in config.yml", checksSection.containsKey("CinematicA"));
            assertTrue(checksSection.containsKey("YawJitterA"));
            assertTrue(checksSection.containsKey("GridPathA"));
            assertTrue(checksSection.containsKey("PlacementCursorA"));
            assertTrue(checksSection.containsKey("AutoToolA"));

            ConfigData cinData = cm.getConfigData(Cinematic.class);
            assertTrue(cinData.enable());
            assertFalse(cinData.punish());
        } finally {
            cm.shutdown();
        }

        // Now write a legacy/customized config.yml missing new checks and using integer/string YAML values
        Map<String, Object> legacy = new LinkedHashMap<>();
        legacy.put("min-tps", Integer.valueOf(17));
        legacy.put("log-debug-to-file", Boolean.TRUE);
        Map<String, Object> pingDisable = new LinkedHashMap<>();
        pingDisable.put("enabled", Boolean.TRUE);
        pingDisable.put("threshold", Double.valueOf(250.0));
        legacy.put("ping-disable", pingDisable);
        Map<String, Object> oldChecks = new LinkedHashMap<>();
        Map<String, Object> customAutoWalk = new LinkedHashMap<>();
        customAutoWalk.put("enable", Boolean.TRUE);
        customAutoWalk.put("punish", Boolean.FALSE);
        customAutoWalk.put("punish-vl", "12");
        customAutoWalk.put("punish-command", "tempban %player% 1h");
        oldChecks.put("AutoWalkA", customAutoWalk);
        Map<String, Object> staleCin = new LinkedHashMap<>();
        staleCin.put("enable", Boolean.FALSE);
        staleCin.put("punish", Boolean.TRUE);
        oldChecks.put("CinematicA", staleCin);
        legacy.put("checks", oldChecks);

        Yaml yaml = new Yaml();
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(cfgFile), StandardCharsets.UTF_8)) {
            w.write(yaml.dump(legacy));
        }

        ConfigManager merged = new ConfigManager(cfgFile, debugDir, checks);
        try {
            assertEquals(17.0, merged.minTps(), 1e-6);
            assertTrue(merged.logDebugToFile());
            assertTrue(merged.pingDisableEnabled());
            assertEquals(250, merged.pingDisableThreshold());

            PlayerData pd = new PlayerData("CfgBot", checks);
            Check autoWalk = null;
            Check yawJitter = null;
            Check cinematic = null;
            for (Check c : pd.checks()) {
                if ("AutoWalk".equals(c.name()) && "A".equals(c.identifier())) autoWalk = c;
                if ("YawJitter".equals(c.name()) && "A".equals(c.identifier())) yawJitter = c;
                if (c instanceof Cinematic) cinematic = c;
            }
            assertNotNull(autoWalk);
            assertNotNull(yawJitter);
            assertNotNull(cinematic);

            assertTrue(autoWalk.isEnabled());
            assertEquals(12, autoWalk.punishVl());
            ConfigData autoWalkCfg = merged.getConfigData(autoWalk.getClass());
            assertFalse(autoWalkCfg.punish());
            assertEquals("tempban %player% 1h", autoWalkCfg.punishCommand());

            // Newly merged check gets default enabled/20/punish=true
            ConfigData yawJitterCfg = merged.getConfigData(yawJitter.getClass());
            assertTrue(yawJitterCfg.enable());
            assertTrue(yawJitterCfg.punish());
            assertEquals(20, yawJitterCfg.punishVl());

            // Hidden Cinematic ignores stale config overrides
            ConfigData cinCfg = merged.getConfigData(Cinematic.class);
            assertTrue(cinCfg.enable());
            assertFalse(cinCfg.punish());
            assertTrue(cinematic.isEnabled());
        } finally {
            merged.shutdown();
        }
    }

    @Test
    public void senderEscapesJsonControlCharsAndQuotes() {
        String escaped = Sender.escapeJson("say \"hi\" \\ line1\nline2\t\b\f\r\u0007");
        assertEquals("say \\\"hi\\\" \\\\ line1\\nline2\\t\\b\\f\\r\\u0007", escaped);
        String payload = Sender.buildJsonPayload("Alert: \"TestBot\"");
        assertEquals("{\"content\":\"Alert: \\\"TestBot\\\"\"}", payload);
    }

    public static void injectClock(PacketDatas packetDatas, java.util.function.LongSupplier clock) throws Exception {
        Field f = PacketDatas.class.getDeclaredField("clock");
        f.setAccessible(true);
        f.set(packetDatas, clock);
    }
}
