package br.com.passiveshield.combat;

import br.com.passiveshield.config.ShieldConfig;
import net.minecraft.world.damagesource.DamageSource;

public final class DamagePolicy {
    private DamagePolicy() {}

    public static boolean absorbs(DamageSource source) {
        if (source == DamageSource.OUT_OF_WORLD || ShieldConfig.IGNORED_IDS.get().contains(source.getMsgId())) {
            return false;
        }
        return (ShieldConfig.PROJECTILES.get() && source.isProjectile())
                || (ShieldConfig.EXPLOSIONS.get() && source.isExplosion())
                || (ShieldConfig.FIRE.get() && source.isFire())
                || ShieldConfig.DAMAGE_IDS.get().contains(source.getMsgId());
    }
}
