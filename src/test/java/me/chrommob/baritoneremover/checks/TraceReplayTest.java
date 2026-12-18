package me.chrommob.baritoneremover.checks;

import com.github.retrooper.packetevents.util.Vector3d;
import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.PlayerDataAndCheckCoreTest;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import me.chrommob.baritoneremover.data.types.PacketData;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class TraceReplayTest {
    private static final String[] HUMAN_SCENARIOS = {
            "human_strip_mine",
            "human_cave_mine",
            "human_walk_explore",
            "human_fast_bridge",
            "human_edge_cases"
    };

    private static final String[] BARITONE_SCENARIOS = {
            "baritone_mine_default",
            "baritone_tunnel_default",
            "baritone_goto_default",
            "baritone_build_default",
            "baritone_explore_default",
            "baritone_freelook_off",
            "baritone_smoothlook_on",
            "baritone_norand",
            "baritone_blockfreelook",
            "baritone_noanticheat"
    };

    @Test
    public void allFiveHumanTracesProduceZeroFalsePositives() throws Exception {
        for (String scenario : HUMAN_SCENARIOS) {
            ReplayResult res = replay(scenario);
            assertEquals("Expected zero flags on human scenario " + scenario + " but got " + res.flagsByCheck,
                    0, res.totalFlags);
            if ("human_edge_cases".equals(scenario)) {
                assertTrue("Expected F8 cinematic detection to activate during human_edge_cases",
                        res.cinematicTicks > 0);
            }
        }
    }

    @Test
    public void allTenBaritoneTracesFlagStronglyOnExpectedDetectors() throws Exception {
        Map<String, ReplayResult> results = new LinkedHashMap<>();
        for (String scenario : BARITONE_SCENARIOS) {
            ReplayResult res = replay(scenario);
            results.put(scenario, res);
            System.out.println("REPLAY " + scenario + " -> total=" + res.totalFlags + " " + res.flagsByCheck);
            assertTrue("Expected Baritone scenario " + scenario + " to flag cleanly, got " + res.flagsByCheck,
                    res.totalFlags >= 10);
        }

        // Verify high-signal coverage per specific scenario
        assertTrue("mine: " + results.get("baritone_mine_default").flagsByCheck,
                flagCount(results.get("baritone_mine_default"), "YawJitterA") > 0);
        assertTrue("mine: " + results.get("baritone_mine_default").flagsByCheck,
                flagCount(results.get("baritone_mine_default"), "TargetLockC") > 0);

        assertTrue("tunnel: " + results.get("baritone_tunnel_default").flagsByCheck,
                flagCount(results.get("baritone_tunnel_default"), "TargetLockC") > 0);
        assertTrue("tunnel: " + results.get("baritone_tunnel_default").flagsByCheck,
                flagCount(results.get("baritone_tunnel_default"), "RotationSnapA") > 0);

        assertTrue("goto: " + results.get("baritone_goto_default").flagsByCheck,
                flagCount(results.get("baritone_goto_default"), "AutoWalkA") > 0);
        assertTrue("goto: " + results.get("baritone_goto_default").flagsByCheck,
                flagCount(results.get("baritone_goto_default"), "RotationSnapA") > 0);

        assertTrue("build: " + results.get("baritone_build_default").flagsByCheck,
                flagCount(results.get("baritone_build_default"), "PlacementCursorA") > 0);
        assertTrue("build: " + results.get("baritone_build_default").flagsByCheck,
                flagCount(results.get("baritone_build_default"), "TimeBetweenB") > 0);

        assertTrue("explore: " + results.get("baritone_explore_default").flagsByCheck,
                flagCount(results.get("baritone_explore_default"), "AutoWalkA") > 0);
        assertTrue("explore: " + results.get("baritone_explore_default").flagsByCheck,
                flagCount(results.get("baritone_explore_default"), "YawJitterA") > 0);

        assertTrue("freelook_off: " + results.get("baritone_freelook_off").flagsByCheck,
                flagCount(results.get("baritone_freelook_off"), "YawJitterA") > 0);
        assertTrue("freelook_off: " + results.get("baritone_freelook_off").flagsByCheck,
                flagCount(results.get("baritone_freelook_off"), "TargetLockC") > 0);

        assertTrue("smoothlook_on: " + results.get("baritone_smoothlook_on").flagsByCheck,
                flagCount(results.get("baritone_smoothlook_on"), "SmoothLookA") > 0);
        assertTrue("smoothlook_on: " + results.get("baritone_smoothlook_on").flagsByCheck,
                flagCount(results.get("baritone_smoothlook_on"), "YawJitterA") > 0);

        assertTrue("norand: " + results.get("baritone_norand").flagsByCheck,
                flagCount(results.get("baritone_norand"), "RotationSnapA") > 0
                        || flagCount(results.get("baritone_norand"), "PitchNudgeA") > 0
                        || flagCount(results.get("baritone_norand"), "TargetLockD") > 0);

        assertTrue("blockfreelook: " + results.get("baritone_blockfreelook").flagsByCheck,
                flagCount(results.get("baritone_blockfreelook"), "YawJitterA") > 0);
        assertTrue("blockfreelook: " + results.get("baritone_blockfreelook").flagsByCheck,
                flagCount(results.get("baritone_blockfreelook"), "TargetLockC") > 0);

        assertTrue("noanticheat: " + results.get("baritone_noanticheat").flagsByCheck,
                flagCount(results.get("baritone_noanticheat"), "YawJitterA") > 0
                        && flagCount(results.get("baritone_noanticheat"), "TargetLockC") > 0);

        // When player already has initial teleport facing (yaw=0, pitch=0) before trace start,
        // GridPathA catches freeLook=true, antiCheatCompatibility=false sprint-direction decoupling.
        ReplayResult noAntiCheatWithSpawnYaw = replay("baritone_noanticheat", true);
        assertTrue("Expected GridPathA on baritone_noanticheat with pre-trace yaw=0: "
                        + noAntiCheatWithSpawnYaw.flagsByCheck,
                flagCount(noAntiCheatWithSpawnYaw, "GridPathA") > 0);
    }

    private static int flagCount(ReplayResult result, String key) {
        Integer count = result.flagsByCheck.get(key);
        return count == null ? 0 : count;
    }

    private static ReplayResult replay(String scenario) throws Exception {
        return replay(scenario, false);
    }

    private static ReplayResult replay(String scenario, boolean seedInitialRotation) throws Exception {
        String resourcePath = "/traces/" + scenario + ".tsv.gz";
        InputStream raw = TraceReplayTest.class.getResourceAsStream(resourcePath);
        assertNotNull("Missing trace fixture " + resourcePath, raw);

        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        PlayerData pd = new PlayerData("TestBot", new Checks(null));
        PlayerDataAndCheckCoreTest.injectClock(pd.packetDataList(), clock::get);
        if (seedInitialRotation) {
            pd.onFlyingTick(true);
            pd.updateRotation(0.0f, 0.0f);
        }

        int cinematicTicks = 0;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new GZIPInputStream(raw), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                String[] f = line.split("\\|", -1);
                String code = f[0];
                long dts = Long.parseLong(f[1]);
                boolean onGround = "1".equals(f[3]);
                clock.addAndGet(dts);

                if ("P".equals(code) || "R".equals(code) || "B".equals(code) || "F".equals(code)) {
                    pd.onFlyingTick(onGround);
                    if ("B".equals(code)) {
                        pd.updateBoth(new Vector3d(Double.parseDouble(f[4]), Double.parseDouble(f[5]),
                                Double.parseDouble(f[6])), Float.parseFloat(f[8]), Float.parseFloat(f[7]));
                    } else if ("P".equals(code)) {
                        Vector3d pos = new Vector3d(Double.parseDouble(f[4]), Double.parseDouble(f[5]),
                                Double.parseDouble(f[6]));
                        PacketData latestPos = pd.packetDataList().getLatest(CheckType.POSITION, CheckType.FLYING);
                        if (latestPos == null || latestPos.positionData() == null
                                || latestPos.positionData().distance(pos) > 0.0) {
                            pd.updatePosition(pos);
                        } else {
                            pd.recordTick();
                        }
                    } else if ("R".equals(code)) {
                        pd.updateRotation(Float.parseFloat(f[8]), Float.parseFloat(f[7]));
                    } else {
                        pd.recordTick();
                    }
                    if (pd.isCinematic()) {
                        cinematicTicks++;
                    }
                } else if ("D".equals(code)) {
                    String act = f[4];
                    int x = Integer.parseInt(f[5]);
                    int y = Integer.parseInt(f[6]);
                    int z = Integer.parseInt(f[7]);
                    int[] face = faceVector(Integer.parseInt(f[8]));
                    double eye = PlayerData.resolveEyeHeight(null, pd);
                    BlockTargetData btd = BlockTargetData.mining(x, y, z, face[0], face[1], face[2], eye);
                    if ("S".equals(act)) {
                        pd.startMining(btd);
                    } else if ("F".equals(act)) {
                        pd.finishMining(btd);
                    } else {
                        pd.cancelMining(btd);
                    }
                } else if ("L".equals(code)) {
                    int ax = Integer.parseInt(f[4]);
                    int ay = Integer.parseInt(f[5]);
                    int az = Integer.parseInt(f[6]);
                    int[] face = faceVector(Integer.parseInt(f[7]));
                    float cx = Float.parseFloat(f[8]);
                    float cy = Float.parseFloat(f[9]);
                    float cz = Float.parseFloat(f[10]);
                    double eye = PlayerData.resolveEyeHeight(null, pd);
                    pd.recordPendingBlockPlacement(ax, ay, az, face[0], face[1], face[2], cx, cy, cz, true, eye);
                    pd.confirmBlockPlace(ax, ay, az, ax + face[0], ay + face[1], az + face[2], eye);
                } else if ("H".equals(code)) {
                    pd.updateHotbarSlot(Integer.parseInt(f[4]));
                } else if ("E".equals(code)) {
                    String act = f[4];
                    if ("START_SNEAKING".equals(act)) {
                        pd.setSneaking(true);
                    } else if ("STOP_SNEAKING".equals(act)) {
                        pd.setSneaking(false);
                    } else if ("START_SPRINTING".equals(act)) {
                        pd.setSprinting(true);
                    } else if ("STOP_SPRINTING".equals(act)) {
                        pd.setSprinting(false);
                    } else if ("START_FLYING_WITH_ELYTRA".equals(act)) {
                        pd.setGliding(true);
                    }
                } else if ("I".equals(code)) {
                    pd.setSneaking("1".equals(f[4]));
                } else if ("T".equals(code)) {
                    pd.markTeleport();
                }
            }
        }

        Map<String, Integer> flagsByCheck = new LinkedHashMap<>();
        int totalFlags = 0;
        for (Check check : pd.checks()) {
            if (check.totalFlags() > 0) {
                flagsByCheck.put(check.name() + check.identifier(), check.totalFlags());
                totalFlags += check.totalFlags();
            }
        }
        return new ReplayResult(totalFlags, cinematicTicks, flagsByCheck);
    }

    private static int[] faceVector(int faceId) {
        switch (faceId) {
            case 0: return new int[]{0, -1, 0};
            case 1: return new int[]{0, 1, 0};
            case 2: return new int[]{0, 0, -1};
            case 3: return new int[]{0, 0, 1};
            case 4: return new int[]{-1, 0, 0};
            case 5: return new int[]{1, 0, 0};
            default: return new int[]{0, 0, 0};
        }
    }

    private static final class ReplayResult {
        private final int totalFlags;
        private final int cinematicTicks;
        private final Map<String, Integer> flagsByCheck;

        private ReplayResult(int totalFlags, int cinematicTicks, Map<String, Integer> flagsByCheck) {
            this.totalFlags = totalFlags;
            this.cinematicTicks = cinematicTicks;
            this.flagsByCheck = flagsByCheck;
        }
    }
}
