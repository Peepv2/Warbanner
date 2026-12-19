package com.warbanner.battle;

import com.warbanner.WarBanner;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Combat mode is session state, not a permanent player preference. */
@EventBusSubscriber(modid = WarBanner.MODID)
public final class CombatModeEvents {
    private CombatModeEvents() {}

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        CombatModeState.set(event.getEntity().getUUID(), false);
    }
}
