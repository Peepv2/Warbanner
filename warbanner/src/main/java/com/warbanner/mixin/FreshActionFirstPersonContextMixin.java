package com.warbanner.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fresh Action 1.5.7 reads is_first_person from Env.context before evaluating
 * player animation controllers. FPM renders the local body through this same
 * entity-render path, so provide the camera state at that point.
 */
@Mixin(targets = "com.antonio.freshaction.molang.Queries", remap = false)
public abstract class FreshActionFirstPersonContextMixin {
    @Inject(
            method = "setEngineVariables(Lcom/antonio/freshaction/molang/Env;)V",
            at = @At("HEAD"),
            remap = false,
            require = 0
    )
    private static void warbanner$setFirstPersonContext(@Coerce Object env, CallbackInfo ci) {
        FreshActionFirstPersonCompat.setFirstPersonContext(env);
    }
}
