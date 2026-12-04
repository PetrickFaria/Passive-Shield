package br.com.passiveshield.combat;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.ShieldItems;
import br.com.passiveshield.config.ShieldConfig;
import br.com.passiveshield.network.ShieldNetwork;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder(PassiveShield.ID)
@PrefixGameTestTemplate(false)
public final class ShieldGameTests {
    private static final double TOLERANCE = 1e-5;

    @GameTest(template = "empty")
    public static void tierRegistrationAndRecipes(GameTestHelper helper) {
        var items = List.of(Items.SHIELD, ShieldItems.IRON.get(), ShieldItems.GOLD.get(), ShieldItems.EMERALD.get(),
                ShieldItems.DIAMOND.get(), ShieldItems.NETHERITE.get());
        for (int index = 0; index < items.size(); index++) {
            int tier = index + 1;
            var stack = new ItemStack(items.get(index));
            check(ShieldItems.tier(stack) == tier, "Tier " + tier + " item identity");
            near(tier * 7, ShieldConfig.capacity(tier), "Tier capacity");
            if (tier > 1) {
                var name = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
                var recipe = helper.getLevel().getRecipeManager().byKey(name).orElseThrow();
                check(recipe.getResultItem().is(stack.getItem()), "Craft output for " + name);
                var previous = new ItemStack(items.get(index - 1));
                check(recipe.getIngredients().stream().anyMatch(ingredient -> ingredient.test(previous)),
                        "Recipe must upgrade the previous tier");
                check(!stack.isDamageableItem(), "Custom shield must have no durability");
            }
        }
        passed(helper, "registrationAndRecipes");
    }

    @GameTest(template = "empty")
    public static void vanillaUseIsCanceledAndFacingDoesNotAffectAbsorption(GameTestHelper helper) {
        var player = new TestPlayer(helper.getLevel());
        var attacker = new TestPlayer(helper.getLevel());
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
        var interact = new PlayerInteractEvent.RightClickItem(player, InteractionHand.OFF_HAND);
        check(MinecraftForge.EVENT_BUS.post(interact), "Manual blocking interaction should be canceled");
        player.startUsingItem(InteractionHand.OFF_HAND);
        check(!player.isUsingItem(), "Vanilla blocking should remain inactive");
        ShieldStorage.save(player, new Protection(1, 0, false));
        for (int angle = 0; angle < 360; angle += 90) {
            player.setYRot(angle);
            attacker.setPos(player.getX() + 2, player.getY(), player.getZ());
            player.receive(DamageSource.playerAttack(attacker), 1);
            near(20, player.getHealth(), "All directions have equal protection");
            near((7 - (angle / 90 + 1)) / 7.0, ShieldStorage.load(player).fraction(), "Single subtraction");
        }
        check(player.getOffhandItem().getDamageValue() == 0, "Passive absorption must not damage the shield");
        passed(helper, "vanillaUseAndFacing");
    }

