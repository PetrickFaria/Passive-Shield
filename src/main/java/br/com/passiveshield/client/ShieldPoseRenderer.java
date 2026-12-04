package br.com.passiveshield.client;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.ShieldItems;
import br.com.passiveshield.network.ShieldNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = PassiveShield.ID, value = Dist.CLIENT)
public final class ShieldPoseRenderer {
    private ShieldPoseRenderer() {}

    @SubscribeEvent
    public static void renderPlayer(RenderPlayerEvent.Pre event) {
        var player = event.getEntity();
        var minecraft = Minecraft.getInstance();
        if (!ShieldNetwork.hasClientPose(player.getId()) || !player.isAlive() || player.isUsingItem()
                || ShieldItems.tier(player.getOffhandItem()) == 0
                || (player == minecraft.getCameraEntity() && minecraft.options.getCameraType().isFirstPerson())) {
            return;
        }

        // Forge posts this after the player renderer selects its usual arm poses.
        // Changing only the off-hand arm leaves first-person item rendering untouched.
        var model = event.getRenderer().getModel();
        if (model.leftArmPose.isTwoHanded() || model.rightArmPose.isTwoHanded()) {
            return;
        }
        if (player.getMainArm() == HumanoidArm.RIGHT) {
            model.leftArmPose = HumanoidModel.ArmPose.BLOCK;
        } else {
            model.rightArmPose = HumanoidModel.ArmPose.BLOCK;
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END && !Minecraft.getInstance().isPaused()) {
            ShieldNetwork.tickClientPoses();
        }
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            ShieldNetwork.clearClientPoses();
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        ShieldNetwork.clearClientPoses();
    }
}
