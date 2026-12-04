package br.com.passiveshield.combat;

/** Player-owned charge is stored as a fraction so item changes cannot create charge. */
public final class Protection {
    private static final double EPSILON = 1e-12;
    private double fraction;
    private int wait;
    private boolean depleted;
    private int lastHitTick = Integer.MIN_VALUE;

    public Protection() {
        this(0, 0, false);
    }

    public Protection(double fraction, int wait, boolean depleted) {
        this.fraction = Double.isFinite(fraction) ? Math.max(0, Math.min(1, fraction)) : 0;
        this.wait = Math.max(0, wait);
        this.depleted = depleted && this.fraction == 0;
    }

    public double fraction() {
        return fraction;
    }

    public int waitTicks() {
        return wait;
    }

    public boolean depleted() {
        return depleted;
    }

    public float absorb(float damage, double capacity, int partialDelay, int depletedDelay, int serverTick) {
        if (!(damage > 0) || !Float.isFinite(damage)) {
            return damage;
        }

        double available = fraction * capacity;
        double absorbed = Math.min(damage, available);
        fraction = Math.max(0, (available - absorbed) / capacity);
        if (fraction < EPSILON) {
            fraction = 0;
        }
        depleted = fraction == 0;
        wait = depleted ? depletedDelay : partialDelay;
        lastHitTick = serverTick;
        return (float) Math.max(0, damage - absorbed);
    }

    public boolean tick(boolean equipped, int fillTicks, int serverTick) {
        if (lastHitTick == serverTick) {
            return false;
        }
        if (wait > 0) {
            wait--;
            return true;
        }
        if (equipped && fraction < 1) {
            fraction = Math.min(1, fraction + 1.0 / fillTicks);
            if (1 - fraction < EPSILON) {
                fraction = 1;
            }
            depleted = false;
            return true;
        }
        return false;
    }

    public Stage stage(boolean equipped) {
        if (fraction == 1) {
            return Stage.FULL;
        }
        if (depleted) {
            return Stage.DEPLETED;
        }
        if (wait > 0) {
            return Stage.WAITING;
        }
        return equipped ? Stage.REGENERATING : Stage.PARTIAL;
    }

    public Stage stage(boolean equipped, int serverTick) {
        Stage current = stage(equipped);
        long ticksSinceHit = (long) serverTick - lastHitTick;
        if (current == Stage.WAITING && ticksSinceHit >= 0 && ticksSinceHit < 4) {
            return Stage.PARTIAL;
        }
        return current;
    }

    public enum Stage {
        FULL, PARTIAL, WAITING, DEPLETED, REGENERATING
    }
}
