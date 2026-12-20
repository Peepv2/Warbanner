package com.warbanner.mixin;

import com.kingdomcomecombat.ai.HumanoidCombatAiProfile;
import com.kingdomcomecombat.ai.HumanoidCombatAiState;
import com.kingdomcomecombat.combat.ActiveServerAttack;
import com.kingdomcomecombat.combat.ServerCombatState;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * Prevent KCC stance-selection delays from repeatedly consuming attack turns,
 * and allow opposing WarBanner soldiers to exchange attacks during overlapping
 * swings so KCC's clash and hit-resolution systems can resolve them naturally.
 */
@Mixin(targets = "com.kingdomcomecombat.ai.HumanoidCombatAiTicker", remap = false)
public abstract class KccSoldierAttackFlowMixin {
    @Unique
    private static final ThreadLocal<Mob> WARBANNER$currentMob = new ThreadLocal<>();

    @Inject(method = "tickMob", at = @At("HEAD"), remap = false, require = 1)
    private static void warbanner$setCurrentMob(Mob mob, CallbackInfo ci) {
        WARBANNER$currentMob.set(mob);
    }

    @Inject(method = "tickMob", at = @At("RETURN"), remap = false, require = 1)
    private static void warbanner$clearCurrentMob(Mob mob, CallbackInfo ci) {
        WARBANNER$currentMob.remove();
    }

    @Redirect(
            method = "tickMob",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/kingdomcomecombat/combat/ServerCombatState;getAttack(Ljava/util/UUID;)Lcom/kingdomcomecombat/combat/ActiveServerAttack;",
                    ordinal = 1
            ),
            remap = false,
            require = 1
    )
    private static ActiveServerAttack warbanner$allowAttackDuringEnemySwing(UUID targetUuid) {
        Mob attacker = WARBANNER$currentMob.get();
        LivingEntity target = attacker == null ? null : attacker.getTarget();
        if (attacker instanceof SoldierEntity warbannerAttacker
                && target instanceof SoldierEntity warbannerTarget
                && warbannerAttacker.team != warbannerTarget.team
                && target.getUUID().equals(targetUuid)) {
            return null;
        }
        return ServerCombatState.getAttack(targetUuid);
    }

    @Inject(
            method = "maybeChangeDirection",
            at = @At("RETURN"),
            remap = false,
            require = 1
    )
    private static void warbanner$removeUnneededStanceWait(
            Mob mob,
            HumanoidCombatAiState state,
            HumanoidCombatAiProfile profile,
            boolean afterAttack,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (mob instanceof SoldierEntity && cir.getReturnValueZ()) {
            // KCC's normal six-tick stance/hand-switch lock often consumes the
            // next ten-tick attack decision, leaving soldiers visibly preparing
            // instead of attacking. WarBanner soldiers can attack from the
            // newly selected stance immediately; KCC still controls the move.
            state.stanceSwitchLockTicks = 0;
            state.handSwitchCooldownTicks = 0;
        }
    }
}
