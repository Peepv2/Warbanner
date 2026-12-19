package com.warbanner.battle;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** A shared, stable boundary between two engaged formations. SquadManager calls this once per squad update. */
final class ContactLine {
    private static final double OVERLAP = 0.45;
    private static final double FRONT_BAND = 5.0;
    private static final double CONTACT_DEPTH = FRONT_BAND * 2.0;
    private static final double ENGAGE_DISTANCE = 26.0;
    private static final Map<Long, Line> LINES = new HashMap<>();
    private static final Map<Integer, Double> ASSIST_MULTIPLIERS = new HashMap<>();

    private ContactLine() {}

    static int active() { return LINES.size(); }
    static void clear() { LINES.clear(); ASSIST_MULTIPLIERS.clear(); }

    static double assistMultiplier(Squad squad) {
        return ASSIST_MULTIPLIERS.getOrDefault(squad.id, 1.0);
    }

    static void update(Map<Squad, List<SoldierEntity>> alive) {
        for (Map.Entry<Squad, List<SoldierEntity>> entry : alive.entrySet()) {
            entry.getKey().yielding = false;
            for (SoldierEntity soldier : entry.getValue()) soldier.limitOn = false;
        }
        ASSIST_MULTIPLIERS.clear();

        List<Squad> squads = new ArrayList<>(alive.keySet());
        squads.sort(Comparator.comparingInt(s -> s.id));
        Set<Long> seen = new HashSet<>();

        for (int i = 0; i < squads.size(); i++) {
            Squad a = squads.get(i);
            for (int j = i + 1; j < squads.size(); j++) {
                Squad b = squads.get(j);
                if (a.team == b.team || a.dimension != b.dimension || a.centroid == null || b.centroid == null) continue;
                if (!engaging(a, b)) continue;
                Vec3 delta = b.anchor.subtract(a.anchor);
                if (delta.horizontalDistanceSqr() > ENGAGE_DISTANCE * ENGAGE_DISTANCE) continue;

                long key = key(a.id, b.id);
                seen.add(key);
                Line line = LINES.computeIfAbsent(key, ignored -> new Line(delta));
                line.update(delta);
                Vec3 midpoint = a.anchor.add(b.anchor).scale(0.5);
                double plane = midpoint.x * line.nx + midpoint.z * line.nz + line.offset;

                double powerA = strength(alive.get(a), plane, line.nx, line.nz);
                double powerB = strength(alive.get(b), plane, line.nx, line.nz);
                double total = powerA + powerB;
                double advantage = total > 1.0e-6 ? (powerA - powerB) / total : 0.0;

                if (a.hold && b.hold) advantage = 0.0;
                else if (a.hold) advantage = Math.max(0.0, advantage);
                else if (b.hold) advantage = Math.min(0.0, advantage);

                // Let the contact boundary advance under pressure, but never drift indefinitely away
                // from the formations that define it.
                line.offset = clamp(line.offset + clamp(advantage * 0.08, -0.08, 0.08), -2.5, 2.5);
                plane = midpoint.x * line.nx + midpoint.z * line.nz + line.offset;

                if (advantage > 0.18 && !b.hold) b.yielding = true;
                if (advantage < -0.18 && !a.hold) a.yielding = true;
                if (advantage > 0.25) ASSIST_MULTIPLIERS.merge(a.id, 1.5, (oldValue, newValue) -> Math.max(oldValue, newValue));
                if (advantage < -0.25) ASSIST_MULTIPLIERS.merge(b.id, 1.5, (oldValue, newValue) -> Math.max(oldValue, newValue));

                applyBoundary(alive.get(a), alive.get(b), line.nx, line.nz, plane, true);
                applyBoundary(alive.get(b), alive.get(a), line.nx, line.nz, plane, false);
                shoveLosingFront(alive.get(a), alive.get(b), line.nx, line.nz, plane, advantage);
            }
        }
        LINES.keySet().retainAll(seen);
    }

    private static boolean engaging(Squad a, Squad b) {
        return a.attackTarget == b.id || b.attackTarget == a.id
                || (a.engaged && a.engagedTarget == b.id)
                || (b.engaged && b.engagedTarget == a.id);
    }

