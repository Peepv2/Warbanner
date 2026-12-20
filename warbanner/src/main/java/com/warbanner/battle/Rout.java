package com.warbanner.battle;

import com.warbanner.WarBanner;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * How a broken man runs. He drops everything (target, slot, formation), picks a spot away from the enemy that he can
 * actually reach, and retreats at a controlled pace.
 *
 * Panic vs stamina (decision): panic is adrenaline, so for the first 8 seconds he runs at ADRENALINE speed whatever his
 * stamina. After that he runs at SPRINT speed while he has stamina and drops to SPENT speed (still faster than a walk)
 * when he is empty. Running costs stamina every update (PANIC_DRAIN per tick, less than a charge) through the normal
 * SoldierStamina pool, so there is no second stamina system, and a man who rallies comes back tired.
 */
final class Rout {
    static final double ADRENALINE_SPEED = 1.25, SPRINT_SPEED = 1.15, SPENT_SPEED = 1.0;
    static final int ADRENALINE_TICKS = 160;
    static final double PANIC_DRAIN = 0.5;                  // stamina per tick while running (charge is 0.85)
    private static final double[] ANGLES = {0, 35, -35, 70, -70, 105, -105, 140, -140, 180};

    private Rout() {}

    static void flee(ServerLevel level, SoldierEntity s, List<SoldierEntity> threats, Squad sq) {
        s.assistTarget = null; s.assistVia = null; s.slot = null; s.reposition = false;
        pickGoal(level, s, threats, sq);

        double speed = s.tickCount - s.routStart < ADRENALINE_TICKS ? ADRENALINE_SPEED
                : s.staminaFrac > 0.10f ? SPRINT_SPEED : SPENT_SPEED;
        Vec3 g = s.fleeGoal;
        var nav = s.getNavigation();
        boolean escaping = false;
        if (g != null) {
            BlockPos tp = BlockPos.containing(g);
            // A completed route needs an immediate replacement. Waiting for a global 10-tick
            // boundary left routers standing still between otherwise valid escape path segments.
            if (nav.getTargetPos() == null || !nav.getTargetPos().equals(tp) || nav.isDone()) {
                if (nav.moveTo(g.x, g.y, g.z, speed)) {
                    escaping = true;
                } else {
                    nav.stop();
                    s.fleeGoal = null;
                    s.fleeRepath = s.tickCount + 10;
                    escaping = directFallback(level, s, threats, sq, speed);
                }
            } else {
                nav.setSpeedModifier(speed);
                escaping = true;
            }
        } else {
            nav.stop();
            escaping = directFallback(level, s, threats, sq, speed);
        }

        // A router who has barely moved for ~10 ticks while "escaping" is shoved along the open lane directly.
        Vec3 now = s.position();
        if (s.fleeProgressPos != null && now.distanceToSqr(s.fleeProgressPos) < 0.25) s.fleeStill++; else s.fleeStill = 0;
        s.fleeProgressPos = now;
        if (escaping && s.fleeStill >= 2) {
            Vec3 away = awayDirection(s, threats, sq);
            double vx = away.x * 0.18, vz = away.z * 0.18;
            if (level.noBlockCollision(s, s.getBoundingBox().expandTowards(vx * 3.0, 0.0, vz * 3.0))) {
                s.setDeltaMovement(vx, s.getDeltaMovement().y, vz);
                s.hurtMarked = true;
            }
        }

        if (escaping) {
            s.combatTarget = null;
            s.slot = null; // leave the normal soldier combat/movement loop while fleeing
            if (s.getTarget() != null) s.setTarget(null);
        } else {
            defendWhenPinned(level, s);
        }

        if (s.deserting && s.tickCount - s.routStart >= 200 && s.tickCount % 20 == 0
                && nearestThreatDistanceSqr(level, s) > 24.0 * 24.0) {
            SquadManager.desert(s, sq);
            return;
        }

        if (s.getDeltaMovement().horizontalDistanceSqr() > 0.0036) {
            SoldierStamina.drain(s, PANIC_DRAIN * 5);
            level.sendParticles(ParticleTypes.CLOUD, s.getX(), s.getY() + 0.15, s.getZ(), 2, 0.25, 0.05, 0.25, 0.01);
        }
    }

    /** Check the fleeing man's actual surroundings; the squad-wide threat list is centered on its formation. */
    private static double nearestThreatDistanceSqr(ServerLevel level, SoldierEntity s) {
        double nearest = Double.MAX_VALUE;
        AABB area = s.getBoundingBox().inflate(24.0);
        for (SoldierEntity foe : level.getEntitiesOfClass(SoldierEntity.class, area,
                e -> e != s && e.isAlive() && e.team != s.team && !e.routing))
            nearest = Math.min(nearest, s.distanceToSqr(foe));
        return nearest;
    }

