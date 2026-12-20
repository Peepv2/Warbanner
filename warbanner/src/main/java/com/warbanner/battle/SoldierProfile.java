package com.warbanner.battle;

import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/**
 * A soldier as a person, independent of whichever entity currently represents him. The id is the soldier entity's UUID
 * (Minecraft already persists that with the entity), so a loaded soldier finds his profile and a dead one keeps his
 * record. Stored in {@link ProfileSavedData}.
 */
public final class SoldierProfile {
    /** Experience needed for each tier: Levy, Trained, Professional, Veteran. The role itself never changes. */
    public static final int[] TIER_XP = {0, 40, 120, 300};
    public static final String[] TIER_NAMES = {"Levy", "Trained", "Professional", "Veteran"};
    /** xp at which veterancy (morale resistance, leadership) reaches 1.0 */
    private static final float VETERANCY_XP = 400f;

    public final UUID id;
    public String name;
    public UnitType unit;
    public UUID owner;           // recruiting player; null for test spawns (these never get a profile)
    public int xp;
    public int kills;
    public boolean alive = true;
    public long created;         // game time when recruited
    public long died = -1;       // game time of death, -1 while alive

    public SoldierProfile(UUID id, String name, UnitType unit, UUID owner, long created) {
        this.id = id; this.name = name; this.unit = unit; this.owner = owner; this.created = created;
    }

    public int tier() {
        int t = 0;
        for (int i = 0; i < TIER_XP.length; i++) if (xp >= TIER_XP[i]) t = i;
        return t;
    }

    /** e.g. "Trained Spearman" */
    public String title() { return TIER_NAMES[tier()] + " " + unit.label; }

    /** 0..1, feeds SoldierEntity.veterancy which Morale already reads. */
    public float veterancy() { return Math.min(1f, xp / VETERANCY_XP); }

    CompoundTag toTag() {
        CompoundTag t = new CompoundTag();
        t.putUUID("Id", id);
        t.putString("Name", name);
        t.putString("Unit", unit.name());
        if (owner != null) t.putUUID("Owner", owner);
        t.putInt("Xp", xp);
        t.putInt("Kills", kills);
        t.putBoolean("Alive", alive);
        t.putLong("Created", created);
        t.putLong("Died", died);
        return t;
    }

    static SoldierProfile fromTag(CompoundTag t) {
        if (!t.hasUUID("Id")) return null;
        SoldierProfile p = new SoldierProfile(t.getUUID("Id"), t.getString("Name"), UnitType.parse(t.getString("Unit")),
                t.hasUUID("Owner") ? t.getUUID("Owner") : null, t.getLong("Created"));
        p.xp = t.getInt("Xp");
        p.kills = t.getInt("Kills");
        p.alive = !t.contains("Alive") || t.getBoolean("Alive");
        p.died = t.contains("Died") ? t.getLong("Died") : -1;
        return p;
    }
}
