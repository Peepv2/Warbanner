package com.warbanner.mixin;

import com.warbanner.battle.CombatModeState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Lets vanilla own attacks until the player explicitly enters WarBanner combat mode. */
@Mixin(targets = "com.kingdomcomecombat.combat.CombatItemUtil", remap = false)
public abstract class KccCombatModeMixin {
    @Inject(method = "canUseCustomCombat(Lnet/minecraft/world/entity/player/Player;)Z",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void warbanner$disableKccOutsideCombat(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (player == null || !CombatModeState.isActive(player.getUUID())) cir.setReturnValue(false);
    }

    @Inject(method = "shouldUseVanillaEntityAttack(Lnet/minecraft/world/entity/player/Player;)Z",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void warbanner$allowVanillaAttackOutsideCombat(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (player == null || !CombatModeState.isActive(player.getUUID())) cir.setReturnValue(true);
    }

    @Inject(method = "shouldUseVanillaEntityAttack(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void warbanner$allowVanillaTargetAttackOutsideCombat(
            Player player, Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (player == null || !CombatModeState.isActive(player.getUUID())) cir.setReturnValue(true);
    }
}
