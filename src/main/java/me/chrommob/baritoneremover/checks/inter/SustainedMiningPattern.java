package me.chrommob.baritoneremover.checks.inter;

public final class SustainedMiningPattern {
    private static final int MIN_OSC_SAMPLES = 8;
    private static final double MIN_OSC_YAW_MOVEMENT = 1.5;
    private static final double MAX_OSC_PITCH_MOVEMENT = 0.025;
    private static final double MAX_OSC_PITCH_SPREAD = 0.015;
    private static final int MIN_OSC_SIGN_FLIPS = 3;
    private static final double MAX_OSC_NET_RATIO = 0.50;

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
        return samples >= MIN_TRAVERSE_SAMPLES
                && yawMovement >= MIN_TRAVERSE_YAW_MOVEMENT
                && pitchMovement <= MAX_TRAVERSE_PITCH_MOVEMENT
                && pitchSpread <= MAX_TRAVERSE_PITCH_SPREAD
                && Math.abs(averagePitch - BARITONE_TRAVERSE_PITCH) <= MAX_TRAVERSE_PITCH_ERROR;
    }

    public static boolean matches(int samples, double yawMovement, double pitchMovement, double pitchSpread,
            double averagePitch, int yawSignFlips, double netYaw) {
        if (matches(samples, yawMovement, pitchMovement, pitchSpread, averagePitch)) {
            return true;
        }
        return samples >= MIN_OSC_SAMPLES
                && yawMovement >= MIN_OSC_YAW_MOVEMENT
                && pitchMovement <= MAX_OSC_PITCH_MOVEMENT
                && pitchSpread <= MAX_OSC_PITCH_SPREAD
                && yawSignFlips >= MIN_OSC_SIGN_FLIPS
                && (Math.abs(netYaw) / yawMovement) <= MAX_OSC_NET_RATIO;
    }
}
