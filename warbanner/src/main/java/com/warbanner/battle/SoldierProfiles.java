package com.warbanner.battle;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;

import java.util.UUID;

/**
 * Service for soldier identity: creates a profile when a player recruits a man, reconnects a loaded soldier to his
 * profile, awards experience for kills and records deaths. Test spawns (/battle spawn, no owner) get no profile.
 *
 * Experience only feeds the existing veterancy hook (Morale reads it); it does not change combat numbers.
 */
public final class SoldierProfiles {
    static final int XP_PER_KILL = 12;

    // First names and bynames are placeholders in code for now; the roadmap wants these data-driven.
    private static final String[] FIRST = {"Aldric", "Berold", "Cedric", "Dunstan", "Edmund", "Godric", "Hartwin", "Ivo",
            "Jorund", "Leofric", "Osric", "Piers", "Radulf", "Siward", "Thurstan", "Ulric", "Wulfric", "Aldous", "Bertram",
            "Conrad", "Dietrich", "Eadric", "Fulk", "Gerhard", "Hugh", "Leopold", "Matthias", "Rainer", "Walter", "Gilbert"};
    private static final String[] BY = {"Ashdown", "Blackwood", "Carter", "Dunmore", "Eastfield", "Fletcher", "Greaves",
            "Holloway", "Ironside", "Kettle", "Marsh", "Northcott", "Oakley", "Pike", "Ravensworth", "Smith", "Thatcher",
            "Underhill", "Wainwright", "Yeoman", "Brandt", "Falk", "Hartmann", "Keller", "Roth", "Voss", "Weber", "Stein"};

    private SoldierProfiles() {}

    /** Called when a recruited soldier is created, before he is added to the world. */
    public static void onRecruited(MinecraftServer server, SoldierEntity s, UnitType unit, UUID owner) {
        if (server == null || owner == null) return;
        RandomSource r = s.getRandom();
        String name = FIRST[r.nextInt(FIRST.length)] + " " + BY[r.nextInt(BY.length)];
        SoldierProfile p = new SoldierProfile(s.getUUID(), name, unit, owner, s.level().getGameTime());
        ProfileSavedData.get(server).add(p);
        s.setCustomName(Component.literal(name));
        s.profileApplied = true;
    }

    /** Reconnects a soldier loaded from disk to his profile (name and veterancy). */
    public static void attach(MinecraftServer server, SoldierEntity s) {
        SoldierProfile p = ProfileSavedData.get(server).find(s.getUUID());
        if (p == null) return;
        apply(s, p);
    }

    /** Backfills soldiers from worlds created before profiles existed, using their saved squad owner. */
    public static void ensureForSquad(MinecraftServer server, SoldierEntity s, Squad squad) {
        if (server == null || squad.owner == null) return;
        ProfileSavedData data = ProfileSavedData.get(server);
        SoldierProfile p = data.find(s.getUUID());
        if (p == null) {
            RandomSource r = s.getRandom();
            String name = FIRST[r.nextInt(FIRST.length)] + " " + BY[r.nextInt(BY.length)];
            p = new SoldierProfile(s.getUUID(), name, squad.unit, squad.owner, s.level().getGameTime());
            data.add(p);
        }
        apply(s, p);
    }

    private static void apply(SoldierEntity s, SoldierProfile p) {
        s.profileApplied = true;
        if (!p.alive) return;
        s.veterancy = p.veterancy();
        if (!s.hasCustomName()) s.setCustomName(Component.literal(p.name));
    }

    /** Records a death and credits the killer, if the killer was a soldier with a profile. */
    public static void onDeath(SoldierEntity dead, DamageSource source) {
        MinecraftServer server = dead.getServer();
        if (server == null) return;
        ProfileSavedData data = ProfileSavedData.get(server);
        SoldierProfile p = data.find(dead.getUUID());
        if (p != null && p.alive) {
            p.alive = false;
            p.died = dead.level().getGameTime();
            data.setDirty();
        }
        Entity killer = source.getEntity();
        if (killer instanceof SoldierEntity ks) {
            SoldierProfile kp = data.find(ks.getUUID());
            if (kp != null && kp.alive) {
                kp.kills++;
                kp.xp += XP_PER_KILL;
                ks.veterancy = kp.veterancy();
                data.setDirty();
            }
        }
    }
}
