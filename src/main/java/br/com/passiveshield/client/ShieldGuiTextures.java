package br.com.passiveshield.client;

import br.com.passiveshield.PassiveShield;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.IOException;

@Mod.EventBusSubscriber(modid = PassiveShield.ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class ShieldGuiTextures {
    static final ResourceLocation VANILLA = new ResourceLocation("minecraft", "textures/entity/shield_base_nopattern.png");

    // Opaque plank texels in the 1.19.2 shield, in increasing brightness.
    private static final int[] WOOD = {0x4f3919, 0x553f1d, 0x5a4523, 0x664d27, 0x755a30, 0x85693e};
    private static final int[][] MATERIALS = {
            {0x404043, 0x47474a, 0x505052, 0x5c5c5e, 0x6a6a6c, 0x7b7b7d}, // Stone
            {0x6c6f74, 0x7a7d82, 0x898c91, 0xa2a5ab, 0xb9bcc2, 0xd8dbe0}, // Iron
            {0x8e530e, 0xa1650d, 0xb87b12, 0xd19416, 0xe9b52e, 0xf9d45d}, // Gold
            {0x08613a, 0x0b7142, 0x0f8048, 0x15944c, 0x26ac54, 0x55c968}, // Emerald
            {0x1e6173, 0x247484, 0x26858d, 0x29a1aa, 0x42babd, 0x76dbd4}, // Diamond
            {0x312731, 0x3a2e38, 0x433440, 0x4c3c48, 0x5b4853, 0x705a64}  // Netherite
    };
    private static final ResourceLocation[] LOCATIONS = new ResourceLocation[MATERIALS.length];
    private static boolean ready;

    static {
        for (int i = 0; i < LOCATIONS.length; i++) {
            LOCATIONS[i] = new ResourceLocation(PassiveShield.ID, "generated/shield_gui/" + (i + 2));
        }
    }

    private ShieldGuiTextures() {}

    static ResourceLocation forTier(int tier) {
        return ready ? LOCATIONS[tier - 2] : VANILLA;
    }

    @SubscribeEvent
    public static void registerReloadListener(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources -> {
            ready = false;
            var textures = Minecraft.getInstance().getTextureManager();
            try (var input = resources.open(VANILLA); var source = NativeImage.read(input)) {
                for (int material = 0; material < MATERIALS.length; material++) {
                    var image = new NativeImage(source.getWidth(), source.getHeight(), false);
                    image.copyFrom(source);
                    recolor(image, MATERIALS[material]);
                    textures.register(LOCATIONS[material], new DynamicTexture(image));
                }
                ready = true;
            } catch (IOException exception) {
                LogUtils.getLogger().warn("Could not load the shield GUI source texture", exception);
            }
        });
    }

    private static void recolor(NativeImage image, int[] material) {
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int texel = image.getPixelRGBA(x, y);
                for (int shade = 0; shade < WOOD.length; shade++) {
                    if (texel == opaqueAbgr(WOOD[shade])) {
                        image.setPixelRGBA(x, y, opaqueAbgr(material[shade]));
                        break;
                    }
                }
            }
        }
    }

    private static int opaqueAbgr(int rgb) {
        return 0xff000000 | ((rgb & 0xff) << 16) | (rgb & 0xff00) | (rgb >>> 16);
    }
}
