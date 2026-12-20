package com.warbanner.battle;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;

/**
 * Optional equipment sets from other mods (Epic Knights and its addons). Items are looked up by registry id at the
 * moment a kit is applied; any id that is not installed is skipped and the unit's baseline item is kept, so a
 * missing mod never breaks anything. KCC remains responsible for weapon combat and animation behavior. Optional
 * armor kits may add headgear, but faction identity is never represented by dyed helmets.
 */
public enum Kit {
    VANILLA("Vanilla", null, false),
    KCC_LEVY("KCC Levy", "kingdom_come_combat", false),
    MEDIEVAL_ARMS("Medieval Arms", "medievalarms", false),
    KNIGHTS("Epic Knights", "magistuarmory", false),
    KNIGHTS_HELM("Epic Knights + helms", "magistuarmory", true),
    DARK_AGES("Dark Ages", "darkagesarmory", false),
    DARK_AGES_HELM("Dark Ages + helms", "darkagesarmory", true),
    SLAVIC("Slavic", "slavicarmory", false),
    SLAVIC_HELM("Slavic + helms", "slavicarmory", true);

    public final String label;
    public final String modId;
    public final boolean helms;

    Kit(String label, String modId, boolean helms) { this.label = label; this.modId = modId; this.helms = helms; }

    public boolean available() { return modId == null || ModList.get().isLoaded(modId); }

    public static Kit parse(String s) {
        for (Kit k : values()) if (k.name().equalsIgnoreCase(s)) return k;
        return VANILLA;
    }

