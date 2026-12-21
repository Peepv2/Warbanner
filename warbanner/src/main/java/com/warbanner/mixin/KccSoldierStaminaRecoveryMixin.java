package com.warbanner.mixin;

import com.kingdomcomecombat.stamina.ServerStaminaState;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * KCC applies a 40-tick recovery delay after every stamina spend. WarBanner's
 * soldiers have a slower, role-tuned regeneration rate, so that global delay
 * makes them stop attacking for several seconds after exhausting their reserve.
 * Keep KCC's normal delay for players and every other mob.
 */
@Mixin(targets = "com.kingdomcomecombat.stamina.ServerStaminaState", remap = false)
public abstract class KccSoldierStaminaRecoveryMixin {
    private static final int WARBANNER_SOLDIER_REGEN_DELAY_TICKS = 8;

    @Inject(method = "consume", at = @At("RETURN"), remap = false, require = 1)
    private static void warbanner$shortenSoldierRecoveryDelay(
            LivingEntity entity,
            double amount,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (!(entity instanceof SoldierEntity) || !Boolean.TRUE.equals(cir.getReturnValue())) return;
        Object staminaState = ServerStaminaState.get(entity);
        if (staminaState instanceof KccStaminaStateAccessor state) {
            state.warbanner$setRegenDelayTicks(WARBANNER_SOLDIER_REGEN_DELAY_TICKS);
        }
    }
}
