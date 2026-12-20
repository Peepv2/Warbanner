package com.warbanner.mixin;

import com.kingdomcomecombat.combat.ActiveServerAttack;
import com.kingdomcomecombat.combat.CombatDirection;
import com.kingdomcomecombat.equipment.EquipmentCombatAttributesRegistry;
import com.kingdomcomecombat.stamina.ServerStaminaState;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * KCC's profile-based mob block path ignores the result of its stamina payment.
 * Reject an unperfect block when KCC could not deduct its stamina cost.
 */
@Mixin(targets = "com.kingdomcomecombat.collision.ServerHitDetectionSystem", remap = false)
public abstract class KccSoldierExhaustionMixin {
    private static final Logger LOG = LoggerFactory.getLogger("warbanner/mixin");
    private static final String BLOCK_METHOD =
            "tryBlockExternal(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/entity/LivingEntity;"
                    + "Lnet/minecraft/world/entity/LivingEntity;"
                    + "Lcom/kingdomcomecombat/combat/CombatDirection;FZZZ)"
                    + "Lcom/kingdomcomecombat/collision/ServerHitDetectionSystem$BlockResult;";
    private static final ThreadLocal<Double> STAMINA_AT_BLOCK_START = new ThreadLocal<>();
    private static volatile Object NONE_BLOCK_RESULT;
    private static volatile Method PERFECT_ACCESSOR;

    @Shadow(remap = false)
    private static double attackImpact(LivingEntity attacker, ActiveServerAttack attack) { throw new AssertionError(); }

    @Shadow(remap = false)
    private static double blockImpactMitigation(LivingEntity blocker) { throw new AssertionError(); }

    @Inject(method = BLOCK_METHOD, at = @At("HEAD"), remap = false, require = 1)
    private static void warbanner$captureSoldierStamina(
            ServerLevel world,
            LivingEntity attacker,
            LivingEntity target,
            CombatDirection direction,
            float amount,
            boolean shieldOnly,
            boolean perfectOnly,
            boolean directionAgnosticPerfect,
            CallbackInfo ci
    ) {
        if (target instanceof SoldierEntity) {
            STAMINA_AT_BLOCK_START.set(ServerStaminaState.getCurrent(target));
        }
    }

    @Inject(method = BLOCK_METHOD, at = @At("RETURN"), cancellable = true, remap = false, require = 1)
    private static void warbanner$denyUnpaidSoldierBlock(
            ServerLevel world,
            LivingEntity attacker,
            LivingEntity target,
            CombatDirection direction,
            float amount,
            boolean shieldOnly,
            boolean perfectOnly,
            boolean directionAgnosticPerfect,
            CallbackInfoReturnable<Object> cir
    ) {
        if (!(target instanceof SoldierEntity)) return;
        Double staminaAtStart = STAMINA_AT_BLOCK_START.get();
        STAMINA_AT_BLOCK_START.remove();
        Object result = cir.getReturnValue();
        if (staminaAtStart == null || result == null || isPerfectBlock(result)) return;

        double staminaAfter = ServerStaminaState.getCurrent(target);
        if (staminaAtStart - staminaAfter < 0.0001D) {
            Object none = noneBlockResult();
            if (none != null) cir.setReturnValue(none);
        }
    }


    @Inject(method = "tryBlock", at = @At("RETURN"), cancellable = true, remap = false, require = 1)
    private static void warbanner$denyUnaffordableActiveBlock(
            ServerLevel world,
            LivingEntity attacker,
            LivingEntity target,
            ActiveServerAttack attack,
            CallbackInfoReturnable<Object> cir
    ) {
        if (!(target instanceof SoldierEntity)) return;
        Object result = cir.getReturnValue();
        if (result == null || isPerfectBlock(result)) return;

        double blockCost = attackImpact(attacker, attack)
                * (1.0 - blockImpactMitigation(target))
                * EquipmentCombatAttributesRegistry.armorStaminaCostMultiplier(target);
        if (!ServerStaminaState.hasAtLeast(target, blockCost)) {
            Object none = noneBlockResult();
            if (none != null) cir.setReturnValue(none);
        }
    }

    private static boolean isPerfectBlock(Object result) {
        try {
            Method accessor = PERFECT_ACCESSOR;
            if (accessor == null) {
                accessor = result.getClass().getDeclaredMethod("perfect");
                accessor.setAccessible(true);
                PERFECT_ACCESSOR = accessor;
            }
            return Boolean.TRUE.equals(accessor.invoke(result));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            LOG.error("WarBanner: could not inspect KCC block result; stamina block patch is inactive", ex);
            return true;
        }
    }

    private static Object noneBlockResult() {
        Object cached = NONE_BLOCK_RESULT;
        if (cached != null) return cached;
        try {
            Class<?> resultType = Class.forName(
                    "com.kingdomcomecombat.collision.ServerHitDetectionSystem$BlockResult",
                    true,
                    KccSoldierExhaustionMixin.class.getClassLoader()
            );
            Field field = resultType.getDeclaredField("NONE");
            field.setAccessible(true);
            cached = field.get(null);
            NONE_BLOCK_RESULT = cached;
            return cached;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            LOG.error("WarBanner: could not resolve KCC's empty block result; stamina block patch is inactive", ex);
            return null;
        }
    }
}
