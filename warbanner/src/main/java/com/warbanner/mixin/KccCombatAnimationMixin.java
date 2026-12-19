package com.warbanner.mixin;

import com.kingdomcomecombat.combat.CombatDirection;
import com.warbanner.battle.CombatModeState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Final client-side guard for KCC's local attack animations. KCC input can reach
 * these methods through normal clicks, buffered attacks, and combo continuation.
 * Remote-player animation methods are deliberately left untouched.
 */
@Mixin(targets = "com.kingdomcomecombat.client.animation.CombatAnimationClient", remap = false)
public abstract class KccCombatAnimationMixin {
    @Inject(
            method = "playAttack(Lcom/kingdomcomecombat/combat/CombatDirection;ZI)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0
    )
    private static void warbanner$requireModeForAttack(
            CombatDirection direction, boolean chained, int fadeTicks, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !CombatModeState.isActive(player.getUUID())) ci.cancel();
    }

    @Inject(
            method = "playComboAttack(Ljava/lang/String;Lcom/kingdomcomecombat/combat/CombatDirection;ZZI)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0
    )
    private static void warbanner$requireModeForCombo(
            String animationName, CombatDirection direction, boolean chained,
            boolean transition, int fadeTicks, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !CombatModeState.isActive(player.getUUID())) ci.cancel();
    }

    @Inject(
            method = "playAttackTransitionPreview(Lcom/kingdomcomecombat/combat/CombatDirection;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0
    )
    private static void warbanner$requireModeForAttackPreview(CombatDirection direction, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !CombatModeState.isActive(player.getUUID())) ci.cancel();
    }

    @Inject(
            method = "playBlock(ILcom/kingdomcomecombat/combat/CombatDirection;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0
    )
    private static void warbanner$requireModeForBlock(int blockType, CombatDirection direction, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !CombatModeState.isActive(player.getUUID())) ci.cancel();
    }

    @Inject(
            method = "playStance(Lcom/kingdomcomecombat/combat/CombatDirection;)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0
    )
    private static void warbanner$requireModeForStance(CombatDirection direction, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !CombatModeState.isActive(player.getUUID())) ci.cancel();
    }
}
