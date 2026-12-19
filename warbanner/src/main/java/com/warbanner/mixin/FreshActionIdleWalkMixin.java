package com.warbanner.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fresh Action 1.5.7 keeps first_person_walk weighted while its distance-based
 * animation clock is stopped. That leaves the last bob frame held when idle.
 * Skip only that one first-person walking animation while the local player is
 * stationary; all other poses and actual movement remain Fresh Action-owned.
 */
@Mixin(targets = "com.antonio.freshaction.runtime.Animator", remap = false)
public abstract class FreshActionIdleWalkMixin {
    @Inject(
            method = "play(Lcom/antonio/freshaction/molang/Env;Lcom/antonio/freshaction/runtime/EntityState;Ljava/lang/String;DLjava/util/Map;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0
    )
    private static void warbanner$clearHeldIdleWalkPose(
            @Coerce Object env,
            @Coerce Object state,
            String animationName,
            double weight,
            @Coerce Object instances,
            CallbackInfo ci
    ) {
        if ("first_person_walk".equals(animationName)
                && FreshActionFirstPersonCompat.isStandingStill(env)) {
            ci.cancel();
        }
    }
}
