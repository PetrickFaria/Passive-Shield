package br.com.passiveshield.combat;

import br.com.passiveshield.ShieldItems;
import br.com.passiveshield.config.ShieldConfig;
import br.com.passiveshield.network.ShieldNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.Map;
import java.util.WeakHashMap;

public final class ShieldEvents {
    private static final Map<ServerPlayer, Session> SESSIONS = new WeakHashMap<>();

    private ShieldEvents() {}

    @SubscribeEvent
    public static void rightClick(PlayerInteractEvent.RightClickItem event) {
        if (ShieldItems.tier(event.getItemStack()) != 0) {
            event.setCancellationResult(InteractionResult.PASS);
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void blockUseStart(LivingEntityUseItemEvent.Start event) {
        if (event.getEntity() instanceof Player && ShieldItems.tier(event.getItem()) != 0) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player) || !player.isAlive()) {
            return;
        }
        if (player.isUsingItem() && ShieldItems.tier(player.getUseItem()) != 0) {
            player.stopUsingItem();
        }
        var session = session(player);
        int tier = tier(player);
        if (session.protection.tick(tier != 0, ShieldConfig.FILL_TIME.get(), player.getServer().getTickCount())) {
            ShieldStorage.save(player, session.protection);
        }
        sync(player, session, tier);
    }

    // LivingHurt fires before armor, enchantments, effects and absorption hearts.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void hurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !DamagePolicy.absorbs(event.getSource())) {
            return;
        }
        int tier = tier(player);
        if (tier == 0 || !(event.getAmount() > 0) || !Float.isFinite(event.getAmount())) {
            return;
        }
        var session = session(player);
        event.setAmount(session.protection.absorb(event.getAmount(), ShieldConfig.capacity(tier),
                ShieldConfig.PARTIAL_WAIT.get(), ShieldConfig.DEPLETED_WAIT.get(), player.getServer().getTickCount()));
        ShieldStorage.save(player, session.protection);
        sync(player, session, tier);
    }

    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var protection = event.isWasDeath() ? new Protection() : ShieldStorage.load(event.getOriginal());
            ShieldStorage.save(player, protection);
            SESSIONS.remove(player);
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            SESSIONS.remove(player);
        }
    }

    @SubscribeEvent
    public static void dimensionChanged(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            session(player).lastSent = null;
        }
    }

    private static int tier(ServerPlayer player) {
        return ShieldItems.tier(player.getOffhandItem());
    }

    private static Session session(ServerPlayer player) {
        return SESSIONS.computeIfAbsent(player, key -> new Session(ShieldStorage.load(key)));
    }

    private static void sync(ServerPlayer player, Session session, int tier) {
        if (player.connection == null || player instanceof FakePlayer) {
            return;
        }
        var protection = session.protection;
        var snapshot = new ShieldNetwork.Snapshot(tier, (float) protection.fraction(), protection.stage(tier != 0, player.getServer().getTickCount()),
                ShieldNetwork.Settings.server());
        if (!snapshot.equals(session.lastSent)) {
            ShieldNetwork.send(player, snapshot);
            session.lastSent = snapshot;
        }
    }

    private static final class Session {
        private final Protection protection;
        private ShieldNetwork.Snapshot lastSent;

        private Session(Protection protection) {
            this.protection = protection;
        }
    }
}