    @GameTest(template = "empty")
    public static void spilloverUsesVanillaArmorEnchantmentsEffectsAndAbsorption(GameTestHelper helper) {
        var player = new TestPlayer(helper.getLevel());
        var control = new TestPlayer(helper.getLevel());
        var attacker = new TestPlayer(helper.getLevel());
        for (var combatant : List.of(player, control)) {
            ItemStack chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
            chest.enchant(Enchantments.ALL_DAMAGE_PROTECTION, 4);
            combatant.setItemSlot(EquipmentSlot.CHEST, chest);
            // Fake players do not tick to apply inventory attribute modifiers.
            var armor = (ArmorItem) chest.getItem();
            combatant.getAttribute(Attributes.ARMOR).setBaseValue(armor.getDefense());
            combatant.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(armor.getToughness());
            combatant.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 200));
            combatant.setAbsorptionAmount(1);
        }
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ShieldItems.IRON.get()));
        ShieldStorage.save(player, new Protection(4.0 / 14, 0, false));
        var source = DamageSource.playerAttack(attacker);
        player.receive(source, 10);
        control.receive(source, 6);
        check(control.getHealth() < 20 && control.getHealth() > 14, "Vanilla mitigation should apply");
        near(control.getHealth(), player.getHealth(), "Same health as vanilla with six raw damage");
        near(control.getAbsorptionAmount(), player.getAbsorptionAmount(), "Vanilla absorption");
        check(ShieldStorage.load(player).depleted(), "Protection must be depleted");
        passed(helper, "vanillaMitigation");
    }

    @GameTest(template = "empty")
    public static void damageClassification(GameTestHelper helper) {
        var player = new TestPlayer(helper.getLevel());
        var projectile = new DamageSource("test_projectile") {}.setProjectile();
        var explosion = new DamageSource("test_explosion") {}.setExplosion();
        for (var source : List.of(DamageSource.playerAttack(player), DamageSource.IN_FIRE, DamageSource.ON_FIRE,
                DamageSource.LAVA, projectile, explosion)) {
            check(DamagePolicy.absorbs(source), "Allowed: " + source.getMsgId());
        }
        for (var source : List.of(DamageSource.FALL, DamageSource.STARVE, DamageSource.IN_WALL,
                DamageSource.DROWN, DamageSource.OUT_OF_WORLD)) {
            check(!DamagePolicy.absorbs(source), "Ignored: " + source.getMsgId());
        }
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
        ShieldStorage.save(player, new Protection(0.5, 22, false));
        player.receive(DamageSource.FALL, 2);
        near(18, player.getHealth(), "Ignored damage reaches health");
        near(0.5, ShieldStorage.load(player).fraction(), "Ignored damage preserves charge");
        check(ShieldStorage.load(player).waitTicks() == 22, "Ignored damage preserves the timer");
        passed(helper, "damageClassification");
    }

    @GameTest(template = "empty")
    public static void playerSaveCloneAndPacketRoundTrip(GameTestHelper helper) {
        var original = new TestPlayer(helper.getLevel());
        ShieldStorage.save(original, new Protection(0.25, 93, false));
        var reloaded = new TestPlayer(helper.getLevel());
        reloaded.load(original.saveWithoutId(new CompoundTag()));
        near(0.25, ShieldStorage.load(reloaded).fraction(), "Player NBT persists charge");
        check(ShieldStorage.load(reloaded).waitTicks() == 93, "Player NBT persists timer");

        var transfer = new TestPlayer(helper.getLevel());
        MinecraftForge.EVENT_BUS.post(new PlayerEvent.Clone(transfer, original, false));
        near(0.25, ShieldStorage.load(transfer).fraction(), "Non-death clone preserves charge");
        check(ShieldStorage.load(transfer).waitTicks() == 93, "Non-death clone preserves timer");

        var respawn = new TestPlayer(helper.getLevel());
        MinecraftForge.EVENT_BUS.post(new PlayerEvent.Clone(respawn, original, true));
        near(0, ShieldStorage.load(respawn).fraction(), "Respawn starts empty");
        check(ShieldStorage.load(respawn).waitTicks() == 0, "Respawn begins initial recharge immediately");

        var snapshot = new ShieldNetwork.Snapshot(4, 0.25F, Protection.Stage.WAITING, ShieldNetwork.Settings.server());
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            snapshot.encode(buffer);
            check(snapshot.equals(ShieldNetwork.Snapshot.decode(buffer)), "Snapshot should survive packet encoding");
        } finally {
            buffer.release();
        }
        passed(helper, "playerPersistenceAndProtocol");
    }

    private static void passed(GameTestHelper helper, String name) {
        helper.succeed();
        LogUtils.getLogger().info("Passive Shield GameTest passed: {}", name);
    }

    private static void near(double expected, double actual, String message) {
        check(Math.abs(expected - actual) < TOLERANCE, message + ": " + expected + " vs " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }

    private static final class TestPlayer extends FakePlayer {
        private TestPlayer(ServerLevel level) {
            super(level, new GameProfile(UUID.randomUUID(), "ShieldTest"));
        }

        @Override
        public boolean isInvulnerableTo(DamageSource source) {
            return false;
        }

        // Use the vanilla player damage pipeline directly to avoid the fake player's login grace period.
        private void receive(DamageSource source, float amount) {
            super.actuallyHurt(source, amount);
        }
    }
}
