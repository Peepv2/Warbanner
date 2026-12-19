package com.warbanner.mixin;

import com.warbanner.battle.CombatModeState;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/** KCC lock-on starts its combat stance; keep that behavior behind the same explicit mode toggle. */
@Mixin(targets = "com.kingdomcomecombat.client.lockon.LockOnState", remap = false)
public abstract class KccLockOnModeMixin {
    @Inject(method = "lock(Ljava/util/UUID;ILcom/kingdomcomecombat/client/lockon/LockOnState$Mode;)V",
            at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void warbanner$requireCombatMode(UUID targetUuid, int targetEntityId, Object mode, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !CombatModeState.isActive(minecraft.player.getUUID())) ci.cancel();
    }
}
