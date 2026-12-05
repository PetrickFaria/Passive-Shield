package br.com.passiveshield.client;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.ShieldItems;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ShieldModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.registries.ForgeRegistries;

public final class ShieldItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final IClientItemExtensions EXTENSIONS = new IClientItemExtensions() {
        private ShieldItemRenderer renderer;

        @Override
        public BlockEntityWithoutLevelRenderer getCustomRenderer() {
            if (renderer == null) {
                var minecraft = Minecraft.getInstance();
                renderer = new ShieldItemRenderer(minecraft);
            }
            return renderer;
        }
    };

    private final Minecraft minecraft;
    private ShieldModel model;

    private ShieldItemRenderer(Minecraft minecraft) {
        super(minecraft.getBlockEntityRenderDispatcher(), minecraft.getEntityModels());
        this.minecraft = minecraft;
    }

    @Override
    public void renderByItem(ItemStack stack, ItemTransforms.TransformType transform, PoseStack pose,
                             MultiBufferSource buffers, int light, int overlay) {
        if (model == null) {
            model = new ShieldModel(minecraft.getEntityModels().bakeLayer(ModelLayers.SHIELD));
        }
        ResourceLocation texture;
        if (transform == ItemTransforms.TransformType.GUI) {
            texture = ShieldGuiTextures.forTier(ShieldItems.tier(stack));
        } else {
            ResourceLocation item = ForgeRegistries.ITEMS.getKey(stack.getItem());
            texture = new ResourceLocation(PassiveShield.ID, "textures/entity/" + item.getPath() + ".png");
        }
        var consumer = ItemRenderer.getFoilBufferDirect(buffers, model.renderType(texture), true, stack.hasFoil());
        pose.pushPose();
        pose.scale(1.0F, -1.0F, -1.0F);
        model.handle().render(pose, consumer, light, overlay);
        model.plate().render(pose, consumer, light, overlay);
        pose.popPose();
    }
}
