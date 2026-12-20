package com.warbanner.mixin;

import com.kingdomcomecombat.client.lockon.LockOnState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * KCC decides whether a click belongs to its combat input before the attack is
 * released. Make that decision from the live local lock state, not a tick-synced
 * WarBanner flag, so ordinary clicks remain ordinary Minecraft attacks.
 */
@Mixin(targets = "com.kingdomcomecombat.combat.CombatItemUtil", remap = false)
public abstract class KccClientVanillaAttackMixin {
    private static boolean warbanner$isLocalCombatMode(Player player) {
        Minecraft minecraft = Minecraft.getInstance();
        return player != null
                && player == minecraft.player
                && LockOnState.locked
                && (LockOnState.isHardLocked() || LockOnState.isSoftLocked());
    }

    @Inject(
            method = "canUseCustomCombat(Lnet/minecraft/world/entity/player/Player;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1
    )
    private static void warbanner$keepLocalVanillaOutsideCombat(
            Player player, CallbackInfoReturnable<Boolean> cir) {
        if (player == Minecraft.getInstance().player && !warbanner$isLocalCombatMode(player)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
            method = "shouldUseVanillaEntityAttack(Lnet/minecraft/world/entity/player/Player;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1
    )
    private static void warbanner$useVanillaLocalAttackOutsideCombat(
            Player player, CallbackInfoReturnable<Boolean> cir) {
        if (player == Minecraft.getInstance().player && !warbanner$isLocalCombatMode(player)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(
            method = "shouldUseVanillaEntityAttack(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1
    )
    private static void warbanner$useVanillaLocalTargetAttackOutsideCombat(
            Player player, Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (player == Minecraft.getInstance().player && !warbanner$isLocalCombatMode(player)) {
            cir.setReturnValue(true);
        }
    }
}
