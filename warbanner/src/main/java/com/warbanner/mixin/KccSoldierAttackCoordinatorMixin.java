package com.warbanner.mixin;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * KCC's global attack-turn coordinator allows only one mob to attack a target
 * at a time. That is useful for ordinary mobs but makes a formed WarBanner line
 * wait in a queue instead of fighting. Formation lanes already distribute
 * WarBanner attackers around their target, so let opposing soldiers take turns
 * through KCC's normal active-attack, stamina, and hit-detection rules.
 */
@Mixin(targets = "com.kingdomcomecombat.ai.AiAttackCoordinator", remap = false)
public abstract class KccSoldierAttackCoordinatorMixin {
    @Inject(method = "canStartAttack", at = @At("HEAD"), cancellable = true, remap = false, require = 1)
    private static void warbanner$allowFormationAttackers(
            Mob attacker,
            LivingEntity target,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (attacker instanceof SoldierEntity soldier
                && target instanceof SoldierEntity enemy
                && soldier.team != enemy.team) {
            cir.setReturnValue(true);
        }
    }
}
