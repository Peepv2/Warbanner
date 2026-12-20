package com.warbanner.mixin;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * KCC writes armor durability with setDamageValue, which does not break an item
 * when it reaches max durability. Preserve KCC's damage calculation, then use
 * the normal equipment-break event and remove the depleted soldier armor.
 */
@Mixin(targets = "com.kingdomcomecombat.collision.ServerHitDetectionSystem", remap = false)
public abstract class KccSoldierArmorBreakMixin {
    private static final ThreadLocal<LivingEntity> CURRENT_ARMOR_TARGET = new ThreadLocal<>();

    @Inject(method = "applyArmorReductionAndDurability", at = @At("HEAD"), remap = false, require = 0)
    private static void warbanner$captureArmorTarget(
            LivingEntity attacker,
            LivingEntity target,
            CallbackInfoReturnable<Object> cir
    ) {
        if (target instanceof SoldierEntity) {
            CURRENT_ARMOR_TARGET.set(target);
        } else {
            CURRENT_ARMOR_TARGET.remove();
        }
    }

    @Inject(method = "applyArmorReductionAndDurability", at = @At("RETURN"), remap = false, require = 0)
    private static void warbanner$clearArmorTarget(
            LivingEntity attacker,
            LivingEntity target,
            CallbackInfoReturnable<Object> cir
    ) {
        CURRENT_ARMOR_TARGET.remove();
    }

    @Redirect(
            method = "damageArmorDurability",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/item/ItemStack;setDamageValue(I)V"
            ),
            remap = false,
            require = 0
    )
    private static void warbanner$breakDepletedSoldierArmor(ItemStack stack, int damage) {
        stack.setDamageValue(damage);
        LivingEntity target = CURRENT_ARMOR_TARGET.get();
        if (!(target instanceof SoldierEntity) || stack.getDamageValue() < stack.getMaxDamage()) {
            return;
        }

        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (target.getItemBySlot(slot) == stack) {
                target.sendEquipmentBreakStatus(stack.getItem(), slot);
                target.setItemSlot(slot, ItemStack.EMPTY);
                return;
            }
        }
    }
}
