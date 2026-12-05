package br.com.passiveshield.client;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.ShieldItems;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

@Mod.EventBusSubscriber(modid = PassiveShield.ID, value = Dist.CLIENT)
public final class ShieldSpriteSmoke {
    private static final Path REQUEST = Path.of("check-shield-sprites");
    private static final Path READY = Path.of("shield-inventory-ready");
    private static final List<Integer> WOOD = List.of(0xff19394f, 0xff1d3f55, 0xff23455a, 0xff274d66, 0xff305a75, 0xff3e6985);
    private static final int[] LIGHTEST = {0xff7d7b7b, 0xffe0dbd8, 0xff5dd4f9, 0xff68c955, 0xffd4db76, 0xff645a70};

    private ShieldSpriteSmoke() {}

    @SubscribeEvent
    public static void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        try {
            if (Files.exists(REQUEST) && !Files.exists(READY) && minecraft.screen == null) {
                checkTextures(minecraft);
                checkModelRenderTypes();
                var inventory = new InventoryScreen(minecraft.player);
                minecraft.setScreen(inventory);
                Files.writeString(READY, inventory.getGuiLeft() + "," + inventory.getGuiTop());
            } else if (!Files.exists(REQUEST) && Files.deleteIfExists(READY)) {
                minecraft.player.closeContainer();
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void checkTextures(Minecraft minecraft) throws IOException {
        try (var input = minecraft.getResourceManager().open(ShieldGuiTextures.VANILLA);
             var source = NativeImage.read(input)) {
            require(source.getWidth() == 64 && source.getHeight() == 64, "Expected the 1.19.2 vanilla UV sheet");
            for (int tier = 2; tier <= 7; tier++) {
                var texture = minecraft.getTextureManager().getTexture(ShieldGuiTextures.forTier(tier));
                require(texture instanceof DynamicTexture, "The GUI texture was not generated for tier " + tier);
                var result = ((DynamicTexture) texture).getPixels();
                require(result != null && result.getWidth() == 64 && result.getHeight() == 64,
                        "The variant changed the dimensions of the UV sheet");
                var shades = new HashMap<Integer, Integer>();
                int recolored = 0;
                for (int y = 0; y < 64; y++) {
                    for (int x = 0; x < 64; x++) {
                        int original = source.getPixelRGBA(x, y);
                        int replacement = result.getPixelRGBA(x, y);
                        if (WOOD.contains(original)) {
                            require(replacement != original && replacement >>> 24 == 255,
                                    "An opaque plank texel was not recolored");
                            require(shades.computeIfAbsent(original, ignored -> replacement) == replacement,
                                    "A plank shade was recolored inconsistently");
                            recolored++;
                        } else {
                            require(original == replacement, "A non-wood RGBA texel changed at " + x + "," + y);
                        }
                    }
                }
                require(recolored == 392 && shades.size() == 6 && new HashSet<>(shades.values()).size() == 6,
                        "The variant must recolor exactly 392 texels across six distinct shades");
                int previous = -1;
                for (int texel : WOOD) {
                    int brightness = brightness(shades.get(texel));
                    require(brightness > previous, "The variant did not preserve shade order");
                    previous = brightness;
                }
                require(shades.get(WOOD.get(5)) == LIGHTEST[tier - 2], "Unexpected material palette for tier " + tier);
            }
        }
    }

    private static void checkModelRenderTypes() {
        var items = NonNullList.<ItemStack>create();
        ShieldItems.TAB.fillItemList(items);
        for (int tier = 2; tier <= items.size(); tier++) {
            var stack = items.get(tier - 1);
            var texture = ShieldGuiTextures.forTier(tier);
            var expected = RenderType.entitySolid(texture);
            var renderer = IClientItemExtensions.of(stack).getCustomRenderer();
            for (var transform : ItemTransforms.TransformType.values()) {
                var types = recordRender(renderer, stack, transform);
                require(types.contains(expected), "The model did not use the approved tier " + tier + " texture for " + transform);
            }
            var enchanted = stack.copy();
            enchanted.enchant(Enchantments.UNBREAKING, 1);
            var types = recordRender(renderer, enchanted, ItemTransforms.TransformType.FIXED);
            require(types.contains(expected) && types.contains(RenderType.glintDirect()),
                    "The enchantment overlay must retain the material texture for tier " + tier);
        }
    }

    private static List<RenderType> recordRender(BlockEntityWithoutLevelRenderer renderer,
                                                 ItemStack stack, ItemTransforms.TransformType transform) {
        var buffers = new ArrayList<BufferBuilder>();
        var types = new ArrayList<RenderType>();
        renderer.renderByItem(stack, transform, new PoseStack(), type -> {
            var builder = new BufferBuilder(2048);
            builder.begin(type.mode(), type.format());
            buffers.add(builder);
            types.add(type);
            return builder;
        }, 0xf000f0, OverlayTexture.NO_OVERLAY);
        for (var buffer : buffers) {
            var rendered = buffer.end();
            require(rendered.drawState().vertexCount() > 0, "Missing geometry for " + transform);
            rendered.release();
        }
        return types;
    }

    private static int brightness(int abgr) {
        return 21 * (abgr & 0xff) + 72 * ((abgr >>> 8) & 0xff) + 7 * ((abgr >>> 16) & 0xff);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }
}
