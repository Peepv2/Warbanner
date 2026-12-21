package com.warbanner.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Access to KCC's per-entity stamina recovery delay. */
@Mixin(targets = "com.kingdomcomecombat.stamina.StaminaState", remap = false)
public interface KccStaminaStateAccessor {
    @Accessor("regenDelayTicks")
    void warbanner$setRegenDelayTicks(int ticks);
}
