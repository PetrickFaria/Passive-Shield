package br.com.passiveshield.network;

import br.com.passiveshield.PassiveShield;
import br.com.passiveshield.combat.DefenseAnimation;
import br.com.passiveshield.combat.Protection;
import br.com.passiveshield.combat.ShieldProgression;
import br.com.passiveshield.config.ShieldConfig;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ShieldNetwork {
    private static final String VERSION = "2";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(PassiveShield.ID, "shield"), () -> VERSION, VERSION::equals, VERSION::equals);

    private static final Map<Integer, DefenseAnimation> CLIENT_POSES = new HashMap<>();
    private static Snapshot clientSnapshot;
    private static int clientTick;

    private ShieldNetwork() {}

    public static void register() {
        CHANNEL.registerMessage(0, Snapshot.class, Snapshot::encode, Snapshot::decode, (snapshot, context) -> {
            var ctx = context.get();
            ctx.enqueueWork(() -> clientSnapshot = snapshot);
            ctx.setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(1, DefensePose.class, DefensePose::encode, DefensePose::decode, (pose, context) -> {
            var ctx = context.get();
            ctx.enqueueWork(() -> receivePose(pose));
            ctx.setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }

    public static void broadcastPose(ServerPlayer player, int ticks) {
        CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> player),
                new DefensePose(player.getId(), ticks));
    }

    public static void sendPose(ServerPlayer observer, ServerPlayer target, int ticks) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> observer), new DefensePose(target.getId(), ticks));
    }

    private static void receivePose(DefensePose pose) {
        if (pose.ticks() == 0) {
            CLIENT_POSES.remove(pose.entityId());
        } else {
            CLIENT_POSES.computeIfAbsent(pose.entityId(), id -> new DefenseAnimation())
                    .start(clientTick, pose.ticks());
        }
    }

    public static boolean hasClientPose(int entityId) {
        var pose = CLIENT_POSES.get(entityId);
        return pose != null && pose.remaining(clientTick) > 0;
    }

    public static void tickClientPoses() {
        clientTick++;
        CLIENT_POSES.values().removeIf(pose -> pose.remaining(clientTick) == 0);
    }

    public static void clearClientPoses() {
        CLIENT_POSES.clear();
    }

    public record DefensePose(int entityId, int ticks) {
        public void encode(FriendlyByteBuf buffer) {
            buffer.writeVarInt(entityId);
            buffer.writeVarInt(ticks);
        }

        public static DefensePose decode(FriendlyByteBuf buffer) {
            return new DefensePose(buffer.readVarInt(), buffer.readVarInt());
        }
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
        public static final Settings DEFAULTS = new Settings(ShieldProgression.CAPACITIES,
                100, 300, 200);

        public Settings {
            capacities = List.copyOf(capacities);
        }

        public static Settings server() {
            List<Double> capacities = new ArrayList<>(ShieldProgression.CAPACITIES.size());
            for (int tier = 1; tier <= ShieldProgression.CAPACITIES.size(); tier++) {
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
            List<Double> capacities = new ArrayList<>(ShieldProgression.CAPACITIES.size());
            for (int i = 0; i < ShieldProgression.CAPACITIES.size(); i++) {
                capacities.add(buffer.readDouble());
            }
            var settings = new Settings(capacities, buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
            return new Snapshot(tier, fraction, stage, settings);
        }
    }
}
