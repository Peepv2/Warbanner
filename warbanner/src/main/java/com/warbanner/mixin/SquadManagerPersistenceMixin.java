package com.warbanner.mixin;

import com.warbanner.battle.ArmySavedData;
import com.warbanner.battle.Squad;
import com.warbanner.battle.SquadManager;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Bridges SquadManager's existing live roster into world SavedData without replacing its tactical systems. */
@Mixin(SquadManager.class)
public abstract class SquadManagerPersistenceMixin {
    @Shadow @Final private static Map<Integer, Squad> SQUADS;
    @Shadow @Final private static Set<UUID> SOLDIERS;
    @Shadow private static int nextId;

    @Unique private static boolean warbanner$restored;
    @Unique private static int warbanner$lastSaveTick = -1;

    @Inject(method = "onTick", at = @At("HEAD"), require = 1)
    private static void warbanner$restoreAndApply(ServerTickEvent.Post event, CallbackInfo ci) {
        if (!warbanner$restored) {
            nextId = ArmySavedData.restore(event.getServer(), SQUADS, SOLDIERS);
            warbanner$restored = true;
        }
        ArmySavedData.applyLoadedSoldiers(event.getServer(), SQUADS.values());
    }

    @Inject(method = "onTick", at = @At("TAIL"), require = 1)
    private static void warbanner$periodicSave(ServerTickEvent.Post event, CallbackInfo ci) {
        int tick = event.getServer().getTickCount();
        if (tick % 20 != 0 || tick == warbanner$lastSaveTick) return;
        ArmySavedData.capture(event.getServer(), SQUADS.values());
        warbanner$lastSaveTick = tick;
    }

    @Inject(method = "onStopping", at = @At("HEAD"), require = 1)
    private static void warbanner$saveBeforeShutdown(ServerStoppingEvent event, CallbackInfo ci) {
        ArmySavedData.capture(event.getServer(), SQUADS.values());
    }

    @Inject(method = "onStopping", at = @At("TAIL"), require = 1)
    private static void warbanner$resetServerSession(ServerStoppingEvent event, CallbackInfo ci) {
        warbanner$restored = false;
        warbanner$lastSaveTick = -1;
    }
}
