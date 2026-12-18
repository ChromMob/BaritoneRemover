package me.chrommob.baritoneremover.checks.inter;

public final class SustainedMiningPattern {
    private static final int MIN_FROZEN_SAMPLES = 6;
    private static final double MIN_FROZEN_YAW_MOVEMENT = 1.0;
    private static final double MAX_FROZEN_PITCH_MOVEMENT = 0.025;
    private static final double MAX_FROZEN_PITCH_SPREAD = 0.015;

    private static final int MIN_TRAVERSE_SAMPLES = 10;
    private static final double MIN_TRAVERSE_YAW_MOVEMENT = 4.0;
    private static final double MAX_TRAVERSE_PITCH_MOVEMENT = 0.02;
    private static final double MAX_TRAVERSE_PITCH_SPREAD = 0.01;
    private static final double BARITONE_TRAVERSE_PITCH = 26.0;
    private static final double MAX_TRAVERSE_PITCH_ERROR = 0.75;

    private SustainedMiningPattern() {
    }

    public static boolean matches(int samples, double yawMovement, double pitchMovement, double pitchSpread,
            double averagePitch) {
        boolean frozenPitchWithYawJitter = samples >= MIN_FROZEN_SAMPLES
                && yawMovement >= MIN_FROZEN_YAW_MOVEMENT
                && pitchMovement <= MAX_FROZEN_PITCH_MOVEMENT
                && pitchSpread <= MAX_FROZEN_PITCH_SPREAD;
        boolean traverse26Pattern = samples >= MIN_TRAVERSE_SAMPLES
                && yawMovement >= MIN_TRAVERSE_YAW_MOVEMENT
                && pitchMovement <= MAX_TRAVERSE_PITCH_MOVEMENT
                && pitchSpread <= MAX_TRAVERSE_PITCH_SPREAD
                && Math.abs(averagePitch - BARITONE_TRAVERSE_PITCH) <= MAX_TRAVERSE_PITCH_ERROR;
        return frozenPitchWithYawJitter || traverse26Pattern;
    }
}
