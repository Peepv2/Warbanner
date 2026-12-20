package com.warbanner.mixin;

import com.kingdomcomecombat.client.lockon.LockOnState;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * KCC handles left-clicks in its own end-of-tick input loop, including clicks on
 * empty air. Bypass that handler entirely unless the local player is in one of
 * the two intentional combat modes; Minecraft then owns the ordinary click.
 */
@Mixin(targets = "com.kingdomcomecombat.client.input.CombatInputClient", remap = false)
public abstract class KccCombatInputMixin {
    private static boolean warbanner$isCombatModeActive() {
        return Minecraft.getInstance().player != null
                && LockOnState.locked
                && (LockOnState.isHardLocked() || LockOnState.isSoftLocked());
    }

    @Inject(
            method = "handleLeftClickAttack(Lnet/minecraft/client/Minecraft;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1
    )
    private static void warbanner$leaveVanillaClicksAlone(Minecraft minecraft, CallbackInfo ci) {
        if (!warbanner$isCombatModeActive()) ci.cancel();
    }

    @Inject(
            method = "startCustomAttack(Lnet/minecraft/client/Minecraft;Lcom/kingdomcomecombat/combat/CombatDirection;Z)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 1
    )
    private static void warbanner$blockBufferedAttackOutsideMode(
            Minecraft minecraft, com.kingdomcomecombat.combat.CombatDirection direction,
            boolean chained, CallbackInfo ci) {
        if (!warbanner$isCombatModeActive()) ci.cancel();
    }
}