    private static long key(int a, int b) {
        return ((long) a << 32) | (b & 0xffffffffL);
    }

    private static double strength(List<SoldierEntity> soldiers, double plane, double nx, double nz) {
        if (soldiers == null) return 0.0;
        double power = 0.0;
        for (SoldierEntity s : soldiers) {
            if (s.routing || s.assistTarget != null || s.assistVia != null) continue;
            double projection = s.getX() * nx + s.getZ() * nz;
            if (Math.abs(projection - plane) > FRONT_BAND) continue;
            double health = s.getMaxHealth() > 0 ? s.getHealth() / s.getMaxHealth() : 0.0;
            double stamina = clamp(SoldierStamina.fraction(s), 0.0, 1.0);
            double morale = clamp(s.morale / 100.0, 0.0, 1.0);
            power += 0.55 + stamina * 0.20 + morale * 0.15 + health * 0.10;
        }
        return power;
    }

    private static void applyBoundary(List<SoldierEntity> soldiers, List<SoldierEntity> opponents,
                                      double nx, double nz, double plane, boolean sideA) {
        if (soldiers == null || opponents == null || opponents.isEmpty()) return;

        // Build one continuous frontage from the opposing squad's active rank. The old per-enemy
        // body-width check left a gap between normally spaced soldiers, so men could slip through
        // the middle of an intact formation. The margin closes those internal gaps while keeping
        // the actual ends of the enemy frontage open to a real flank.
        double minLateral = Double.MAX_VALUE, maxLateral = -Double.MAX_VALUE;
        for (SoldierEntity enemy : opponents) {
            if (enemy.routing || enemy.assistTarget != null || enemy.assistVia != null) continue;
            double enemyProjection = enemy.getX() * nx + enemy.getZ() * nz;
            if (Math.abs(enemyProjection - plane) > CONTACT_DEPTH) continue;
            double enemyLateral = -enemy.getX() * nz + enemy.getZ() * nx;
            minLateral = Math.min(minLateral, enemyLateral);
            maxLateral = Math.max(maxLateral, enemyLateral);
        }
        if (minLateral == Double.MAX_VALUE) return;

        double dx = sideA ? nx : -nx, dz = sideA ? nz : -nz;
        double limit = sideA ? plane + OVERLAP : -plane + OVERLAP;
        double flankMargin = Formation.SPACING;
        for (SoldierEntity s : soldiers) {
            // Assistants may route around friendly blockers, but they still respect an intact
            // enemy frontage. Real flank gaps remain open through the lateral checks below.
            if (s.routing) continue;
            double projection = s.getX() * nx + s.getZ() * nz;
            // Keep the boundary active behind the enemy's covered frontage as well as at
            // first contact. The old far-side depth cutoff let a man who slipped through a
            // covered lane become unrestricted once he was ten blocks behind the line.
            // Exposed flanks and genuine gaps remain open through the lateral checks below.
            if (sideA ? projection < plane - FRONT_BAND : projection > plane + FRONT_BAND) continue;
            double lateral = -s.getX() * nz + s.getZ() * nx;
            if (lateral < minLateral - flankMargin || lateral > maxLateral + flankMargin) continue;

            // Treat the frontage as connected where enemy soldiers actually cover it, not as
            // an invisible wall across every point between the two outermost men. Normal rank
            // spacing still closes ordinary gaps; a real hole can be exploited.
            double nearestLane = Double.MAX_VALUE;
            for (SoldierEntity enemy : opponents) {
                if (enemy.routing || enemy.assistTarget != null || enemy.assistVia != null) continue;
                double enemyProjection = enemy.getX() * nx + enemy.getZ() * nz;
                if (Math.abs(enemyProjection - plane) > CONTACT_DEPTH) continue;
                double enemyLateral = -enemy.getX() * nz + enemy.getZ() * nx;
                nearestLane = Math.min(nearestLane, Math.abs(enemyLateral - lateral));
            }
            if (nearestLane > Formation.SPACING * 1.65) continue;

            // A squad can be engaged by more than one enemy formation. Keep the closest
            // relevant contact boundary instead of letting whichever pair happens to be
            // processed last overwrite the soldier's movement limit.
            double candidateDistance = Math.abs(s.getX() * dx + s.getZ() * dz - limit);
            double currentDistance = s.limitOn
                    ? Math.abs(s.getX() * s.limDirX + s.getZ() * s.limDirZ - s.limDist)
                    : Double.MAX_VALUE;
            if (candidateDistance >= currentDistance) continue;
            s.limitOn = true;
            s.limDirX = dx;
            s.limDirZ = dz;
            s.limDist = limit;
        }
    }

