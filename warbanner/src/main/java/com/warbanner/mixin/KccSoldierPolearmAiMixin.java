package com.warbanner.mixin;

import com.kingdomcomecombat.ai.HumanoidCombatAiProfile;
import com.kingdomcomecombat.ai.HumanoidCombatAiState;
import com.warbanner.battle.UnitType;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps KCC's combat decisions and hit detection, but lets WarBanner's tactical
 * controller own polearm spacing. Also restores the upward attack direction
 * that KCC's generic polearm AI otherwise removes.
 */
@Mixin(targets = "com.kingdomcomecombat.ai.HumanoidCombatAiTicker", remap = false)
public abstract class KccSoldierPolearmAiMixin {
    private static boolean warbanner$isPolearmSoldier(Mob mob) {
        if (!(mob instanceof SoldierEntity soldier)) return false;
        return soldier.unit == UnitType.SPEARMAN || soldier.unit == UnitType.PIKEMAN;
    }

    /**
     * KCC's aggressive approach writes a direct path to the target every AI
     * decision. That fights SoldierEntity's reach-aware spacing and causes
     * polearm users to walk into point-blank range.
     */
    @Inject(method = "approachAggressively", at = @At("HEAD"), cancellable = true, remap = false, require = 1)
    private static void warbanner$useTacticalPolearmMovement(
            Mob mob,
            LivingEntity target,
            HumanoidCombatAiProfile profile,
            HumanoidCombatAiState state,
            CallbackInfo ci
    ) {
        if (!warbanner$isPolearmSoldier(mob)) return;
        mob.getNavigation().stop();
        ci.cancel();
    }

    /**
     * KCC normally rejects UP for every polearm. WarBanner's spear and halberd
     * definitions provide an explicit upward move, so don't apply that
     * blanket restriction to our soldiers.
     */
    @Redirect(
            method = "tickMob",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/kingdomcomecombat/combat/CombatItemUtil;isPolearm(Lnet/minecraft/world/item/ItemStack;)Z"
            ),
            remap = false,
            require = 1
    )
    private static boolean warbanner$allowPolearmUpDirectionInTick(Mob mob, ItemStack stack) {
        return !warbanner$isPolearmSoldier(mob)
                && com.kingdomcomecombat.combat.CombatItemUtil.isPolearm(stack);
    }

    /** Give KCC's attack gate the actual reach of this soldier's polearm. */
    @Redirect(
            method = "tickMob",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/kingdomcomecombat/ai/HumanoidCombatAiProfile;attackDistance()D"
            ),
            remap = false,
            require = 1
    )
    private static double warbanner$usePolearmReachForAttackGate(
            Mob mob,
            HumanoidCombatAiProfile profile
    ) {
        if (warbanner$isPolearmSoldier(mob)) {
            return ((SoldierEntity) mob).unit.reach;
        }
        return profile.attackDistance();
    }

    /**
     * KCC's direction picker uses only LEFT/RIGHT/DOWN for polearms. Let
     * WarBanner soldiers use all four directions because their weapon data
     * supplies the corresponding UP animation.
     */
    @Redirect(
            method = "maybeChangeDirection",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/kingdomcomecombat/combat/CombatItemUtil;isPolearm(Lnet/minecraft/world/item/ItemStack;)Z"
            ),
            remap = false,
            require = 1
    )
    private static boolean warbanner$allowPolearmUpDirectionInPicker(
            Mob mob,
            HumanoidCombatAiState state,
            HumanoidCombatAiProfile profile,
            boolean afterAttack,
            ItemStack stack
    ) {
        return !warbanner$isPolearmSoldier(mob)
                && com.kingdomcomecombat.combat.CombatItemUtil.isPolearm(stack);
    }
}
