package com.warbanner.mixin;

import com.kingdomcomecombat.ai.HumanoidCombatAiProfile;
import com.kingdomcomecombat.ai.HumanoidCombatAiProfiles;
import com.warbanner.battle.UnitType;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * KCC stores AI profiles by entity type, but WarBanner has four infantry roles
 * sharing one entity type. Give each soldier a role-tuned view of its sampled
 * KCC profile without changing KCC's global profile or player combat.
 */
@Mixin(targets = "com.kingdomcomecombat.ai.HumanoidCombatAiTicker", remap = false)
public abstract class KccSoldierRoleProfileMixin {
    @Redirect(
            method = "tickMob",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/kingdomcomecombat/ai/HumanoidCombatAiProfiles;getProfile(Lnet/minecraft/world/entity/LivingEntity;)Lcom/kingdomcomecombat/ai/HumanoidCombatAiProfile;"
            ),
            remap = false,
            require = 1
    )
    private static HumanoidCombatAiProfile warbanner$roleSpecificProfile(LivingEntity entity) {
        HumanoidCombatAiProfile base = HumanoidCombatAiProfiles.getProfile(entity);
        if (base == null || !(entity instanceof SoldierEntity soldier)) return base;

        int interval;
        double desire, blockChance, perfectBlockChance;
        switch (soldier.unit) {
            case SHIELDMAN -> { interval = 13; desire = 0.86; blockChance = 0.58; perfectBlockChance = 0.18; }
            case SPEARMAN -> { interval = 13; desire = 0.84; blockChance = 0.20; perfectBlockChance = 0.16; }
            case PIKEMAN -> { interval = 15; desire = 0.80; blockChance = 0.18; perfectBlockChance = 0.14; }
            case SWORDSMAN -> { interval = 14; desire = 0.80; blockChance = 0.28; perfectBlockChance = 0.20; }
            default -> {
                interval = base.minAttackIntervalTicks();
                desire = base.attackDesirePerHalfSecond();
                blockChance = base.blockChance();
                perfectBlockChance = base.perfectBlockChance();
            }
        }

        return new HumanoidCombatAiProfile(
                interval,
                desire,
                blockChance,
                perfectBlockChance,
                base.comboLevel(),
                base.comboPlanChance(),
                base.dodgeChance(),
                base.aiLevel(),
                base.staminaMax(),
                base.staminaRegenPerTick(),
                base.attackAnimationSpeed(),
                base.attackStartupSlowdown(),
                base.toughness(),
                base.wornArmorDurabilityMultiplier(),
                base.followUpAttackChance(),
                base.maxFollowUpAttacks(),
                base.keepDistance(),
                base.requiresWeapon(),
                base.combatEnterDistance(),
                base.attackDistance(),
                base.minDistance(),
                base.approachDistance(),
                base.exhaustedRetreatDistance()
        );
    }
}
