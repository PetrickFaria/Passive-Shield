package br.com.passiveshield.combat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class ProtectionTest {
    private static final double PRECISION = 1e-10;

    @ParameterizedTest
    @ValueSource(ints = {7, 14, 21, 28, 35, 42, 49})
    void startsEmptyAndReachesTierCapacityAtTick200(int capacity) {
        var protection = new Protection();
        assertEquals(0, protection.fraction());
        assertEquals(Protection.Stage.REGENERATING, protection.stage(true));
        for (int tick = 1; tick < 200; tick++) {
            assertTrue(protection.tick(true, 200, tick));
            assertEquals(capacity * tick / 200.0, capacity * protection.fraction(), PRECISION);
            assertTrue(protection.fraction() < 1);
        }
        protection.tick(true, 200, 200);
        assertEquals(1, protection.fraction());
        assertEquals(Protection.Stage.FULL, protection.stage(true));
        assertFalse(protection.tick(true, 200, 201));
    }

    @Test
    void fullAbsorptionThenFiveSecondsOfWaitingAndProportionalRefill() {
        var protection = new Protection(1, 0, false);
        assertEquals(0, protection.absorb(7, 14, 100, 300, 10));
        assertEquals(0.5, protection.fraction());
        assertEquals(100, protection.waitTicks());
        assertFalse(protection.tick(true, 200, 10));
        for (int tick = 11; tick <= 110; tick++) {
            assertTrue(protection.tick(true, 200, tick));
            assertEquals(0.5, protection.fraction());
        }
        assertEquals(0, protection.waitTicks());
        for (int tick = 111; tick < 210; tick++) {
            protection.tick(true, 200, tick);
            assertTrue(protection.fraction() < 1);
        }
        protection.tick(true, 200, 210);
        assertEquals(1, protection.fraction());
    }

    @Test
    void spilloverAndEmptyHitRestartFullFifteenSecondDelay() {
        var protection = new Protection(4.0 / 14, 0, false);
        assertEquals(6, protection.absorb(10, 14, 100, 300, 10));
        assertTrue(protection.depleted());
        assertEquals(Protection.Stage.DEPLETED, protection.stage(true));
        protection.tick(true, 200, 11);
        assertEquals(299, protection.waitTicks());
        assertEquals(3, protection.absorb(3, 14, 100, 300, 12));
        assertEquals(300, protection.waitTicks());
        for (int tick = 13; tick <= 312; tick++) {
            protection.tick(true, 200, tick);
            assertEquals(0, protection.fraction());
        }
        protection.tick(true, 200, 313);
        assertFalse(protection.depleted());
        assertEquals(1.0 / 200, protection.fraction(), PRECISION);
        for (int tick = 314; tick < 512; tick++) {
            protection.tick(true, 200, tick);
            assertTrue(protection.fraction() < 1);
        }
        protection.tick(true, 200, 512);
        assertEquals(1, protection.fraction());
    }

    @Test
    void interruptionAndRepeatedHitRestartThePartialDelay() {
        var protection = new Protection();
        for (int tick = 1; tick <= 100; tick++) {
            protection.tick(true, 200, tick);
        }
        protection.absorb(2, 14, 100, 300, 101);
        assertEquals(100, protection.waitTicks());
        for (int tick = 102; tick <= 150; tick++) {
            protection.tick(true, 200, tick);
        }
        assertEquals(51, protection.waitTicks());
        protection.absorb(2, 14, 100, 300, 151);
        assertEquals(100, protection.waitTicks());
        assertEquals(3.0 / 14, protection.fraction(), PRECISION);
    }

    @Test
    void unequippingAndTierChangesDoNotGrantCharge() {
        var protection = new Protection(1, 0, false);
        protection.absorb(7, 14, 100, 300, 1);
        for (int tick = 2; tick <= 240; tick++) {
            protection.tick(false, 200, tick);
        }
        assertEquals(0.5, protection.fraction());
        assertEquals(4, protection.absorb(25, 42, 100, 300, 241));
        assertEquals(300, protection.waitTicks());
    }

    @Test
    void reconstructedStateRetainsChargeAndRemainingDelay() {
        var protection = new Protection(0.3, 19, false);
        var restored = new Protection(protection.fraction(), protection.waitTicks(), protection.depleted());
        for (int tick = 1; tick <= 19; tick++) {
            restored.tick(true, 200, tick);
            assertEquals(0.3, restored.fraction(), PRECISION);
        }
        restored.tick(true, 200, 20);
        assertEquals(0.305, restored.fraction(), PRECISION);
    }

    @Test
    void zeroAndInvalidDamageLeaveTheTimerUntouched() {
        var protection = new Protection(0.25, 18, false);
        assertEquals(0, protection.absorb(0, 14, 100, 300, 10));
        assertTrue(Float.isNaN(protection.absorb(Float.NaN, 14, 100, 300, 10)));
        assertEquals(18, protection.waitTicks());
        assertEquals(0.25, protection.fraction());
    }
}
