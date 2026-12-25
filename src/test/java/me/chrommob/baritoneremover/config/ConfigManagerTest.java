package me.chrommob.baritoneremover.config;

import me.chrommob.baritoneremover.checks.impl.movement.AutoWalkA;
import me.chrommob.baritoneremover.checks.impl.rotation.Cinematic;
import me.chrommob.baritoneremover.checks.impl.rotation.YawJitterA;
import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.data.PlayerData;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.yaml.snakeyaml.Yaml;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ConfigManagerTest {
    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void generatesDefaultConfigOmittingHiddenChecks() throws Exception {
        File cfgFile = new File(tempFolder.getRoot(), "config.yml");
        File debugDir = tempFolder.newFolder("debug");
        Checks checks = new Checks(null);
        int expectedVisible = countVisibleChecks(checks);

        ConfigManager cm = new ConfigManager(cfgFile, debugDir, checks);
        try {
            Map<String, Object> generated = readYaml(cfgFile);
            assertEquals(Boolean.FALSE, generated.get("log-debug-to-file"));
            Map<String, Object> checksSection = asMap(generated.get("checks"));
            assertEquals(expectedVisible, checksSection.size());
            assertFalse("Hidden Cinematic check must not appear in config.yml",
                    checksSection.containsKey("CinematicA"));

            ConfigData cinData = cm.getConfigData(Cinematic.class);
            assertTrue(cinData.enable());
            assertFalse(cinData.punish());
        } finally {
            cm.shutdown();
        }
    }

    @Test
    public void mergesLegacyConfigCoercesTypesAndPrunesStaleKeys() throws Exception {
        File cfgFile = new File(tempFolder.getRoot(), "config.yml");
        File debugDir = tempFolder.newFolder("debug");
        Checks checks = new Checks(null);
        int expectedVisible = countVisibleChecks(checks);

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

        Map<String, Object> staleRemoved = new LinkedHashMap<>();
        staleRemoved.put("enable", Boolean.TRUE);
        staleRemoved.put("punish", Boolean.TRUE);
        oldChecks.put("FreeLookSnapA", staleRemoved);
        legacy.put("checks", oldChecks);

        Yaml yaml = new Yaml();
        try (OutputStreamWriter w = new OutputStreamWriter(new FileOutputStream(cfgFile), StandardCharsets.UTF_8)) {
            w.write(yaml.dump(legacy));
        }

        ConfigManager merged = new ConfigManager(cfgFile, debugDir, checks);
        try {
            Map<String, Object> reloaded = readYaml(cfgFile);
            Map<String, Object> mergedChecks = asMap(reloaded.get("checks"));
            assertEquals(expectedVisible, mergedChecks.size());
            assertFalse("Removed check key must be pruned", mergedChecks.containsKey("FreeLookSnapA"));
            assertFalse("Hidden check key must be pruned", mergedChecks.containsKey("CinematicA"));

            assertEquals(17.0, merged.minTps(), 1e-6);
            assertTrue(merged.logDebugToFile());
            assertTrue(merged.pingDisableEnabled());
            assertEquals(250, merged.pingDisableThreshold());

            ConfigData autoWalkCfg = merged.getConfigData(AutoWalkA.class);
            assertTrue(autoWalkCfg.enable());
            assertFalse(autoWalkCfg.punish());
            assertEquals(12, autoWalkCfg.punishVl());
            assertEquals("tempban %player% 1h", autoWalkCfg.punishCommand());

            ConfigData yawJitterCfg = merged.getConfigData(YawJitterA.class);
            assertTrue(yawJitterCfg.enable());
            assertTrue(yawJitterCfg.punish());
            assertEquals(20, yawJitterCfg.punishVl());

            ConfigData cinCfg = merged.getConfigData(Cinematic.class);
            assertTrue(cinCfg.enable());
            assertFalse(cinCfg.punish());
        } finally {
            merged.shutdown();
        }
    }

    private static int countVisibleChecks(Checks checks) {
        PlayerData pd = new PlayerData("CfgCount", checks);
        int visible = 0;
        for (Check check : pd.checks()) {
            if (!check.isHidden()) {
                visible++;
            }
        }
        return visible;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readYaml(File file) throws Exception {
        Yaml yaml = new Yaml();
        try (InputStreamReader r = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            Map<String, Object> map = (Map<String, Object>) yaml.load(r);
            assertNotNull(map);
            return map;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        assertNotNull(value);
        return (Map<String, Object>) value;
    }
}
