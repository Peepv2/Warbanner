package com.warbanner.battle;

import com.warbanner.WarBanner;
import com.warbanner.net.CombatModeSyncPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Combat mode is session state, not a permanent player preference. */
@EventBusSubscriber(modid = WarBanner.MODID)
public final class CombatModeEvents {
    private CombatModeEvents() {}

    /** Prevent starting or progressing block mining while the player has combat mode enabled. */
    @SubscribeEvent
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (CombatModeState.isActive(event.getEntity().getUUID())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onBreakSpeed(PlayerEvent.BreakSpeed event) {
        if (CombatModeState.isActive(event.getEntity().getUUID())) event.setNewSpeed(0.0f);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer joining)) return;
        for (ServerPlayer player : joining.getServer().getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(joining,
                    new CombatModeSyncPayload(player.getUUID(), CombatModeState.isActive(player.getUUID())));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        CombatModeState.set(player.getUUID(), false);
        PacketDistributor.sendToAllPlayers(new CombatModeSyncPayload(player.getUUID(), false));
    }
}
