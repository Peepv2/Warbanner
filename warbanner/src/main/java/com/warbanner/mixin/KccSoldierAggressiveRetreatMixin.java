package com.warbanner.mixin;

import com.kingdomcomecombat.ai.HumanoidCombatAiProfile;
import com.kingdomcomecombat.ai.HumanoidCombatAiState;
import com.kingdomcomecombat.stamina.ServerStaminaState;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds KCC's existing exhaustion retreat to its aggressive (non-keep-distance) AI path. */
@Mixin(targets = "com.kingdomcomecombat.ai.HumanoidCombatAiTicker", remap = false)
public abstract class KccSoldierAggressiveRetreatMixin {
    @Shadow(remap = false)
    private static void tryRetreatWhileExhausted(
            Mob mob,
            LivingEntity target,
            double distance,
            HumanoidCombatAiProfile profile
    ) {}

    @Inject(method = "approachAggressively", at = @At("HEAD"), cancellable = true, remap = false, require = 1)
    private static void warbanner$retreatWhenSoldierIsExhausted(
            Mob mob,
            LivingEntity target,
            HumanoidCombatAiProfile profile,
            HumanoidCombatAiState state,
            CallbackInfo ci
    ) {
        if (!(mob instanceof SoldierEntity) || ServerStaminaState.getCurrent(mob) > 0.5D) {
            return;
        }

        tryRetreatWhileExhausted(mob, target, mob.distanceTo(target), profile);
        ci.cancel();
    }
}
