package com.warbanner.mixin;

import com.kingdomcomecombat.combat.ActiveServerAttack;
import com.kingdomcomecombat.combat.ServerCombatState;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.UUID;

/**
 * KCC normally pauses an AI attack whenever its target is currently performing
 * an attack. That creates a turn-taking bottleneck in WarBanner formations:
 * front-line soldiers spend most of the fight waiting for the opposing soldier's
 * entire animation to finish. Keep KCC's self-attack lookup intact, but allow
 * opposing WarBanner soldiers to exchange attacks during overlapping swings.
 */
@Mixin(targets = "com.kingdomcomecombat.ai.HumanoidCombatAiTicker", remap = false)
public abstract class KccSoldierAttackFlowMixin {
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
    private static ActiveServerAttack warbanner$allowAttackDuringEnemySwing(
            UUID targetUuid,
            Mob attacker
    ) {
        LivingEntity target = attacker.getTarget();
        if (attacker instanceof SoldierEntity warbannerAttacker
                && target instanceof SoldierEntity warbannerTarget
                && warbannerAttacker.team != warbannerTarget.team
                && target.getUUID().equals(targetUuid)) {
            return null;
        }
        return ServerCombatState.getAttack(targetUuid);
    }
}
