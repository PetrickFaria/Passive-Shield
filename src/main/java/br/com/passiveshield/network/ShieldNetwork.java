package br.com.passiveshield.network;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.combat.Protection;
import br.com.passiveshield.config.ShieldConfig;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class ShieldNetwork {
    private static final String VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(PassiveShield.ID, "shield"), () -> VERSION, VERSION::equals, VERSION::equals);

    private static Snapshot clientSnapshot;

    private ShieldNetwork() {}

    public static void register() {
        CHANNEL.registerMessage(0, Snapshot.class, Snapshot::encode, Snapshot::decode, (snapshot, context) -> {
            var ctx = context.get();
            ctx.enqueueWork(() -> clientSnapshot = snapshot);
            ctx.setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void send(ServerPlayer player, Snapshot snapshot) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), snapshot);
    }

    public static Snapshot clientSnapshot() {
        return clientSnapshot;
    }

    public static void clearClientSnapshot() {
        clientSnapshot = null;
    }

    public record Settings(List<Double> capacities, int partialWait, int depletedWait, int fillTime) {
        public static final Settings DEFAULTS = new Settings(List.of(7.0, 14.0, 21.0, 28.0, 35.0, 42.0),
                100, 300, 200);

        public Settings {
            capacities = List.copyOf(capacities);
        }

        public static Settings server() {
            List<Double> capacities = new ArrayList<>(6);
            for (int tier = 1; tier <= 6; tier++) {
                capacities.add(ShieldConfig.capacity(tier));
            }
            return new Settings(capacities, ShieldConfig.PARTIAL_WAIT.get(), ShieldConfig.DEPLETED_WAIT.get(),
                    ShieldConfig.FILL_TIME.get());
        }
    }

    public record Snapshot(int tier, float fraction, Protection.Stage stage, Settings settings) {
        public void encode(FriendlyByteBuf buffer) {
            buffer.writeVarInt(tier);
            buffer.writeFloat(fraction);
            buffer.writeEnum(stage);
            settings.capacities().forEach(buffer::writeDouble);
            buffer.writeVarInt(settings.partialWait());
            buffer.writeVarInt(settings.depletedWait());
            buffer.writeVarInt(settings.fillTime());
        }

        public static Snapshot decode(FriendlyByteBuf buffer) {
            int tier = buffer.readVarInt();
            float fraction = buffer.readFloat();
            var stage = buffer.readEnum(Protection.Stage.class);
            List<Double> capacities = new ArrayList<>(6);
            for (int i = 0; i < 6; i++) {
                capacities.add(buffer.readDouble());
            }
            var settings = new Settings(capacities, buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
            return new Snapshot(tier, fraction, stage, settings);
        }
    }
}
