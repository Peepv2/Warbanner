package com.warbanner.mixin;

import com.warbanner.battle.CombatModeState;
import com.kingdomcomecombat.combat.CombatItemUtil;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fresh Action's generic attack pose is driven by Queries.attacking.
 * While KCC owns combat, suppress only that query; Fresh Action keeps locomotion,
 * jumping, equipment, interactions, and its other non-combat poses.
 */
@Mixin(targets = "com.antonio.freshaction.molang.Queries", remap = false)
public abstract class FreshActionCombatPoseMixin {
    @Inject(method = "attacking(Lnet/minecraft/world/entity/LivingEntity;)Z",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void warbanner$deferAttackPoseToKcc(
            LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof Player player
                && CombatModeState.isActive(player.getUUID())
                && CombatItemUtil.canUseCustomCombat(player)) cir.setReturnValue(false);
    }
}
