package com.warbanner.net;

import com.warbanner.WarBanner;
import com.warbanner.battle.CombatModeState;
import com.warbanner.battle.OrderHandler;
import com.warbanner.client.ClientState;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

@EventBusSubscriber(modid = WarBanner.MODID, bus = EventBusSubscriber.Bus.MOD)
public class Net {
    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent e) {
        PayloadRegistrar r = e.registrar("1");
        r.playToClient(SquadSyncPayload.TYPE, SquadSyncPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> ClientState.setSquads(p.squads())));
        r.playToClient(CombatModeSyncPayload.TYPE, CombatModeSyncPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> CombatModeState.set(p.playerId(), p.enabled())));
        r.playToServer(OrderPayload.TYPE, OrderPayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer sp) OrderHandler.apply(sp, p);
                }));
        r.playToServer(CombatModePayload.TYPE, CombatModePayload.CODEC,
                (p, ctx) -> ctx.enqueueWork(() -> {
                    if (ctx.player() instanceof ServerPlayer sp) {
                        CombatModeState.set(sp.getUUID(), p.enabled());
                        PacketDistributor.sendToAllPlayers(new CombatModeSyncPayload(sp.getUUID(), p.enabled()));
                    }
                }));
    }
}
