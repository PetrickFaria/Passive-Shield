package br.com.passiveshield.combat;

/** A transient timer, independent of protection, item use and player saves. */
public final class DefenseAnimation {
    public static final int DURATION_TICKS = 10;

    private int endTick;
    private boolean started;

    public void start(int tick, int duration) {
        endTick = tick + duration;
        started = duration > 0;
    }

    public int remaining(int tick) {
        if (!started) {
            return 0;
        }
        int remaining = endTick - tick;
        if (remaining <= 0) {
            started = false;
            return 0;
        }
        return remaining;
    }

    public void clear() {
        started = false;
    }
}
