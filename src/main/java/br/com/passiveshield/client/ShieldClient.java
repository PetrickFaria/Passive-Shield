package br.com.passiveshield.client;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.ShieldItems;
import br.com.passiveshield.combat.Protection;
import br.com.passiveshield.config.ShieldConfig;
import br.com.passiveshield.network.ShieldNetwork;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiComponent;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;

@Mod.EventBusSubscriber(modid = PassiveShield.ID, value = Dist.CLIENT)
public final class ShieldClient {
    private static final List<BorderPalette> BORDERS = List.of(
            new BorderPalette(0xFF94643B, 0xFFB58153, 0xFF694325), // Wood
            new BorderPalette(0xFF777777, 0xFF919191, 0xFF535353), // Stone
            new BorderPalette(0xFFB8C1C9, 0xFFE4EDF4, 0xFF798894), // Iron
            new BorderPalette(0xFFE9B824, 0xFFFFD966, 0xFFA97713), // Gold
            new BorderPalette(0xFF159B49, 0xFF43CB72, 0xFF0B6932), // Emerald
            new BorderPalette(0xFF25C7C9, 0xFF80E7DE, 0xFF12898D), // Diamond
            new BorderPalette(0xFF51434E, 0xFF796477, 0xFF382E37)  // Netherite
    );

    private ShieldClient() {}

    @Mod.EventBusSubscriber(modid = PassiveShield.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Overlays {
        @SubscribeEvent
        public static void register(RegisterGuiOverlaysEvent event) {
            event.registerAboveAll("protection", ShieldClient::render);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ShieldNetwork.clearClientSnapshot();
    }

    @SubscribeEvent
    public static void tooltip(ItemTooltipEvent event) {
        int tier = ShieldItems.tier(event.getItemStack());
        if (tier == 0) {
            return;
        }
        var snapshot = ShieldNetwork.clientSnapshot();
        var settings = snapshot == null ? ShieldNetwork.Settings.DEFAULTS : snapshot.settings();
        String language = Minecraft.getInstance().options.languageCode;
        var numbers = NumberFormat.getNumberInstance(Locale.forLanguageTag(language.replace('_', '-')));
        event.getToolTip().add(Component.translatable("tooltip.passiveshield.tier", tier));
        event.getToolTip().add(Component.translatable("tooltip.passiveshield.capacity",
                numbers.format(settings.capacities().get(tier - 1) / 2)));
        event.getToolTip().add(Component.translatable("tooltip.passiveshield.partial", numbers.format(settings.partialWait() / 20.0)));
        event.getToolTip().add(Component.translatable("tooltip.passiveshield.depleted", numbers.format(settings.depletedWait() / 20.0)));
        event.getToolTip().add(Component.translatable("tooltip.passiveshield.fill", numbers.format(settings.fillTime() / 20.0)));
    }

    private static void render(ForgeGui gui, PoseStack pose, float partialTick, int width, int height) {
        var minecraft = Minecraft.getInstance();
        if (!ShieldConfig.VISIBLE.get() || minecraft.options.hideGui || minecraft.player == null) {
            return;
        }

        int tier = ShieldItems.tier(minecraft.player.getOffhandItem());
        var snapshot = ShieldNetwork.clientSnapshot();
        if (tier == 0 || snapshot == null || snapshot.tier() == 0) {
            return;
        }
        int barWidth = Math.min(90, width - 4);
        if (barWidth < 8) {
            return;
        }
        int x = Math.max(2, Math.min(width - barWidth - 2, (width - barWidth) / 2 + ShieldConfig.OFFSET_X.get()));
        int reserved = Math.max(72, Math.max(gui.leftHeight, gui.rightHeight));
        int maxY = height - reserved - 8;
        if (maxY < 2) {
            return;
        }
        int y = Math.max(2, maxY - ShieldConfig.OFFSET_Y.get());
        int fill = Math.round((barWidth - 4) * snapshot.fraction());
        BorderPalette border = BORDERS.get(tier - 1);
        int blue = switch (snapshot.stage()) {
            case FULL -> 0xFF369DF5;
            case REGENERATING -> 0xFF3288DE;
            case WAITING -> 0xFF4580B8;
            default -> 0xFF2769A5;
        };

        GuiComponent.fill(pose, x, y, x + barWidth, y + 6, 0xFF10141D);
        GuiComponent.fill(pose, x + 1, y + 1, x + barWidth - 1, y + 5, border.base());
        GuiComponent.fill(pose, x + 1, y + 1, x + barWidth - 1, y + 2, border.highlight());
        GuiComponent.fill(pose, x + 1, y + 4, x + barWidth - 1, y + 5, border.shadow());
        GuiComponent.fill(pose, x + 2, y + 2, x + barWidth - 2, y + 4, 0xFF172638);
        if (fill > 0) {
            GuiComponent.fill(pose, x + 2, y + 2, x + 2 + fill, y + 4, blue);
            GuiComponent.fill(pose, x + 2, y + 2, x + 2 + fill, y + 3,
                    snapshot.stage() == Protection.Stage.REGENERATING
                            ? 0xFF83D6F8 : blue | 0x00303000);
        }
    }

    private record BorderPalette(int base, int highlight, int shadow) {}
}
