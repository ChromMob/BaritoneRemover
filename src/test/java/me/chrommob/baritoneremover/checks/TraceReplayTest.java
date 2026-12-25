package me.chrommob.baritoneremover.checks;

import com.github.retrooper.packetevents.util.Vector3d;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import me.chrommob.baritoneremover.data.types.PacketData;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.GZIPInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(Parameterized.class)
public class TraceReplayTest {
    private final String scenario;
    private final boolean expectBot;
    private final String expectedCheck;
    private final boolean expectCinematic;
    private final boolean seedInitialYaw;

    public TraceReplayTest(String scenario, boolean expectBot, String expectedCheck,
            boolean expectCinematic, boolean seedInitialYaw) {
        this.scenario = scenario;
        this.expectBot = expectBot;
        this.expectedCheck = expectedCheck;
        this.expectCinematic = expectCinematic;
        this.seedInitialYaw = seedInitialYaw;
    }

    @Parameterized.Parameters(name = "{0}")
    public static Collection<Object[]> scenarios() {
        return Arrays.asList(new Object[][]{
                {"human_strip_mine", false, null, false, false},
                {"human_cave_mine", false, null, false, false},
                {"human_walk_explore", false, null, false, false},
                {"human_fast_bridge", false, null, false, false},
                {"human_edge_cases", false, null, true, false},

                {"baritone_mine_default", true, "TargetLockC", false, false},
                {"baritone_tunnel_default", true, "TargetLockC", false, false},
                {"baritone_goto_default", true, "AutoWalkA", false, false},
                {"baritone_build_default", true, "PlacementCursorA", false, false},
                {"baritone_explore_default", true, "AutoWalkA", false, false},
                {"baritone_freelook_off", true, "YawJitterA", false, false},
                {"baritone_smoothlook_on", true, "SmoothLookA", false, false},
                {"baritone_norand", true, null, false, false},
                {"baritone_blockfreelook", true, "YawJitterA", false, false},
                {"baritone_noanticheat", true, "GridPathA", false, true}
        });
    }

    @Test
    public void replaysTraceFixture() throws Exception {
        ReplayResult result = replay(scenario, seedInitialYaw);
        if (!expectBot) {
            assertEquals("Expected zero flags on " + scenario + " but got " + result.flagsByCheck,
                    0, result.totalFlags);
            if (expectCinematic) {
                assertTrue("Expected F8 cinematic detection to activate during " + scenario,
                        result.cinematicTicks > 0);
            }
            return;
        }

        assertTrue("Expected " + scenario + " to flag, got " + result.flagsByCheck,
                result.totalFlags > 0);
        if (expectedCheck != null) {
            Integer count = result.flagsByCheck.get(expectedCheck);
            assertTrue("Expected " + expectedCheck + " on " + scenario + " but got " + result.flagsByCheck,
                    count != null && count > 0);
        }
    }

    private static ReplayResult replay(String scenario, boolean seedInitialRotation) throws Exception {
        String resourcePath = "/traces/" + scenario + ".tsv.gz";
        InputStream raw = TraceReplayTest.class.getResourceAsStream(resourcePath);
        assertNotNull("Missing trace fixture " + resourcePath, raw);

        AtomicLong clock = new AtomicLong(1_700_000_000_000L);
        PlayerData pd = new PlayerData("ReplayBot", new Checks(null), clock::get);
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

        return new ReplayResult(CheckTestSupport.totalFlags(pd), cinematicTicks, CheckTestSupport.flagsByCheck(pd));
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