    private static Vec3 awayDirection(SoldierEntity s, List<SoldierEntity> threats, Squad sq) {
        double ax = 0, az = 0;
        double nearestD2 = Double.MAX_VALUE, nearestX = 0, nearestZ = 0;
        // The squad threat list is centred on the formation, so a routed man who has
        // already been chased away from it can have a pursuer missing from that snapshot.
        // Include actual nearby enemies around this soldier when choosing his escape heading.
        List<SoldierEntity> nearby = s.level().getEntitiesOfClass(SoldierEntity.class,
                s.getBoundingBox().inflate(40.0),
                e -> e != s && e.isAlive() && e.team != s.team && !e.routing);
        Set<java.util.UUID> counted = new HashSet<>();
        for (SoldierEntity e : nearby) {
            double dx = s.getX() - e.getX(), dz = s.getZ() - e.getZ(), d2 = dx * dx + dz * dz;
            if (d2 > 1600.0 || d2 < 1e-4 || !counted.add(e.getUUID())) continue;
            ax += dx / d2;
            az += dz / d2;
            if (d2 < nearestD2) { nearestD2 = d2; nearestX = dx; nearestZ = dz; }
        }
        for (SoldierEntity e : threats) {
            if (!e.isAlive() || e.routing || e.team == s.team || !counted.add(e.getUUID())) continue;
            double dx = s.getX() - e.getX(), dz = s.getZ() - e.getZ(), d2 = dx * dx + dz * dz;
            if (d2 > 1600.0 || d2 < 1e-4) continue;
            ax += dx / d2;
            az += dz / d2;
            if (d2 < nearestD2) { nearestD2 = d2; nearestX = dx; nearestZ = dz; }
        }
        if (ax * ax + az * az < 1e-8 && nearestD2 < Double.MAX_VALUE) {
            ax = nearestX;
            az = nearestZ;
        }
        if (ax * ax + az * az < 1e-8) {
            Squad enemy = SquadManager.nearestEnemySquad(sq, 90.0);
            if (enemy != null && enemy.centroid != null) {
                ax = s.getX() - enemy.centroid.x;
                az = s.getZ() - enemy.centroid.z;
            }
        }
        if (ax * ax + az * az < 1e-8) {
            double yaw = s.yBodyRot * Mth.DEG_TO_RAD;
            ax = Math.sin(yaw);
            az = -Math.cos(yaw);
        }
        double length = Math.max(1.0e-4, Math.sqrt(ax * ax + az * az));
        return new Vec3(ax / length, 0, az / length);
    }

    /**
     * Last-resort local escape steering. It only commits a short step after checking the swept
     * bounding box and the landing surface, then reevaluates on the next tick to avoid walking
     * through walls or over unsupported edges.
     */
    private static boolean directFallback(ServerLevel level, SoldierEntity s, List<SoldierEntity> threats, Squad sq,
                                           double speed) {
        // First look for a lane with no enemy in it. A man in the middle of a melee never has one, and refusing to
        // move then left glowing routers standing in the fight, so the second pass runs through enemy-held lanes.
        if (fallbackPass(level, s, threats, sq, speed, true)) return true;
        return fallbackPass(level, s, threats, sq, speed, false);
    }

