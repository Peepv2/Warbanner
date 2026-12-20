package com.warbanner.client;

import com.warbanner.WarBanner;
import com.kingdomcomecombat.client.lockon.LockOnState;
import com.warbanner.battle.CombatModeState;
import com.warbanner.net.CombatModePayload;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.UUID;

public class RtsClient {
    @EventBusSubscriber(modid = WarBanner.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ModBus {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent e) { for (var k : RtsKeys.ALL) e.register(k); }
    }

    @EventBusSubscriber(modid = WarBanner.MODID, value = Dist.CLIENT)
    public static class GameBus {
        private static UUID lastPlayer;

        @SubscribeEvent
        public static void tick(ClientTickEvent.Post e) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null) {
                if (lastPlayer != null) CombatModeState.set(lastPlayer, false);
                lastPlayer = null;
                return;
            }
            UUID playerId = mc.player.getUUID();
            if (!playerId.equals(lastPlayer)) {
                if (lastPlayer != null) CombatModeState.set(lastPlayer, false);
                lastPlayer = playerId;
                CombatModeState.set(playerId, false);
            }

            // KCC is optional. Only touch its classes when the mod is actually loaded.
            // Both middle-mouse Hard Lock and Tab Soft Lock (free mode) are valid combat modes.
            boolean combatActive = false;
            if (WarBanner.kingdomCombat()) {
                combatActive = LockOnState.locked
                        && (LockOnState.isHardLocked() || LockOnState.isSoftLocked());
            }
            if (CombatModeState.isActive(playerId) != combatActive) {
                CombatModeState.set(playerId, combatActive);
                PacketDistributor.sendToServer(new CombatModePayload(combatActive));
            }

            if (mc.screen != null) return;
            while (RtsKeys.TOGGLE.consumeClick()) mc.setScreen(new RtsScreen());
        }
    }
}
