package dev.anya.carryeverything.block;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class BlockPickupPolicyTest {
    @Test void toughBlocksKeepTheirVanillaDuration() {
        double progress = 0;
        for (int tick = 1; tick < 250; tick++) {
            progress += BlockPickupPolicy.tickProgress(1.0 / 250, 6);
            assertFalse(BlockPickupPolicy.complete(progress, tick, 6), "A slow block cannot become an instant pickup");
        }
        progress += BlockPickupPolicy.tickProgress(1.0 / 250, 6);
        assertTrue(BlockPickupPolicy.complete(progress, 250, 6));
    }

    @Test void fastToolsStillRequireAnIntentionalWarmup() {
        double progress = 0;
        for (int tick = 1; tick <= 6; tick++) {
            progress += BlockPickupPolicy.tickProgress(1000, 6);
            assertEquals(tick == 6, BlockPickupPolicy.complete(progress, tick, 6));
        }
    }

    @Test void invalidOrImmuneProgressCannotAcquireCustody() {
        for (double value : new double[]{0, -1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            double progress = 0;
            for (int tick = 1; tick <= 1000; tick++) progress += BlockPickupPolicy.tickProgress(value, 6);
            assertFalse(BlockPickupPolicy.complete(progress, 1000, 6));
        }
    }
}
