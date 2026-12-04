package br.com.passiveshield.config;

import br.com.passiveshield.combat.ShieldProgression;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.ArrayList;
import java.util.List;

public final class ShieldConfig {
    public static final ForgeConfigSpec SERVER;
    public static final ForgeConfigSpec CLIENT;
    public static final ForgeConfigSpec.IntValue PARTIAL_WAIT;
    public static final ForgeConfigSpec.IntValue DEPLETED_WAIT;
    public static final ForgeConfigSpec.IntValue FILL_TIME;
    public static final ForgeConfigSpec.BooleanValue PROJECTILES;
    public static final ForgeConfigSpec.BooleanValue EXPLOSIONS;
    public static final ForgeConfigSpec.BooleanValue FIRE;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> DAMAGE_IDS;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> IGNORED_IDS;
    public static final ForgeConfigSpec.BooleanValue VISIBLE;
    public static final ForgeConfigSpec.IntValue OFFSET_X;
    public static final ForgeConfigSpec.IntValue OFFSET_Y;
    private static final List<ForgeConfigSpec.DoubleValue> CAPACITIES = new ArrayList<>();

    static {
        ForgeConfigSpec.Builder server = new ForgeConfigSpec.Builder();
        server.push("protection");
        for (int tier = 1; tier <= ShieldProgression.CAPACITIES.size(); tier++) {
            CAPACITIES.add(server.defineInRange("tier" + tier, ShieldProgression.CAPACITIES.get(tier - 1), 0.01, 10_000.0));
        }
        PARTIAL_WAIT = server.defineInRange("partialWaitTicks", 100, 0, 72_000);
        DEPLETED_WAIT = server.defineInRange("depletedWaitTicks", 300, 0, 72_000);
        FILL_TIME = server.defineInRange("fillTicks", 200, 1, 72_000);
        server.pop().push("damage");
        PROJECTILES = server.define("projectiles", true);
        EXPLOSIONS = server.define("explosions", true);
        FIRE = server.define("fire", true);
        DAMAGE_IDS = server.defineListAllowEmpty(List.of("additionalIds"),
                () -> List.of("player", "mob", "mob.noweapon", "sting", "thorns", "trident"),
                value -> value instanceof String);
        IGNORED_IDS = server.defineListAllowEmpty(List.of("ignoredIds"),
                () -> List.of("fall", "starve", "inWall", "drown", "outOfWorld"),
                value -> value instanceof String);
        server.pop();
        SERVER = server.build();

        ForgeConfigSpec.Builder client = new ForgeConfigSpec.Builder();
        client.push("hud");
        VISIBLE = client.define("visible", true);
        OFFSET_X = client.defineInRange("offsetX", 0, -4096, 4096);
        OFFSET_Y = client.comment("Positive offsets move the bar farther above the HUD.")
                .defineInRange("offsetY", 0, 0, 4096);
        client.pop();
        CLIENT = client.build();
    }

    private ShieldConfig() {}

    public static double capacity(int tier) {
        return CAPACITIES.get(tier - 1).get();
    }
}
