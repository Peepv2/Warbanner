package com.warbanner.battle;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Shared server-side recruitment entry point. Commands, future recruitment NPCs, and the army UI
 * should all call this service rather than spawning soldiers independently.
 */
public final class RecruitmentService {
    public static final int MAX_ARMY_SIZE = 64;
    public static final int MAX_RECRUITS_PER_ORDER = 16;

    public record Result(Squad squad, int recruited, int current, int capacity) {
        public boolean successful() { return squad != null && recruited > 0; }
        public int remainingCapacity() { return Math.max(0, capacity - current - recruited); }
    }

    private RecruitmentService() {}

    public static Result recruit(ServerPlayer player, int requested, Formation formation, UnitType unit) {
        int current = rosterSize(player);
        if (requested < 1 || requested > MAX_RECRUITS_PER_ORDER)
            return new Result(null, 0, current, MAX_ARMY_SIZE);

        int available = MAX_ARMY_SIZE - current;
        if (available <= 0) return new Result(null, 0, current, MAX_ARMY_SIZE);

        int count = Math.min(requested, available);
        float yaw = player.getYRot();
        double forwardX = -Math.sin(yaw * Mth.DEG_TO_RAD);
        double forwardZ = Math.cos(yaw * Mth.DEG_TO_RAD);
        Vec3 anchor = player.position().add(forwardX * 8.0, 0.0, forwardZ * 8.0);
        // Recruited soldiers belong to the player's faction; ownership is tracked separately by UUID.
        int team = 0;

        Squad squad = SquadManager.create(player.serverLevel(), team, count, anchor, yaw,
                formation, player.getUUID(), unit);
        ArmySavedData.capture(player.getServer(), SquadManager.all());
        return new Result(squad, squad.members.size(), current, MAX_ARMY_SIZE);
    }

    public static int rosterSize(ServerPlayer player) {
        return SquadManager.all().stream()
                .filter(squad -> player.getUUID().equals(squad.owner))
                .mapToInt(squad -> squad.members.size())
                .sum();
    }
}
