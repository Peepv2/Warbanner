package com.warbanner.battle;

import com.warbanner.WarBanner;
import com.warbanner.net.CombatModeSyncPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Combat mode is session state, not a permanent player preference. */
@EventBusSubscriber(modid = WarBanner.MODID)
public final class CombatModeEvents {
    private CombatModeEvents() {}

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
