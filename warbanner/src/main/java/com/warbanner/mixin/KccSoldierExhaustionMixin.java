package com.warbanner.mixin;

import com.kingdomcomecombat.combat.CombatDirection;
import com.kingdomcomecombat.stamina.ServerStaminaState;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.reflect.Field;

/**
 * KCC's profile-based mob block path ignores the result of its stamina payment.
 * Prevent soldiers that entered a block at zero stamina from getting a free block.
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

    private KccSoldierExhaustionMixin() {}

    @Inject(method = BLOCK_METHOD, at = @At("HEAD"), remap = false, require = 0)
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

    @Inject(method = BLOCK_METHOD, at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private static void warbanner$denyFreeBlockWhenExhausted(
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
        if (staminaAtStart == null || staminaAtStart > 0.5D || cir.getReturnValue() == null) return;
        Object none = noneBlockResult();
        if (none != null) cir.setReturnValue(none);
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
            LOG.error("WarBanner: could not resolve KCC's empty block result; exhausted-block patch is inactive", ex);
            return null;
        }
    }
}
