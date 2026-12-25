package me.chrommob.baritoneremover.checks.inter;

import me.chrommob.baritoneremover.checks.CheckTestSupport;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RotationMathTest {
    private static final double MIN_GRID = 0.0040;
    private static final double EPS = 3.0e-4;

    @Test
    public void angleDeltasWrapAcross180Boundary() {
        assertEquals(2.0f, RotationMath.signedDeltaYaw(179.0f, -179.0f), 1.0e-5f);
        assertEquals(-2.0f, RotationMath.signedDeltaYaw(-179.0f, 179.0f), 1.0e-5f);
        assertEquals(2.0f, RotationMath.signedDeltaYaw(359.0f, 1.0f), 1.0e-5f);
        assertEquals(2.0f, RotationMath.absDeltaYaw(179.0f, -179.0f), 1.0e-5f);
        assertEquals(2.0f, RotationMath.absDeltaYaw(359.0f, 1.0f), 1.0e-5f);
        assertEquals(180.0f, RotationMath.absDeltaYaw(0.0f, 180.0f), 1.0e-5f);
    }

    @Test
    public void sensitivityGridAcceptsVanillaMouseMacOsAndZoom() {
        double[] grids = {
                CheckTestSupport.vanillaGcd(0.0),
                CheckTestSupport.vanillaGcd(0.25),
                CheckTestSupport.vanillaGcd(0.5),
                CheckTestSupport.vanillaGcd(0.8),
                CheckTestSupport.vanillaGcd(1.0),
                CheckTestSupport.vanillaGcd(0.0) * 0.5,  // macOS 0.5px at 0% sens
                CheckTestSupport.vanillaGcd(0.5) * 0.25  // 4x zoom
        };
        Random rng = new Random(42L);
        for (double grid : grids) {
            double[] deltas = new double[15];
            float angle = 0.0f;
            for (int i = 0; i < deltas.length; i++) {
                int px = (rng.nextInt(15) + 1) * (rng.nextBoolean() ? 1 : -1);
                float next = (float) (angle + px * grid);
                deltas[i] = next - angle;
                angle = next;
            }
            assertTrue("Expected valid sensitivity grid for step=" + grid,
                    RotationMath.hasValidSensitivityGrid(deltas, deltas.length, MIN_GRID, EPS));
        }
    }

    @Test
    public void sensitivityGridRejectsUnquantizedSmoothCurves() {
        double[] sineDeltas = new double[15];
        double[] expDeltas = new double[15];
        float prevSine = 0.0f;
        float prevExp = 0.0f;
        for (int i = 0; i < 15; i++) {
            float sine = (float) (20.0 * Math.sin((i + 1) * 0.13) + 5.0 * Math.cos((i + 1) * 0.07));
            sineDeltas[i] = sine - prevSine;
            prevSine = sine;

            float exp = (float) (35.0 * Math.pow(0.82, i + 1));
            expDeltas[i] = exp - prevExp;
            prevExp = exp;
        }
        assertFalse("Unquantized sine curve must fail sensitivity grid",
                RotationMath.hasValidSensitivityGrid(sineDeltas, sineDeltas.length, MIN_GRID, EPS));
        assertFalse("Unquantized exponential curve must fail sensitivity grid",
                RotationMath.hasValidSensitivityGrid(expDeltas, expDeltas.length, MIN_GRID, EPS));
    }
}
