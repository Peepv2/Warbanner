package com.warbanner.client;

import com.warbanner.WarBanner;
import com.kingdomcomecombat.client.animation.CombatAnimationClient;
import com.warbanner.battle.CombatModeState;
import com.warbanner.net.CombatModePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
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
            if (!mc.player.getUUID().equals(lastPlayer)) {
                if (lastPlayer != null) CombatModeState.set(lastPlayer, false);
                lastPlayer = mc.player.getUUID();
                CombatModeState.set(lastPlayer, false);
            }
            if (mc.screen != null) return;
            while (RtsKeys.TOGGLE.consumeClick()) mc.setScreen(new RtsScreen());
            while (RtsKeys.COMBAT_MODE.consumeClick()) {
                if (!WarBanner.kingdomCombat()) {
                    mc.player.displayClientMessage(Component.literal("Kingdom Come Combat is not loaded."), true);
                    continue;
                }
                boolean enabled = !CombatModeState.isActive(mc.player.getUUID());
                CombatModeState.set(mc.player.getUUID(), enabled);
                if (!enabled) CombatAnimationClient.exitCombatPose();
                PacketDistributor.sendToServer(new CombatModePayload(enabled));
                mc.player.displayClientMessage(Component.literal("WarBanner combat mode " + (enabled ? "enabled" : "disabled")), true);
            }
        }
    }
}