    /** First id in the list that exists in the item registry, else null. */
    static Item first(String... ids) {
        for (String id : ids) {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl == null) continue;
            Item it = BuiltInRegistries.ITEM.getOptional(rl).orElse(null);
            if (it != null && it != Items.AIR) return it;
        }
        return null;
    }

    private static String[] ek(String... n) {
        String[] o = new String[n.length];
        for (int i = 0; i < n.length; i++) o[i] = "magistuarmory:" + n[i];
        return o;
    }

    private static String[] ns(String ns, String... n) {
        String[] o = new String[n.length];
        for (int i = 0; i < n.length; i++) o[i] = ns + ":" + n[i];
        return o;
    }

    private static String[] cat(String[] a, String[] b) {
        String[] o = new String[a.length + b.length];
        System.arraycopy(a, 0, o, 0, a.length);
        System.arraycopy(b, 0, o, a.length, b.length);
        return o;
    }

    private String[] ids(UnitType u, String slot) {
        boolean ek = modId != null && modId.equals("magistuarmory");
        boolean dark = "darkagesarmory".equals(modId), slav = "slavicarmory".equals(modId);
        boolean medieval = "medievalarms".equals(modId);
        boolean kcc = "kingdom_come_combat".equals(modId);
        switch (slot) {
            case "main":
                if (kcc) return switch (u) {
                    case SWORDSMAN -> ns("kingdom_come_combat", "wooden_longsword");
                    case SHIELDMAN -> ns("kingdom_come_combat", "copper_fighting_mace");
                    case SPEARMAN -> cat(ns("medievalarms", "spear"), ns("kingdom_come_combat", "copper_poleaxe"));
                    case PIKEMAN -> ns("kingdom_come_combat", "copper_poleaxe");
                };
                if (medieval) return switch (u) {
                    case SWORDSMAN -> ns("medievalarms", "longsword");
                    case SHIELDMAN -> ns("medievalarms", "mace");
                    case SPEARMAN -> ns("medievalarms", "spear");
                    case PIKEMAN -> ns("medievalarms", "halberd");
                };
                return switch (u) {
                    case SWORDSMAN -> slav ? ek("iron_katzbalger", "iron_shortsword") : ek("iron_bastardsword", "iron_shortsword");
                    case SHIELDMAN -> ek("iron_shortsword", "iron_katzbalger");
                    case SPEARMAN -> ek("iron_guisarme", "iron_ranseur", "iron_ahlspiess");
                    case PIKEMAN -> ek("iron_pike");
                };
            case "off":
                if (kcc) return u == UnitType.SHIELDMAN
                        ? ns("kingdom_come_combat", "medium_shield") : new String[0];
                return u == UnitType.SHIELDMAN
                        ? (ek ? ek("iron_heatershield", "iron_kiteshield", "iron_roundshield") : ek("iron_roundshield", "iron_heatershield"))
                        : new String[0];
            case "head": {
                if (dark) return ns("darkagesarmory", "bandenhelm", "coppergate_helmet", "broa_helmet");
                if (slav) return ns("slavicarmory", "nikolskoe_helmet", "gnezdovo_helmet", "eastern_kettlehat");
                return switch (u) {
                    case SWORDSMAN -> cat(ns("epicknights_open_helms", "open_german_bascinet_helmet"), ek("chainmail_helmet"));
                    case SHIELDMAN -> cat(ns("epicknights_open_helms", "open_savoyard_helmet"), ek("norman_helmet"));
                    case SPEARMAN -> cat(ns("epicknights_open_helms", "open_two_eye_sallet_helmet"), ek("chainmail_helmet"));
                    case PIKEMAN -> cat(ns("epicknights_open_helms", "open_maximilian_helmet_helmet"), ek("maximilian_helmet"));
                };
            }
            case "chest":
                if (kcc || medieval) return new String[0];
                if (dark) return ns("darkagesarmory", "byrnie_chestplate");
                if (slav) return ns("slavicarmory", "lamellar_mail_chestplate", "rus_chainmail_chestplate");
                return switch (u) {
                    case SHIELDMAN -> ek("platemail_chestplate", "knight_chestplate");
                    case PIKEMAN -> ek("gothic_chestplate", "platemail_chestplate");
                    default -> ek("chainmail_chestplate");
                };
            case "legs":
                if (kcc || medieval || dark || slav) return new String[0];
                return switch (u) {
                    case SHIELDMAN -> ek("platemail_leggings");
                    case PIKEMAN -> ek("gothic_leggings", "platemail_leggings");
                    default -> ek("chainmail_leggings");
                };
            default: // feet
                if (kcc || medieval) return new String[0];
                if (dark) return ns("darkagesarmory", "byrnie_boots");
                if (slav) return ns("slavicarmory", "lamellar_mail_boots", "rus_chainmail_boots");
                return switch (u) {
                    case SHIELDMAN -> ek("platemail_boots");
                    case PIKEMAN -> ek("gothic_boots", "platemail_boots");
                    default -> ek("chainmail_boots");
                };
        }
    }

    /** Re-equips a soldier. Call after applyUnit(); anything the kit lacks stays as applyUnit set it. */
    public void apply(SoldierEntity s, UnitType u) {
        if (this == VANILLA || !available()) return;
        set(s, EquipmentSlot.MAINHAND, first(ids(u, "main")));
        if (u == UnitType.SHIELDMAN) {
            Item shield = first(ids(u, "off"));
            set(s, EquipmentSlot.OFFHAND, shield != null ? shield : Items.SHIELD);
        }
        set(s, EquipmentSlot.CHEST, first(ids(u, "chest")));
        set(s, EquipmentSlot.LEGS, first(ids(u, "legs")));
        set(s, EquipmentSlot.FEET, first(ids(u, "feet")));
        if (helms) set(s, EquipmentSlot.HEAD, first(ids(u, "head")));
        for (EquipmentSlot e : EquipmentSlot.values()) s.setDropChance(e, 0f);
    }

    private static void set(SoldierEntity s, EquipmentSlot slot, Item it) {
        if (it == null) return;
        ItemStack desired = new ItemStack(it);
        ItemStack current = s.getItemBySlot(slot);
        if (current.getCount() != desired.getCount()
                || !ItemStack.isSameItemSameComponents(current, desired)) {
            s.setItemSlot(slot, desired);
        }
    }
}