    private static void shoveLosingFront(List<SoldierEntity> sideA, List<SoldierEntity> sideB,
                                         double nx, double nz, double plane, double advantage) {
        if (Math.abs(advantage) < 0.10) return;
        boolean pushB = advantage > 0.0;
        List<SoldierEntity> losing = pushB ? sideB : sideA;
        if (losing == null) return;
        List<SoldierEntity> opposing = pushB ? sideA : sideB;
        if (opposing == null || opposing.isEmpty()) return;
        double minLateral = Double.MAX_VALUE, maxLateral = -Double.MAX_VALUE;
        for (SoldierEntity enemy : opposing) {
            if (enemy.routing || enemy.assistTarget != null || enemy.assistVia != null) continue;
            double enemyProjection = enemy.getX() * nx + enemy.getZ() * nz;
            if (Math.abs(enemyProjection - plane) > CONTACT_DEPTH) continue;
            double lateral = -enemy.getX() * nz + enemy.getZ() * nx;
            minLateral = Math.min(minLateral, lateral);
            maxLateral = Math.max(maxLateral, lateral);
        }
        if (minLateral == Double.MAX_VALUE) return;

        double dx = pushB ? nx : -nx, dz = pushB ? nz : -nz;
        double impulse = 0.01 + Math.abs(advantage) * 0.035;
        for (SoldierEntity s : losing) {
            if (s.routing || s.assistTarget != null || s.combatTarget == null
                    || s.phase() == CombatState.STAGGERED) continue;
            double projection = s.getX() * nx + s.getZ() * nz;
            if (Math.abs(projection - plane) > 1.8) continue;
            double lateral = -s.getX() * nz + s.getZ() * nx;
            if (lateral < minLateral - Formation.SPACING || lateral > maxLateral + Formation.SPACING) continue;
            double nearestLane = Double.MAX_VALUE;
            for (SoldierEntity enemy : opposing) {
                if (enemy.routing || enemy.assistTarget != null || enemy.assistVia != null) continue;
                double enemyProjection = enemy.getX() * nx + enemy.getZ() * nz;
                if (Math.abs(enemyProjection - plane) > CONTACT_DEPTH) continue;
                double enemyLateral = -enemy.getX() * nz + enemy.getZ() * nx;
                nearestLane = Math.min(nearestLane, Math.abs(enemyLateral - lateral));
            }
            if (nearestLane > Formation.SPACING * 1.65) continue;
            s.setDeltaMovement(s.getDeltaMovement().add(dx * impulse, 0.0, dz * impulse));
        }
    }

    private static double clamp(double v, double min, double max) { return Math.max(min, Math.min(max, v)); }

    private static final class Line {
        double nx, nz;
        double offset;

        Line(Vec3 direction) {
            double length = Math.sqrt(direction.horizontalDistanceSqr());
            nx = length > 1.0e-4 ? direction.x / length : 1.0;
            nz = length > 1.0e-4 ? direction.z / length : 0.0;
        }

        void update(Vec3 direction) {
            double length = Math.sqrt(direction.horizontalDistanceSqr());
            if (length <= 1.0e-4) return;
            double targetX = direction.x / length;
            double targetZ = direction.z / length;
            double nextX = nx + (targetX - nx) * 0.18;
            double nextZ = nz + (targetZ - nz) * 0.18;
            double nextLength = Math.sqrt(nextX * nextX + nextZ * nextZ);
            if (nextLength > 1.0e-4) {
                nx = nextX / nextLength;
                nz = nextZ / nextLength;
            }
        }
    }
}