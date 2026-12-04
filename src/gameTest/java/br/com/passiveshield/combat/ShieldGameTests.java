package br.com.passiveshield.combat;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.ShieldItems;
import br.com.passiveshield.config.ShieldConfig;
import br.com.passiveshield.network.ShieldNetwork;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import io.netty.buffer.Unpooled;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.UpgradeRecipe;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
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
        var items = List.of(Items.SHIELD, ShieldItems.STONE.get(), ShieldItems.IRON.get(), ShieldItems.GOLD.get(),
                ShieldItems.EMERALD.get(), ShieldItems.DIAMOND.get(), ShieldItems.NETHERITE.get());
        var materials = List.of(Items.OAK_PLANKS, Items.COBBLESTONE, Items.IRON_INGOT,
                Items.GOLD_INGOT, Items.EMERALD, Items.DIAMOND);
        var tab = NonNullList.<ItemStack>create();
        ShieldItems.TAB.fillItemList(tab);
        check(tab.size() == 7, "Exactly seven shields in the creative tab");
        var recipes = helper.getLevel().getRecipeManager();
        for (int index = 0; index < items.size(); index++) {
            int tier = index + 1;
            var stack = new ItemStack(items.get(index));
            check(ShieldItems.tier(stack) == tier && tab.get(index).is(stack.getItem()), "Tier and creative order");
            near(tier * 7, ShieldConfig.capacity(tier), "Tier capacity");
            var name = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
            var recipe = recipes.byKey(name).orElseThrow();
            check(recipe.getResultItem().is(stack.getItem()) && recipe.getResultItem().getCount() == 1,
                    "Exactly one crafted shield for " + name);
            check(recipes.getRecipes().stream().filter(r -> r.getResultItem().is(stack.getItem())).count() == 1,
                    "No alternative recipe for " + name);
            if (tier > 1) {
                check(!stack.isDamageableItem(), "Custom shield must have no durability");
                var unlock = new ResourceLocation(PassiveShield.ID, "recipes/combat/" + name.getPath());
                check(helper.getLevel().getServer().getAdvancements().getAdvancement(unlock) != null,
                        "Custom recipe has a recipe book unlock");
            }
            if (tier < 7) {
                check(recipe instanceof ShapedRecipe shaped && shaped.getWidth() == 3 && shaped.getHeight() == 3,
                        "Three by three vanilla shield shape");
                for (int slot = 0; slot < 9; slot++) {
                    var ingredient = recipe.getIngredients().get(slot);
                    if (slot == 6 || slot == 8) {
                        check(ingredient.isEmpty(), "Empty lower corner");
                    } else {
                        var expected = slot == 1 ? Items.IRON_INGOT : materials.get(index);
                        check(ingredient.test(new ItemStack(expected)), "Correct ingredient in slot " + slot);
                        if (tier == 1 && slot != 1) {
                            check(ingredient.test(new ItemStack(Items.BIRCH_PLANKS)), "Vanilla accepts different planks");
                        } else {
                            check(ingredient.getItems().length == 1, "Only the exact material for " + name);
                        }
                    }
                }
            } else {
                check(recipe instanceof UpgradeRecipe, "Netherite uses Minecraft 1.19.2 smithing");
                var diamond = new ItemStack(ShieldItems.DIAMOND.get());
                diamond.setHoverName(Component.literal("Keepsake"));
                diamond.enchant(Enchantments.VANISHING_CURSE, 1);
                diamond.getOrCreateTag().putInt("example", 73);
                var input = new SimpleContainer(diamond, new ItemStack(Items.NETHERITE_INGOT));
                check(((UpgradeRecipe) recipe).matches(input, helper.getLevel()), "Diamond shield and netherite match");
                check(!((UpgradeRecipe) recipe).matches(new SimpleContainer(diamond, new ItemStack(Items.IRON_INGOT)),
                        helper.getLevel()), "Iron is not a smithing addition");
                ItemStack upgraded = ((UpgradeRecipe) recipe).assemble(input);
                check(upgraded.is(stack.getItem()) && upgraded.getCount() == 1
                        && diamond.getTag().equals(upgraded.getTag()) && diamond.getTag() != upgraded.getTag(),
                        "Smithing copies the name, enchantment and compatible data");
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
        ShieldStorage.save(player, new Protection(4.0 / 21, 0, false));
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
        check(ShieldEvents.defenseTicks(player) == 0, "Ignored damage does not animate");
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
            var pose = new ShieldNetwork.DefensePose(42, 10);
            pose.encode(buffer);
            check(pose.equals(ShieldNetwork.DefensePose.decode(buffer)), "Observer pose should survive packet encoding");
        } finally {
            buffer.release();
        }
        passed(helper, "playerPersistenceAndProtocol");
    }

    @GameTest(template = "empty")
    public static void absorbedHitsDriveOnlyTheVisualTimer(GameTestHelper helper) {
        var tab = NonNullList.<ItemStack>create();
        ShieldItems.TAB.fillItemList(tab);
        for (ItemStack shield : tab) {
            var player = new TestPlayer(helper.getLevel());
            player.setItemInHand(InteractionHand.OFF_HAND, shield);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            player.startUsingItem(InteractionHand.MAIN_HAND);
            check(player.isUsingItem(), "Main-hand use starts");
            double speed = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
            ShieldStorage.save(player, new Protection(1, 0, false));
            player.receive(DamageSource.IN_FIRE, 1);
            check(ShieldEvents.defenseTicks(player) == 10, "Every tier animates after a fully absorbed hit");
            near(20, player.getHealth(), "Fully absorbed hit leaves health unchanged");
            check(player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND && !player.isBlocking(),
                    "The defense pose does not change legitimate main-hand item use");
            near(speed, player.getAttributeValue(Attributes.MOVEMENT_SPEED), "Movement speed unchanged");
            player.setItemInHand(InteractionHand.OFF_HAND, shield.copy());
            ShieldEvents.tick(new TickEvent.PlayerTickEvent(TickEvent.Phase.END, player));
            check(ShieldEvents.defenseTicks(player) == 0, "Replacing a shield clears its previous pose");
            player.receive(DamageSource.IN_FIRE, (float) ShieldConfig.capacity(ShieldItems.tier(shield)));
            check(ShieldEvents.defenseTicks(player) == 10 && ShieldStorage.load(player).depleted(),
                    "Partial absorption animates when it consumes the last charge");
            check(ShieldStorage.load(player).waitTicks() == 300, "Spillover still starts the depleted cooldown");
            near(19, player.getHealth(), "One point of overflow is applied once");
            player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            ShieldEvents.tick(new TickEvent.PlayerTickEvent(TickEvent.Phase.END, player));
            player.setItemInHand(InteractionHand.OFF_HAND, shield);
            check(ShieldEvents.defenseTicks(player) == 0, "Re-equipping does not restore a pose");
            player.receive(DamageSource.IN_FIRE, 1);
            check(ShieldEvents.defenseTicks(player) == 0, "An already empty shield does not animate");
            near(18, player.getHealth(), "An already empty shield does not absorb damage");
        }
        passed(helper, "visualTimer");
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
