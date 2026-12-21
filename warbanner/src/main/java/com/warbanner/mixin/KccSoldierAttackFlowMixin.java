package com.warbanner.mixin;

import com.kingdomcomecombat.ai.HumanoidCombatAiProfile;
import com.kingdomcomecombat.ai.HumanoidCombatAiState;
import com.kingdomcomecombat.combat.ActiveServerAttack;
import com.kingdomcomecombat.combat.ServerCombatState;
import com.warbanner.battle.KccAttackDebug;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * One place for every change WarBanner makes to KCC's humanoid attack lifecycle, all limited to SoldierEntity:
 *  1. enemy soldiers may swing while their target is mid-swing (tickMob gate AND startAttack's own repeat of it),
 *  2. a failed gate no longer costs a full 10-tick decision window,
 *  3. no random pre-attack stance re-rolls (they burn decisions and cause the visible "preparing" loop),
 *  4. KCC's per-tick path-to-target is suppressed; SoldierEntity owns all movement,
 *  5. KCC's attack-distance gate comes from the role's weapon reach instead of one shared number.
 * Every handler uses the exact signature of the call it replaces (no captured arguments); the current mob comes
 * from a thread-local set around tickMob.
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
    private static void warbanner$endTick(Mob mob, CallbackInfo ci) {
        if (mob instanceof SoldierEntity) KccAttackDebug.tightenDecisionWindow(mob);
        WARBANNER$currentMob.remove();
    }

    @Unique
    private static ActiveServerAttack warbanner$maskEnemySwing(UUID targetUuid) {
        Mob attacker = WARBANNER$currentMob.get();
        LivingEntity target = attacker == null ? null : attacker.getTarget();
        if (attacker instanceof SoldierEntity a && target instanceof SoldierEntity t
                && a.team != t.team && t.getUUID().equals(targetUuid)) {
            return null;
        }
        return ServerCombatState.getAttack(targetUuid);
    }

    @Redirect(method = "tickMob", at = @At(value = "INVOKE",
            target = "Lcom/kingdomcomecombat/combat/ServerCombatState;getAttack(Ljava/util/UUID;)Lcom/kingdomcomecombat/combat/ActiveServerAttack;",
            ordinal = 1), remap = false, require = 1)
    private static ActiveServerAttack warbanner$tickGateIgnoresEnemySwing(UUID targetUuid) {
        return warbanner$maskEnemySwing(targetUuid);
    }

    /** startAttack repeats the same "target is swinging" refusal on its first line; without this the tick gate fix is moot. */
    @Redirect(method = "startAttack", at = @At(value = "INVOKE",
            target = "Lcom/kingdomcomecombat/combat/ServerCombatState;getAttack(Ljava/util/UUID;)Lcom/kingdomcomecombat/combat/ActiveServerAttack;",
            ordinal = 0), remap = false, require = 1)
    private static ActiveServerAttack warbanner$startIgnoresEnemySwing(UUID targetUuid) {
        return warbanner$maskEnemySwing(targetUuid);
    }

    @Redirect(method = "tickMob", at = @At(value = "INVOKE",
            target = "Lcom/kingdomcomecombat/ai/HumanoidCombatAiProfile;attackDistance()D"), remap = false, require = 1)
    private static double warbanner$roleAttackGate(HumanoidCombatAiProfile profile) {
        if (WARBANNER$currentMob.get() instanceof SoldierEntity soldier) {
            return SoldierEntity.attackGate(soldier.unit, profile.attackDistance());
        }
        return profile.attackDistance();
    }

    /** KCC re-paths straight at the target every tick, fighting SoldierEntity's lane/stand-off steering. */
    @Redirect(method = {"approachAggressively", "maintainCombatDistance", "recoverVanillaMovement"},
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;moveTo(Lnet/minecraft/world/entity/Entity;D)Z"),
            remap = false, require = 1)
    private static boolean warbanner$soldierMovesItself(PathNavigation navigation, Entity target, double speed) {
        if (WARBANNER$currentMob.get() instanceof SoldierEntity) return false;
        return navigation.moveTo(target, speed);
    }

    @Inject(method = "maybeChangeDirection", at = @At("HEAD"), cancellable = true, remap = false, require = 1)
    private static void warbanner$noIdleStanceChurn(Mob mob, HumanoidCombatAiState state, HumanoidCombatAiProfile profile,
                                                    boolean afterAttack, CallbackInfoReturnable<Boolean> cir) {
        if (mob instanceof SoldierEntity && !afterAttack) cir.setReturnValue(false);
    }

    @Inject(method = "maybeChangeDirection", at = @At("RETURN"), remap = false, require = 1)
    private static void warbanner$noStanceLockAfterSwitch(Mob mob, HumanoidCombatAiState state, HumanoidCombatAiProfile profile,
                                                          boolean afterAttack, CallbackInfoReturnable<Boolean> cir) {
        if (mob instanceof SoldierEntity && cir.getReturnValueZ()) {
            state.stanceSwitchLockTicks = 0;
            state.handSwitchCooldownTicks = 0;
        }
    }
}
