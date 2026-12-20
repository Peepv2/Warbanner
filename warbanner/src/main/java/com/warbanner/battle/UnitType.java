package com.warbanner.battle;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.Locale;

/**
 * Unit definitions. Equipment is real item stacks, so combat reads vanilla attributes from them and armor/weapon
 * mods work automatically. Kept as an enum for now; the fields map 1:1 onto a future data-driven (JSON) format.
 */
public enum UnitType {
    //          name         role           hp  speed dmg  reach spacing leash int  main            off           chest                    legs                       shield antiCav
    SWORDSMAN("Swordsman", Role.INFANTRY, 20, 0.26, 1.0, 2.2, 1.70, 1.10, 16, Items.WOODEN_SWORD, null, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, false, 0),
    SHIELDMAN("Shieldman", Role.INFANTRY, 26, 0.22, 0.9, 2.2, 1.50, 0.85, 20, Items.WOODEN_SWORD, Items.SHIELD, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, true, 0),
    SPEARMAN("Spearman", Role.INFANTRY, 20, 0.25, 0.8, 3.0, 1.95, 0.85, 22, Items.WOODEN_SWORD, null, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, false, 2.5),
    PIKEMAN("Pikeman", Role.INFANTRY, 22, 0.21, 0.8, 3.8, 1.95, 0.85, 28, Items.WOODEN_SWORD, null, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, false, 3.0);

    public enum Role { INFANTRY, RANGED, CAVALRY, SIEGE }

    public final String label;
    public final Role role;
    public final float health;
    public final double speed, damageMul, reach, combatSpacing, combatLeash;
    public final int attackInterval;
    public final Item mainHand, offHand, chest, legs;
    public final boolean shielded;
    public final double antiCavalryMul;   // 0 = none

    UnitType(String label, Role role, float health, double speed, double damageMul, double reach, double combatSpacing, double combatLeash, int attackInterval,
             Item mainHand, Item offHand, Item chest, Item legs, boolean shielded, double antiCavalryMul) {
        this.label = label; this.role = role; this.health = health; this.speed = speed; this.damageMul = damageMul;
        this.reach = reach; this.combatSpacing = combatSpacing; this.combatLeash = combatLeash; this.attackInterval = attackInterval; this.mainHand = mainHand; this.offHand = offHand;
        this.chest = chest; this.legs = legs; this.shielded = shielded; this.antiCavalryMul = antiCavalryMul;
    }

    public Item icon() { return mainHand; }

    public static UnitType parse(String s) {
        for (UnitType u : values()) if (u.name().equals(s.toUpperCase(Locale.ROOT))) return u;
        return SWORDSMAN;
    }
}
