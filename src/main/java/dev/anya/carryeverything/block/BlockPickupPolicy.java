package dev.anya.carryeverything.block;

/** Pure progress arithmetic shared by live pickup and hosted unit tests. */
public final class BlockPickupPolicy {
    private BlockPickupPolicy() {}
    public static double tickProgress(double vanillaProgress, int minimumTicks) {
        if (!Double.isFinite(vanillaProgress) || vanillaProgress <= 0 || minimumTicks < 1) return 0;
        return Math.min(vanillaProgress, 1.0 / minimumTicks);
    }
    public static boolean complete(double progress, int elapsedTicks, int minimumTicks) {
        return elapsedTicks >= minimumTicks && progress >= 1.0 - 1.0e-9;
    }
}
