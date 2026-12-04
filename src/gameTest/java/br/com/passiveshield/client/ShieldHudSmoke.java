package br.com.passiveshield.client;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.ShieldItems;
import br.com.passiveshield.network.ShieldNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Files;
import java.nio.file.Path;

@Mod.EventBusSubscriber(modid = PassiveShield.ID, value = Dist.CLIENT)
public final class ShieldHudSmoke {
    private static final Path SINGLEPLAYER = Path.of("check-singleplayer-hud");
    private static final Path SWITCH = Path.of("switch-client-shield");
    private static boolean opened;
    private static boolean equipped;
    private static boolean switched;

    private ShieldHudSmoke() {}

    @SubscribeEvent
    public static void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !Files.exists(SINGLEPLAYER)) {
            return;
        }
        var minecraft = Minecraft.getInstance();
        if (!opened && minecraft.screen instanceof TitleScreen title && minecraft.getOverlay() == null) {
            opened = true;
            minecraft.createWorldOpenFlows().loadLevel(title, "shield-hud");
        }

        var snapshot = ShieldNetwork.clientSnapshot();
        if (!switched && minecraft.player != null && snapshot != null && snapshot.tier() == 1
                && snapshot.fraction() == 1 && Files.exists(SWITCH)) {
            // Hold back the server-side equipment change to test rendering before a new snapshot.
            minecraft.player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ShieldItems.GOLD.get()));
            switched = true;
        }
    }

    @SubscribeEvent
    public static void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || equipped || !(event.getServer() instanceof IntegratedServer)
                || !Files.exists(SINGLEPLAYER)) {
            return;
        }
        var players = event.getServer().getPlayerList().getPlayers();
        if (!players.isEmpty()) {
            players.get(0).setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
            equipped = true;
        }
    }
}