    private static boolean fallbackPass(ServerLevel level, SoldierEntity s, List<SoldierEntity> threats, Squad sq,
                                        double speed, boolean avoidEnemies) {
        Vec3 away = awayDirection(s, threats, sq);
        double probe = 2.0; // short checked escape step; speed is intentionally below a full sprint
        for (double degrees : ANGLES) {
            double angle = degrees * Mth.DEG_TO_RAD;
            double dx = away.x * Math.cos(angle) - away.z * Math.sin(angle);
            double dz = away.x * Math.sin(angle) + away.z * Math.cos(angle);
            Vec3 ground = SquadManager.groundAt(level,
                    new Vec3(s.getX() + dx * probe, s.getY(), s.getZ() + dz * probe));
            if (Math.abs(ground.y - s.getY()) > 1.6) continue;

            BlockPos feet = BlockPos.containing(ground);
            BlockPos below = feet.below();
            if (!level.getFluidState(feet).isEmpty()
                    || !level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP)
                    || !level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    || !level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty())
                continue;

            AABB swept = s.getBoundingBox().expandTowards(dx * probe, 0.0, dz * probe);
            AABB landing = s.getBoundingBox().move(ground.x - s.getX(), ground.y - s.getY(), ground.z - s.getZ());
            boolean enemyInLane = !level.getEntitiesOfClass(SoldierEntity.class, swept,
                    e -> e != s && e.isAlive() && e.team != s.team).isEmpty();
            if (!level.noBlockCollision(s, swept) || !level.noBlockCollision(s, landing) || (avoidEnemies && enemyInLane)) continue;

            s.getNavigation().stop();
            double velocity = Math.min(0.28, s.getAttributeValue(Attributes.MOVEMENT_SPEED) * speed);
            s.setDeltaMovement(dx * velocity, s.getDeltaMovement().y, dz * velocity);
            float yaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
            s.setYRot(yaw); s.setYBodyRot(yaw); s.setYHeadRot(yaw);
            return true;
        }
        return false;
    }

    /** A routed man fights back only when terrain and enemy pressure leave him no clear escape lane. */
    private static void defendWhenPinned(ServerLevel level, SoldierEntity s) {
        double reach = Math.max(s.unit.reach, SoldierEntity.KCC_ATTACK_DISTANCE) + 0.6;
        double bestDistance = reach * reach;
        SoldierEntity nearest = null;
        // A router can be far outside his squad's threat snapshot. Search locally so he
        // can still defend himself against the enemy physically pinning him in place.
        for (SoldierEntity foe : level.getEntitiesOfClass(SoldierEntity.class, s.getBoundingBox().inflate(reach),
                e -> e != s && e.isAlive() && e.team != s.team && !e.routing)) {
            double distance = s.distanceToSqr(foe);
            if (distance < bestDistance) {
                bestDistance = distance;
                nearest = foe;
            }
        }
        s.combatTarget = nearest;
        if (nearest != null) {
            // The regular SoldierEntity combat tick exits when slot is null. Give a pinned router
            // a temporary post at his current position so he can actually defend himself.
            s.slot = s.position();
            s.slotYaw = s.getYRot();
        }
        if (nearest == null) {
            s.slot = null;
            if (s.getTarget() != null) s.setTarget(null);
            return;
        }
        if (WarBanner.kingdomCombat()) {
            if (s.getTarget() != nearest) s.setTarget(nearest);
        } else {
            if (s.getTarget() != null) s.setTarget(null);
            float yaw = (float) (Mth.atan2(nearest.getZ() - s.getZ(), nearest.getX() - s.getX())
                    * Mth.RAD_TO_DEG) - 90f;
            s.setYRot(yaw);
            s.setYBodyRot(yaw);
            s.setYHeadRot(yaw);
            CombatService.tryAttack(s, nearest);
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
        if (stuck) {
            // Stop retrying the same unreachable navigation path. The caller will use the checked
            // short-step escape steering immediately, then plan another route after a brief delay.
            s.getNavigation().stop();
            s.fleeGoal = null;
            s.fleeRepath = s.tickCount + 10;
            return;
        }
        if (s.fleeGoal == null && s.tickCount < s.fleeRepath) return;
        if (s.fleeGoal != null && !arrived && !stuck && s.tickCount < s.fleeRepath) return;

        Vec3 away = awayDirection(s, threats, sq);
        double ux = away.x, uz = away.z;

        if (s.fleeGoal != null && !arrived && !stuck) {            // keep the old goal unless the danger has swung round
            double ox = s.fleeGoal.x - s.getX(), oz = s.fleeGoal.z - s.getZ(), ol = Math.max(1e-3, Math.sqrt(ox * ox + oz * oz));
            if ((ox * ux + oz * uz) / ol > 0.34) { s.fleeRepath = s.tickCount + 60; return; }
        }

        Vec3 chosen = null;
        outer:
        for (double dist : new double[]{24.0, 15.0, 9.0}) {
            for (double deg : ANGLES) {
                double a = deg * Mth.DEG_TO_RAD, ca = Math.cos(a), sa = Math.sin(a);
                double vx = ux * ca - uz * sa, vz = ux * sa + uz * ca;
                double x = s.getX() + vx * dist, z = s.getZ() + vz * dist;
                BlockPos bp = BlockPos.containing(x, s.getY(), z);
                if (!level.hasChunkAt(bp)) continue;
                Vec3 ground = SquadManager.groundAt(level, new Vec3(x, s.getY(), z));
                Path p = s.getNavigation().createPath(ground.x, ground.y, ground.z, 1);
                if (p == null) continue;
                if (p.canReach()) { chosen = ground; break outer; }
                var end = p.getEndNode();                          // partial path: good enough if it carries him well away
                if (end != null) {
                    Vec3 e = new Vec3(end.x + 0.5, end.y, end.z + 0.5);
                    double gained = (e.x - s.getX()) * ux + (e.z - s.getZ()) * uz;
                    if (gained >= 6.0) { chosen = e; break outer; }
                }
            }
        }
        if (chosen == null) {
            // Retry path planning shortly, but keep moving through an immediately clear escape lane
            // instead of leaving a highlighted routed soldier standing still.
            s.getNavigation().stop();
            s.fleeGoal = null;
            s.fleeRepath = s.tickCount + 10;
            return;
        }
        s.fleeGoal = chosen;
        s.fleeRepath = s.tickCount + 60;
    }
}
