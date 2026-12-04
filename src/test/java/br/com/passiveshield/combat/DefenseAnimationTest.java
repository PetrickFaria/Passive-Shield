package br.com.passiveshield.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DefenseAnimationTest {
    @Test
    void newHitRestartsTheTenTickPoseWithoutAnInactiveTick() {
        var pose = new DefenseAnimation();
        assertEquals(0, pose.remaining(100));
        pose.start(100, DefenseAnimation.DURATION_TICKS);
        assertEquals(10, pose.remaining(100));
        assertEquals(1, pose.remaining(109));
        pose.start(109, DefenseAnimation.DURATION_TICKS);
        assertEquals(9, pose.remaining(110));
        assertEquals(1, pose.remaining(118));
        assertEquals(0, pose.remaining(119));
    }

    @Test
    void cancellationRemovesAnActivePoseImmediately() {
        var pose = new DefenseAnimation();
        pose.start(5, DefenseAnimation.DURATION_TICKS);
        pose.clear();
        assertEquals(0, pose.remaining(5));
    }
}
