package com.warbanner.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keep Fresh Action's full-body attack pose off the local player. KCC supplies
 * its own attack animation in Hard/Soft Lock; outside those modes Minecraft
 * should show its normal local attack rather than a second custom body pose.
 * Remote players keep their Fresh Action animations.
 */
@Mixin(targets = "com.antonio.freshaction.molang.Queries", remap = false)
public abstract class FreshActionCombatPoseMixin {
    @Inject(method = "attacking(Lnet/minecraft/world/entity/LivingEntity;)Z",
            at = @At("HEAD"), cancellable = true, remap = false, require = 1)
    private static void warbanner$keepLocalVanillaAttackPose(
            LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof Player player && player == Minecraft.getInstance().player) {
            cir.setReturnValue(false);
        }
    }
}
