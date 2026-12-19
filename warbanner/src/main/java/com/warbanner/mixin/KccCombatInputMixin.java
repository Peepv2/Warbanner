package com.warbanner.mixin;

import com.warbanner.battle.CombatModeState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** KCC's custom attack entry point does not itself require lock-on. */
@Mixin(targets = "com.kingdomcomecombat.client.input.CombatInputClient", remap = false)
public abstract class KccCombatInputMixin {
    @Inject(
            method = "startCustomAttack(Lnet/minecraft/client/Minecraft;Lcom/kingdomcomecombat/combat/CombatDirection;Z)V",
            at = @At("HEAD"),
            cancellable = true,
            remap = false,
            require = 0
    )
    private static void warbanner$requireCombatMode(CallbackInfo ci) {
        Player player = Minecraft.getInstance().player;
        if (player == null || !CombatModeState.isActive(player.getUUID())) ci.cancel();
    }
}
