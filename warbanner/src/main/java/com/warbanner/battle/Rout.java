package com.warbanner.battle;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * How a broken man runs. He drops everything (target, slot, formation), picks a spot away from the enemy that he can
 * actually reach, and sprints for it.
 *
 * Panic vs stamina (decision): panic is adrenaline, so for the first 8 seconds he runs at ADRENALINE speed whatever his
 * stamina. After that he runs at SPRINT speed while he has stamina and drops to SPENT speed (still faster than a walk)
 * when he is empty. Running costs stamina every update (PANIC_DRAIN per tick, less than a charge) through the normal
 * SoldierStamina pool, so there is no second stamina system, and a man who rallies comes back tired.
 */
final class Rout {
    static final double ADRENALINE_SPEED = 1.9, SPRINT_SPEED = 1.5, SPENT_SPEED = 1.15;   // charge is 1.5
    static final int ADRENALINE_TICKS = 160;
    static final double PANIC_DRAIN = 0.5;                  // stamina per tick while running (charge is 0.85)
    private static final double[] ANGLES = {0, 35, -35, 70, -70, 105, -105};

    private Rout() {}

    static void flee(ServerLevel level, SoldierEntity s, List<SoldierEntity> threats, Squad sq) {
        s.combatTarget = null; s.assistTarget = null; s.assistVia = null; s.slot = null;
        if (s.getTarget() != null) s.setTarget(null);

        pickGoal(level, s, threats, sq);

        double speed = s.tickCount - s.routStart < ADRENALINE_TICKS ? ADRENALINE_SPEED
                : s.staminaFrac > 0.10f ? SPRINT_SPEED : SPENT_SPEED;
        Vec3 g = s.fleeGoal;
        var nav = s.getNavigation();
        if (g != null) {
            BlockPos tp = BlockPos.containing(g);
            if (nav.getTargetPos() == null || !nav.getTargetPos().equals(tp) || nav.isDone()) {
                if (!nav.moveTo(g.x, g.y, g.z, speed)) {
                    nav.stop();
                    s.fleeGoal = null;
                    s.fleeRepath = s.tickCount + 10;
                }
            } else {
                nav.setSpeedModifier(speed);
            }
        } else {
            nav.stop();
        }

        if (s.getDeltaMovement().horizontalDistanceSqr() > 0.0036) {
            SoldierStamina.drain(s, PANIC_DRAIN * 5);
            level.sendParticles(ParticleTypes.CLOUD, s.getX(), s.getY() + 0.15, s.getZ(), 2, 0.25, 0.05, 0.25, 0.01);
        }
    }

    /** Chooses (and, to avoid constant turning, only occasionally revises) where he is running to. */
    private static void pickGoal(ServerLevel level, SoldierEntity s, List<SoldierEntity> threats, Squad sq) {
        boolean arrived = s.fleeGoal != null && s.distanceToSqr(s.fleeGoal) < 16.0;
        boolean stuck = false;
        if (s.tickCount - s.lastFleeCheck >= 20) {                 // moved less than 1.5 blocks in a second = stuck
            stuck = s.lastFleePos != null && s.position().distanceToSqr(s.lastFleePos) < 2.25;
            s.lastFleePos = s.position();
            s.lastFleeCheck = s.tickCount;
        }
        if (s.fleeGoal == null && s.tickCount < s.fleeRepath) return;
        if (s.fleeGoal != null && !arrived && !stuck && s.tickCount < s.fleeRepath) return;

        // direction away from the enemy: every nearby foe pushes him, nearer ones harder
        double ax = 0, az = 0;
        for (SoldierEntity e : threats) {
            double dx = s.getX() - e.getX(), dz = s.getZ() - e.getZ(), d2 = dx * dx + dz * dz;
            if (d2 > 1600.0 || d2 < 1e-4) continue;
            ax += dx / d2; az += dz / d2;
        }
        if (ax * ax + az * az < 1e-8) {
            Squad es = SquadManager.nearestEnemySquad(sq, 90.0);
            if (es != null && es.centroid != null) { ax = s.getX() - es.centroid.x; az = s.getZ() - es.centroid.z; }
        }
        if (ax * ax + az * az < 1e-8) {                            // nothing to run from: keep going the way he was running
            double yaw = s.yBodyRot * Mth.DEG_TO_RAD;
            ax = Math.sin(yaw); az = -Math.cos(yaw);
        }
        double len = Math.sqrt(ax * ax + az * az);
        double ux = ax / len, uz = az / len;

        if (s.fleeGoal != null && !arrived && !stuck) {            // keep the old goal unless the danger has swung round
            double ox = s.fleeGoal.x - s.getX(), oz = s.fleeGoal.z - s.getZ(), ol = Math.max(1e-3, Math.sqrt(ox * ox + oz * oz));
            if ((ox * ux + oz * uz) / ol > 0.34) { s.fleeRepath = s.tickCount + 60; return; }
        }

        Vec3 chosen = null;
        outer:
        for (double dist : new double[]{28.0, 16.0}) {
            for (double deg : ANGLES) {
                double a = deg * Mth.DEG_TO_RAD, ca = Math.cos(a), sa = Math.sin(a);
                double vx = ux * ca - uz * sa, vz = ux * sa + uz * ca;
                double x = s.getX() + vx * dist, z = s.getZ() + vz * dist;
                BlockPos bp = BlockPos.containing(x, s.getY(), z);
                if (!level.hasChunkAt(bp)) continue;
                int y = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bp).getY();
                Path p = s.getNavigation().createPath(x, y, z, 1);
                if (p != null && p.canReach()) { chosen = new Vec3(x, y, z); break outer; }
            }
        }
        if (chosen == null) {
            // Do not steer through walls when no reachable retreat point exists. Retry shortly;
            // the next attempt may find a route as the battle moves or a passage opens.
            s.getNavigation().stop();
            s.fleeGoal = null;
            s.fleeRepath = s.tickCount + 10;
            return;
        }
        s.fleeGoal = chosen;
        s.fleeRepath = s.tickCount + 60;
    }
}
