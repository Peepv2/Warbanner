package com.warbanner.client;

import com.warbanner.WarBanner;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;

public class RtsClient {
    @EventBusSubscriber(modid = WarBanner.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ModBus {
        @SubscribeEvent
        public static void keys(RegisterKeyMappingsEvent e) { for (var k : RtsKeys.ALL) e.register(k); }
    }

    @EventBusSubscriber(modid = WarBanner.MODID, value = Dist.CLIENT)
    public static class GameBus {
        @SubscribeEvent
        public static void tick(ClientTickEvent.Post e) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null || mc.screen != null) return;
            while (RtsKeys.TOGGLE.consumeClick()) mc.setScreen(new RtsScreen());
        }
    }
}
