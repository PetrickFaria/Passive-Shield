package br.com.passiveshield;

import net.minecraft.core.NonNullList;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

import java.util.List;

public final class ShieldItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, PassiveShield.ID);
    public static final CreativeModeTab TAB = new CreativeModeTab(PassiveShield.ID) {
        @Override
        public ItemStack makeIcon() {
            return new ItemStack(DIAMOND.get());
        }

        @Override
        public void fillItemList(NonNullList<ItemStack> stacks) {
            stacks.add(new ItemStack(Items.SHIELD));
            TIERS.forEach(item -> stacks.add(new ItemStack(item.get())));
        }
    };

    public static final RegistryObject<Item> STONE = register("stone_shield");
    public static final RegistryObject<Item> IRON = register("iron_shield");
    public static final RegistryObject<Item> GOLD = register("gold_shield");
    public static final RegistryObject<Item> EMERALD = register("emerald_shield");
    public static final RegistryObject<Item> DIAMOND = register("diamond_shield");
    public static final RegistryObject<Item> NETHERITE = register("netherite_shield");
    private static final List<RegistryObject<Item>> TIERS = List.of(STONE, IRON, GOLD, EMERALD, DIAMOND, NETHERITE);

    private ShieldItems() {}

    private static RegistryObject<Item> register(String name) {
        return ITEMS.register(name, () -> new TierShield(new Item.Properties().stacksTo(1).tab(TAB)));
    }

    public static int tier(ItemStack stack) {
        if (stack.is(Items.SHIELD)) {
            return 1;
        }
        for (int index = 0; index < TIERS.size(); index++) {
            if (stack.is(TIERS.get(index).get())) {
                return index + 2;
            }
        }
        return 0;
    }
}
