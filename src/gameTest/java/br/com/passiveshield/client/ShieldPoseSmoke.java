package br.com.passiveshield.client;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.ShieldItems;
import br.com.passiveshield.network.ShieldNetwork;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.core.NonNullList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Mod.EventBusSubscriber(modid = PassiveShield.ID, value = Dist.CLIENT)
public final class ShieldPoseSmoke {
    private static final String TARGET = "ShieldTester";
    private static final String OBSERVER = "ShieldObserver";
    private static final Path REQUEST = Path.of("check-shield-pose");
    private static final Path IDLE = Path.of("shield-preview-idle");
    private static final Path MAIN_HAND = Path.of("shield-preview-main");
    private static final Path DONE = Path.of("shield-pose-passed");
    private static String rendered;
    private static boolean tooltipsChecked;

    private ShieldPoseSmoke() {}

    @SubscribeEvent
    public static void firstPerson(RenderHandEvent event) {
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        var hand = Files.exists(MAIN_HAND) ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        if (player == null || !running() || !player.getGameProfile().getName().equals(TARGET)
                || !minecraft.options.getCameraType().isFirstPerson()
                || event.getHand() != hand || ShieldItems.tier(event.getItemStack()) == 0) {
            return;
        }

        if (!tooltipsChecked && ShieldNetwork.clientSnapshot() != null) {
            checkTooltips(false);
            tooltipsChecked = true;
        }
        boolean idle = Files.exists(IDLE);
        if (ShieldNetwork.hasClientPose(player.getId()) != idle && !player.isUsingItem() && !player.isBlocking()) {
            rendered = hand == InteractionHand.MAIN_HAND ? "first-person-main" : "first-person";
        }
    }

    @SubscribeEvent
    public static void thirdPerson(RenderPlayerEvent.Post event) {
        var mc = Minecraft.getInstance();
        var target = event.getEntity();
        boolean idle = Files.exists(IDLE);
        if (!running() || mc.player == null || !target.getGameProfile().getName().equals(TARGET)
                || ShieldNetwork.hasClientPose(target.getId()) == idle || target.isUsingItem() || target.isBlocking()) {
            return;
        }
        var model = event.getRenderer().getModel();
        boolean left = target.getMainArm() == HumanoidArm.RIGHT;
        var armPose = left ? model.leftArmPose : model.rightArmPose;
        float pitch = (left ? model.leftArm : model.rightArm).xRot;
        if (idle ? armPose == HumanoidModel.ArmPose.BLOCK : armPose != HumanoidModel.ArmPose.BLOCK || pitch > -0.5F) {
            return;
        }
        if (target == mc.player) {
            rendered = switch (mc.options.getCameraType()) {
                case THIRD_PERSON_BACK -> "third-person-back";
                case THIRD_PERSON_FRONT -> "third-person-front";
                default -> rendered;
            };
        } else if (mc.player.getGameProfile().getName().equals(OBSERVER)) {
            if (!tooltipsChecked && ShieldNetwork.clientSnapshot() != null) {
                checkTooltips(true);
                tooltipsChecked = true;
            }
            if (tooltipsChecked) {
                rendered = "multiplayer-observer";
            }
        }
    }

    @SubscribeEvent
    public static void frame(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !running()) {
            return;
        }
        var mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        String frame = rendered;
        rendered = null;
        if (frame == null) {
            // Retry the whole camera change when the active pose ended between frames.
            if (mc.player.getGameProfile().getName().equals(TARGET)
                    && !Files.exists(IDLE) && !ShieldNetwork.hasClientPose(mc.player.getId())) {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
            }
            return;
        }
        Screenshot.grab(mc.gameDirectory, "shield-" + frame + ".png", mc.getMainRenderTarget(), message -> {});
        switch (frame) {
            case "first-person" -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            case "third-person-back" -> mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            default -> {
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                try {
                    Files.writeString(DONE, frame);
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
            }
        }
    }

    private static boolean running() {
        return Files.exists(REQUEST) && !Files.exists(DONE);
    }

    private static void checkTooltips(boolean portuguese) {
        var stacks = NonNullList.<ItemStack>create();
        ShieldItems.TAB.fillItemList(stacks);
        String wood = portuguese ? "Escudo de Madeira" : "Wooden Shield";
        String stone = portuguese ? "Escudo de Pedra" : "Stone Shield";
        if (!stacks.get(0).getHoverName().getString().equals(wood)
                || !stacks.get(1).getHoverName().getString().equals(stone)) {
            throw new IllegalStateException("Unexpected localized names for wooden and stone shields");
        }
        var minecraft = Minecraft.getInstance();
        for (int index = 0; index < stacks.size(); index++) {
            var tooltip = stacks.get(index).getTooltipLines(minecraft.player, TooltipFlag.Default.NORMAL);
            int tier = index + 1;
            String hearts = Integer.toString(tier * 7 / 2);
            if (tier % 2 != 0) {
                hearts += portuguese ? ",5" : ".5";
            }
            String tierLine = (portuguese ? "Nível: " : "Tier: ") + tier;
            String capacityLine = portuguese ? "Proteção: " + hearts + " corações" : "Protection: " + hearts + " hearts";
            if (tooltip.stream().noneMatch(text -> text.getString().equals(tierLine))
                    || tooltip.stream().noneMatch(text -> text.getString().equals(capacityLine))) {
                throw new IllegalStateException("Wrong tooltip for shield tier " + tier);
            }
        }
    }
}
