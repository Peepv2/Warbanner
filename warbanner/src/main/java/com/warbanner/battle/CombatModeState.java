package com.warbanner.battle;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Per-player KCC activation state. Disabled by default so ordinary Minecraft attacks remain vanilla. */
public final class CombatModeState {
    private static final Set<UUID> ACTIVE = ConcurrentHashMap.newKeySet();

    private CombatModeState() {}

    public static boolean isActive(UUID playerId) {
        return playerId != null && ACTIVE.contains(playerId);
    }

    public static void set(UUID playerId, boolean active) {
        if (playerId == null) return;
        if (active) ACTIVE.add(playerId);
        else ACTIVE.remove(playerId);
    }
}
