package br.com.passiveshield;

import br.com.passiveshield.combat.ShieldEvents;
import br.com.passiveshield.config.ShieldConfig;
import br.com.passiveshield.network.ShieldNetwork;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(PassiveShield.ID)
public final class PassiveShield {
    public static final String ID = "passiveshield";

    public PassiveShield() {
        ShieldItems.ITEMS.register(FMLJavaModLoadingContext.get().getModEventBus());
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, ShieldConfig.SERVER);
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, ShieldConfig.CLIENT);
        ShieldNetwork.register();
        MinecraftForge.EVENT_BUS.register(ShieldEvents.class);
    }
}
