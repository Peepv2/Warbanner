package com.warbanner.client;

import com.warbanner.battle.Formation;
import com.warbanner.net.SquadInfo;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Client-side mirror of squad snapshots plus the local selection. No Minecraft client imports on purpose. */
public class ClientState {
    public static volatile List<SquadInfo> squads = new ArrayList<>();
    public static final Set<Integer> selected = new LinkedHashSet<>();

    public static void setSquads(List<SquadInfo> list) {
        squads = list;
        selected.removeIf(id -> list.stream().noneMatch(s -> s.id() == id && s.mine()));
    }

    /** Optimistic local update so the HUD reacts instantly; the next server sync overwrites it. */
    public static void localFormation(Collection<Integer> ids, int f) {
        List<SquadInfo> out = new ArrayList<>();
        for (SquadInfo s : squads)
            out.add(!ids.contains(s.id()) ? s : new SquadInfo(s.id(), s.team(), s.x(), s.y(), s.z(), s.count(), f,
                    Formation.values()[f].defaultWidth(), s.health(), s.unit(), s.yaw(), s.mine(), s.hold(), s.pace(), s.stamina(), s.morale(), s.confident(), s.worried(), s.shaken(), s.routing(), s.kit(), s.shields(), s.shoveReady()));
        squads = out;
    }

    public static void localWidth(Collection<Integer> ids, int delta) {
        List<SquadInfo> out = new ArrayList<>();
        for (SquadInfo s : squads) {
            if (!ids.contains(s.id()) || Formation.values()[s.formation()] == Formation.WEDGE) { out.add(s); continue; }
            int w = Mth.clamp(s.width() + delta, 1, Math.max(1, s.count()));
            out.add(new SquadInfo(s.id(), s.team(), s.x(), s.y(), s.z(), s.count(), s.formation(), w, s.health(), s.unit(), s.yaw(), s.mine(), s.hold(), s.pace(), s.stamina(), s.morale(), s.confident(), s.worried(), s.shaken(), s.routing(), s.kit(), s.shields(), s.shoveReady()));
        }
        squads = out;
    }

    public static void localHold(Collection<Integer> ids, boolean hold) {
        List<SquadInfo> out = new ArrayList<>();
        for (SquadInfo s : squads)
            out.add(!ids.contains(s.id()) ? s : new SquadInfo(s.id(), s.team(), s.x(), s.y(), s.z(), s.count(),
                    s.formation(), s.width(), s.health(), s.unit(), s.yaw(), s.mine(), hold, s.pace(), s.stamina(), s.morale(), s.confident(), s.worried(), s.shaken(), s.routing(), s.kit(), s.shields(), s.shoveReady()));
        squads = out;
    }

    public static void localPace(Collection<Integer> ids, int pace) {
        List<SquadInfo> out = new ArrayList<>();
        for (SquadInfo s : squads)
            out.add(!ids.contains(s.id()) ? s : new SquadInfo(s.id(), s.team(), s.x(), s.y(), s.z(), s.count(),
                    s.formation(), s.width(), s.health(), s.unit(), s.yaw(), s.mine(), s.hold(), pace, s.stamina(), s.morale(), s.confident(), s.worried(), s.shaken(), s.routing(), s.kit(), s.shields(), s.shoveReady()));
        squads = out;
    }
}
