package br.com.passiveshield.combat;

import br.com.passiveshield.PassiveShield;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

final class ShieldStorage {
    private static final String KEY = PassiveShield.ID + ":protection";

    private ShieldStorage() {}

    static Protection load(Player player) {
        CompoundTag tag = player.getPersistentData().getCompound(KEY);
        return new Protection(tag.getDouble("fraction"), tag.getInt("wait"), tag.getBoolean("depleted"));
    }

    static void save(Player player, Protection protection) {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("fraction", protection.fraction());
        tag.putInt("wait", protection.waitTicks());
        tag.putBoolean("depleted", protection.depleted());
        player.getPersistentData().put(KEY, tag);
    }
}
