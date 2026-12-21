package com.warbanner.battle;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.UnaryOperator;

/**
 * Battlefield awareness for soldiers. SquadManager owns formations and slots; this class only decides WHO fights WHOM
 * and where a man stands to do it:
 *
 *  - direct fight : a foe within reach of the man's place in the ranks (the front line)
 *  - assist       : an idle man peels off to help a friend who is outnumbered, or to hit an enemy who is busy with
 *                   someone else, approaching from a free side (rear/flank first) instead of queueing behind the fight
 *
 * Everything is relative (squad ratio, per-enemy attacker caps, free-fighter fraction), never tied to a squad size.
 * Assisting men are removed from the slot list, so the ranks close up behind them; when their foe dies they rejoin.
 */
final class TacticalAI {
    static final int MAX_NEW_ASSISTS = 6;       // per squad per update, so a line never empties in one go
    static final int STARE_LIMIT = 40;          // ticks standing short of a foe before he picks someone else
    static final int AVOID_TICKS = 100;
    static final int MAX_NEW_ROUT_PURSUITS = 4;
    static final double ROUT_PURSUIT_ACQUIRE_RANGE = 16.0;
    static final double ROUT_PURSUIT_RELEASE_RANGE = 32.0;
    static final float ASSIST_MIN_STAMINA = 0.25f, ASSIST_DROP_STAMINA = 0.12f;

    private TacticalAI() {}

    /** Shared by every squad during one update pass, so teams see each other's attacker counts. */
    static final class Context {
        final Map<UUID, Integer> loads = new HashMap<>();        // foe -> friends (any squad) assigned to him
        final Map<UUID, Integer> pressure = new HashMap<>();     // man -> enemies currently on him
        final Map<UUID, Map<UUID, Vec3>> claims = new HashMap<>(); // foe -> soldier -> claimed approach position
        final Map<UUID, Map<UUID, Double>> lanes = new HashMap<>(); // foe -> soldier -> reserved world bearing
    }

    static Context begin(Collection<List<SoldierEntity>> squads) {
        Context c = new Context();
        for (List<SoldierEntity> l : squads) {
            for (SoldierEntity s : l) {
                if (s.routing || !s.isAlive()) continue; // routed/dead men do not reserve attackers or formation pressure
                LivingEntity t = s.combatTarget;
                // Entity references can outlive a teleport or dimension transfer. They must not
                // reserve attackers or contribute pressure in a world where the target cannot fight.
                if (t == null || !t.isAlive() || t.level() != s.level()) continue;
                c.loads.merge(t.getUUID(), 1, Integer::sum);
                c.claims.computeIfAbsent(t.getUUID(), k -> new HashMap<>()).put(s.getUUID(), s.position());
                if (s.assistTarget == null && !s.supportFire && t.getUUID().equals(s.laneFoe)
                        && !s.laneWaiting && !Double.isNaN(s.laneAngle))
                    c.lanes.computeIfAbsent(t.getUUID(), k -> new HashMap<>()).put(s.getUUID(), s.laneAngle);
                // Pressure belongs to the soldier being attacked, not the enemy he is attacking.
                if (t instanceof SoldierEntity victim && victim.team != s.team
                        && s.distanceToSqr(victim) <= sq(s.unit.reach + 2.5))
                    c.pressure.merge(victim.getUUID(), 1, Integer::sum);
            }
        }
        return c;
    }

    private static double sq(double v) { return v * v; }

    // ------------------------------------------------------------------ direct attack lanes

    /** Minimum desired separation between soldiers assigned to the same enemy, in blocks. */
    private static final double ATTACK_LANE_SPACE = 1.25;

    static boolean isPolearm(UnitType u) {
        return u == UnitType.SPEARMAN || u == UnitType.PIKEMAN;
    }

    private static double wrapAngle(double angle) {
        while (angle > Math.PI) angle -= Math.PI * 2.0;
        while (angle < -Math.PI) angle += Math.PI * 2.0;
        return angle;
    }

    static void releaseLane(Context ctx, SoldierEntity s) {
        if (s.laneFoe != null) {
            Map<UUID, Double> reservations = ctx.lanes.get(s.laneFoe);
            if (reservations != null) {
                reservations.remove(s.getUUID());
                if (reservations.isEmpty()) ctx.lanes.remove(s.laneFoe);
            }
        }
        s.laneFoe = null;
        s.laneAngle = Double.NaN;
        s.laneWaiting = false;
    }

    /** Assign a stable world-space position. A full ring holds its soldiers in their rank posts. */
    static void ensureLane(SoldierEntity s, SoldierEntity foe, Context ctx) {
        if (s.routing || s.assistTarget != null || s.supportFire) {
            releaseLane(ctx, s);
            return;
        }
        UUID foeId = foe.getUUID();
        double radius = Math.max(1.0, SoldierEntity.standOff(s.unit));
        double angularStep = 2.0 * Math.asin(Math.min(1.0, ATTACK_LANE_SPACE / (2.0 * radius)));
        Map<UUID, Double> reservations = ctx.lanes.computeIfAbsent(foeId, k -> new HashMap<>());

        if (foeId.equals(s.laneFoe) && !s.laneWaiting && !Double.isNaN(s.laneAngle)
                && laneFree(s, foe, s.laneAngle, radius, angularStep, reservations)) {
            reservations.put(s.getUUID(), s.laneAngle);
            return;
        }
        if (s.laneFoe != null && !foeId.equals(s.laneFoe)) releaseLane(ctx, s);

        double originX = s.slot != null ? s.slot.x : s.getX();
        double originZ = s.slot != null ? s.slot.z : s.getZ();
        double origin = Math.atan2(originZ - foe.getZ(), originX - foe.getX());
        int positions = Math.max(1, (int) Math.floor((Math.PI * 2.0) / angularStep));
        for (int i = 0; i < positions; i++) {
            int offset = i == 0 ? 0 : ((i + 1) / 2) * (i % 2 == 1 ? 1 : -1);
            double angle = wrapAngle(origin + offset * angularStep);
            if (!laneFree(s, foe, angle, radius, angularStep, reservations)) continue;
            s.laneFoe = foeId;
            s.laneAngle = angle;
            s.laneWaiting = false;
            reservations.put(s.getUUID(), angle);
            return;
        }

        // No legal position: do not send another soldier to the same point.
        s.laneFoe = foeId;
        s.laneAngle = Double.NaN;
        s.laneWaiting = true;
    }

    private static boolean laneFree(SoldierEntity s, SoldierEntity foe, double angle, double radius,
                                    double angularStep, Map<UUID, Double> reservations) {
        for (Map.Entry<UUID, Double> entry : reservations.entrySet()) {
            if (entry.getKey().equals(s.getUUID())) continue;
            if (Math.abs(wrapAngle(angle - entry.getValue())) < angularStep * 0.92) return false;
        }
        double px = foe.getX() + Math.cos(angle) * radius;
        double pz = foe.getZ() + Math.sin(angle) * radius;
        net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(
                px - 0.62, foe.getY() - 1.0, pz - 0.62, px + 0.62, foe.getY() + 2.2, pz + 0.62);
        // Physical occupancy always wins, including allies assigned to this same enemy.
        return s.level().getEntitiesOfClass(SoldierEntity.class, area,
                ally -> ally != s && ally.isAlive() && ally.team == s.team
                        && Math.abs(ally.getY() - foe.getY()) <= 1.25
                        && ally.distanceToSqr(px, ally.getY(), pz) < 0.62 * 0.62).isEmpty();
    }


    // ------------------------------------------------------------------ queries

    /** An enemy whose attention is on someone else is exposed to anyone who comes at him from another side. */
    static boolean occupied(SoldierEntity foe) {
        LivingEntity t = foe.combatTarget;
        return t != null && t.isAlive() && foe.distanceToSqr(t) <= sq(foe.unit.reach + 2.5);
    }

    /** True if the foe is hitting a friend that has two or more enemies on him. */
    private static boolean attackingPressured(SoldierEntity foe, Context ctx) {
        return foe.combatTarget instanceof SoldierEntity f && ctx.pressure.getOrDefault(f.getUUID(), 0) >= 2;
    }

    /** Max friends on one foe: grows with our numerical edge; a distracted or shielded foe takes one more. */
    static int cap(double ratio, boolean occupied, boolean shielded) {
        // Keep even fights distributed: one attacker on an unoccupied foe, two on a foe
        // already busy fighting, and larger groups only when we have a clear numerical edge.
        int base = ratio >= 2.5 ? 3 : ratio >= 1.5 ? 2 : 1;
        // Even at parity, a busy defender can handle a second opponent approaching from a different lane.
        // Keep the extra attacker bounded so this opens the rear rank without creating a dogpile.
        if (occupied) base++;
        if (shielded && ratio >= 2.5) base++;
        return Math.min(4, base);
    }

    /** Negative = attractive: rear -4, flank -2, front 0 (+3 straight into a shield). */
    static double angleBonus(SoldierEntity attacker, SoldierEntity victim) {
        double dx = attacker.getX() - victim.getX(), dz = attacker.getZ() - victim.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-4) return 0;
        double yr = victim.yBodyRot * Mth.DEG_TO_RAD;
        double dot = (dx / len) * -Math.sin(yr) + (dz / len) * Math.cos(yr);
        if (dot > 0.5) return victim.unit.shielded ? 3.0 : 0.0;
        return dot < -0.5 ? -4.0 : -2.0;
    }

    private static boolean blocked(SoldierEntity s, SoldierEntity c) {
        return s.avoidTarget != null && s.tickCount < s.avoidUntil && s.avoidTarget.equals(c.getUUID());
    }

    /** Returns the nearest friendly physically occupying the attack lane to this foe. */
    private static SoldierEntity laneBlocker(SoldierEntity s, SoldierEntity foe, List<SoldierEntity> friendlies) {
        double dx = foe.getX() - s.getX(), dz = foe.getZ() - s.getZ();
        double lengthSq = dx * dx + dz * dz;
        if (lengthSq < 1.0e-4) return null;
        SoldierEntity blocker = null;
        double nearest = Double.MAX_VALUE;
        for (SoldierEntity ally : friendlies) {
            if (ally == s || !ally.isAlive() || Math.abs(ally.getY() - s.getY()) > 1.25) continue;
            double ax = ally.getX() - s.getX(), az = ally.getZ() - s.getZ();
            double along = (ax * dx + az * dz) / lengthSq;
            if (along <= 0.15 || along >= 0.9) continue;
            double sideX = ax - dx * along, sideZ = az - dz * along;
            double sideSq = sideX * sideX + sideZ * sideZ;
            if (sideSq >= 0.55 * 0.55) continue;
            double distance = along * along * lengthSq;
            if (distance < nearest) { nearest = distance; blocker = ally; }
        }
        return blocker;
    }

    /** True when one of our own soldiers physically occupies the attack lane to this foe. */
    private static boolean friendlyBlocksLane(SoldierEntity s, SoldierEntity foe, List<SoldierEntity> friendlies) {
        return laneBlocker(s, foe, friendlies) != null;
    }

    /**
     * A rear-rank soldier steps around the ally blocking his approach, then resumes the normal
     * attack ring. Choose the clearer side so he does not just walk into another teammate.
     */
    private static Vec3 allyBypassWaypoint(SoldierEntity s, SoldierEntity foe, SoldierEntity blocker,
                                           List<SoldierEntity> friendlies, UnaryOperator<Vec3> ground) {
        double dx = foe.getX() - s.getX(), dz = foe.getZ() - s.getZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0e-3) return null;
        double ux = dx / length, uz = dz / length;
        double sideX = -uz, sideZ = ux;
        double along = ((blocker.getX() - s.getX()) * dx + (blocker.getZ() - s.getZ()) * dz)
                / (length * length);
        double forward = Math.min(1.8, Math.max(0.7, (1.0 - along) * length + 0.5));
        Vec3 best = null;
        double bestCost = Double.MAX_VALUE;
        for (double side : new double[]{1.0, -1.0}) {
            Vec3 p = ground.apply(new Vec3(blocker.getX() + ux * forward + sideX * side * 1.2,
                    blocker.getY(), blocker.getZ() + uz * forward + sideZ * side * 1.2));
            if (Math.abs(p.y - s.getY()) > 1.6) continue;
            Vec3 delta = p.subtract(s.position());
            if (!s.level().noCollision(s, s.getBoundingBox().move(delta.x, delta.y, delta.z))) continue;
            double clearance = Double.MAX_VALUE;
            for (SoldierEntity ally : friendlies) {
                if (ally == s || ally == blocker || !ally.isAlive()) continue;
                clearance = Math.min(clearance, p.distanceToSqr(ally.position()));
            }
            double crowdPenalty = clearance < 2.25 ? (2.25 - clearance) * 4.0 : 0.0;
            double cost = Math.sqrt(s.distanceToSqr(p)) + crowdPenalty;
            if (cost < bestCost) { bestCost = cost; best = p; }
        }
        return best;
    }

    /** Prevent routine attacks through the rear of an intact enemy formation; exposed flanks remain valid. */
    private static boolean behindIntactFormation(SoldierEntity attacker, SoldierEntity foe) {
        Squad formation = SquadManager.get(foe.squadId);
        if (formation == null || formation.routed || formation.members.size() < 3 || formation.centroid == null)
            return false;
        double yaw = formation.yaw * Mth.DEG_TO_RAD;
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        double lx = Math.cos(yaw), lz = Math.sin(yaw);
        double dx = attacker.getX() - formation.centroid.x;
        double dz = attacker.getZ() - formation.centroid.z;
        double behind = dx * fx + dz * fz;
        double lateral = dx * lx + dz * lz;
        double halfWidth = formation.effectiveWidth() * Formation.SPACING * 0.5 + 2.5;
        return behind < -2.0 && Math.abs(lateral) <= halfWidth;
    }

    /** A nearby reserve may reinforce an ally; an already-engaged man only abandons his own fight in a crisis. */
    static boolean defendingAlly(SoldierEntity s, SoldierEntity foe, Context ctx) {
        if (!(foe.combatTarget instanceof SoldierEntity victim) || victim.team != s.team || victim == s) return false;
        if (foe.distanceToSqr(victim) > sq(foe.unit.reach + 2.5)
                || s.distanceToSqr(victim) > 36.0 || s.distanceToSqr(foe) > 64.0) return false;

        int pressure = ctx.pressure.getOrDefault(victim.getUUID(), 0);
        boolean critical = pressure >= 2 || victim.phase() == CombatState.STAGGERED
                || victim.getHealth() <= victim.getMaxHealth() * 0.45f;
        boolean reserve = s.combatTarget == null || s.combatTarget == foe || s.assistTarget == foe;
        return critical || reserve;
    }

    /** An engaged soldier may leave his own fight only to answer a separate, nearby crisis. */
    /**
     * Why a man with nothing to hit has nothing to hit (diagnostic only; nothing here changes behaviour). Looks at the
     * nearest living enemy and names the first rule that excludes him.
     */
    static String idleReason(SoldierEntity s, Vec3 slotPos, List<SoldierEntity> threats, Context ctx, double ratio) {
        SoldierEntity nearest = null;
        double nd = Double.MAX_VALUE;
        for (SoldierEntity c : threats) {
            if (!c.isAlive()) continue;
            double d = s.distanceToSqr(c);
            if (d < nd) { nd = d; nearest = c; }
        }
        if (nearest == null) return "no-enemy";
        List<SoldierEntity> friendlies = s.level().getEntitiesOfClass(SoldierEntity.class,
                s.getBoundingBox().inflate(8.0), ally -> ally != s && ally.isAlive() && ally.team == s.team);
        if (blocked(s, nearest)) return "avoiding-target";
        if (behindIntactFormation(s, nearest)) return "behind-enemy-formation";
        if (friendlyBlocksLane(s, nearest, friendlies)) return "ally-in-lane";
        double near = SoldierEntity.standOff(s.unit) + s.leash() + 0.3;
        if (Math.sqrt(nd) > Math.max(near, 8.0)) return "too-far(" + (int) Math.sqrt(nd) + "b)";
        if (score(s, nearest, Math.sqrt(nd), ctx, ratio) == Double.MAX_VALUE) return "attacker-cap";
        return "other";
    }

    static boolean shouldPeelForSupport(SoldierEntity s, List<SoldierEntity> threats, Context ctx) {
        // A man who was just hit must defend himself before peeling away to help another ally.
        if (s.combatTarget == null || s.assistTarget != null || isRecentAttacker(s, s.recentAttacker)) return false;
        for (SoldierEntity foe : threats) {
            if (foe != s.combatTarget && defendingAlly(s, foe, ctx)) return true;
        }
        return false;
    }

    /** True only for a live, nearby enemy that actually landed a hit on this soldier very recently. */
    static boolean isRecentAttacker(SoldierEntity s, SoldierEntity foe) {
        if (foe == null || foe != s.recentAttacker || !foe.isAlive() || foe.level() != s.level()
                || foe.team == s.team) return false;
        int elapsed = s.tickCount - s.lastAttackedTick;
        return elapsed >= 0 && elapsed <= 30
                && s.distanceToSqr(foe) <= sq(Math.max(8.0, s.unit.reach + 5.0));
    }

    /** Lower is better. MAX_VALUE = this foe already has all the attackers he should. */
    private static double score(SoldierEntity s, SoldierEntity c, double dist, Context ctx, double ratio) {
        return score(s, c, dist, ctx, ratio, false);
    }

    /** A recent hit or a blocked rear-rank approach may use one controlled attacker-cap exception. */
    private static double score(SoldierEntity s, SoldierEntity c, double dist, Context ctx, double ratio,
                                boolean selfDefense) {
        return score(s, c, dist, ctx, ratio, selfDefense, false);
    }

    private static double score(SoldierEntity s, SoldierEntity c, double dist, Context ctx, double ratio,
                                boolean selfDefense, boolean laneBypass) {
        boolean occ = occupied(c);
        boolean mine = c == s.combatTarget || c == s.assistTarget;
        boolean support = defendingAlly(s, c, ctx);
        int load = ctx.loads.getOrDefault(c.getUUID(), 0) - (mine ? 1 : 0);
        // A genuine rescue may add one fighter beyond the normal target cap, never an unlimited dogpile.
        int targetCap = cap(ratio, occ, c.unit.shielded) + (support ? 1 : 0);
        // Self-defense is urgent; a rear-rank bypass gets only one additional assignment for a blocked lane.
        int extra = selfDefense || laneBypass || (s.idleTicks > 80 && !support) ? 1 : 0;
        if (load >= targetCap + extra) return Double.MAX_VALUE;
        return dist
                + 0.9 * load
                + 0.35 * angleBonus(s, c)
                - (attackingPressured(c, ctx) ? 2.2 : 0.0)
                - (c.combatTarget == s ? 3.0 : 0.0)            // strongly prefer returning to an enemy already engaging this soldier
                - (support ? 3.0 : 0.0)                       // reinforce an ally under pressure
                - (mine ? 2.0 : 0.0);                          // retain a valid target unless another foe is clearly better
    }

    // ------------------------------------------------------------------ bookkeeping

    static void retarget(Context ctx, SoldierEntity s, LivingEntity t) {
        retarget(ctx, s, t, s.position());
    }

    /** The assist system reserves the spot a man is travelling to, not the rank position he is leaving. */
    private static void retarget(Context ctx, SoldierEntity s, LivingEntity t, Vec3 claimPosition) {
        if (s.combatTarget == t) {
            // Keep this soldier's reservation attached to his UUID. Coordinate-only removal can
            // accidentally erase a nearby teammate's approach claim in a crowded formation.
            if (t != null) {
                Map<UUID, Vec3> claims = ctx.claims.computeIfAbsent(t.getUUID(), k -> new HashMap<>());
                Vec3 previous = claims.put(s.getUUID(), claimPosition);
                if (previous == null) ctx.loads.merge(t.getUUID(), 1, Integer::sum);
            }
            return;
        }
        releaseLane(ctx, s);
        if (s.combatTarget != null) {
            UUID oldId = s.combatTarget.getUUID();
            Map<UUID, Vec3> oldClaims = ctx.claims.get(oldId);
            // A stale / unloaded / cross-dimension target may have been excluded by begin().
            // Only release a load when this soldier actually owned a reservation in this context.
            if (oldClaims != null && oldClaims.remove(s.getUUID()) != null) {
                ctx.loads.computeIfPresent(oldId, (id, count) -> count <= 1 ? null : count - 1);
                if (oldClaims.isEmpty()) ctx.claims.remove(oldId);
            }
        }
        s.combatTarget = t;
        if (t != null) {
            ctx.loads.merge(t.getUUID(), 1, Integer::sum);
            ctx.claims.computeIfAbsent(t.getUUID(), k -> new HashMap<>()).put(s.getUUID(), claimPosition);
        }
    }

    /** A man who has stood short of his foe for two seconds picks someone else for a while. */
    static void watchStare(SoldierEntity s, Context ctx) {
        if (s.combatTarget != null && s.stareTicks > STARE_LIMIT) {
            s.avoidTarget = s.combatTarget.getUUID();
            s.avoidUntil = s.tickCount + AVOID_TICKS;
            s.assistTarget = null;
            s.routPursuit = false;
            s.assistVia = null;
            s.assistViaUntil = 0;
            retarget(ctx, s, null);
            s.stareTicks = 0;
        }
    }

    // ------------------------------------------------------------------ front line

    /** Best foe reachable from this man's place in the ranks (stepping at most his leash). */
    static SoldierEntity pickDirect(SoldierEntity s, Vec3 slotPos, List<SoldierEntity> threats, Context ctx,
                                       double ratio, boolean allowDirectDefense) {
        double stand = SoldierEntity.standOff(s.unit);
        // Only consider foes he can actually hit from where he may stand. Under KCC that is its attack distance, which
        // is shorter than the weapon reach, so a foe at 2.5 blocks must not count as "his target" for a man who cannot
        // step forward (he would just stand there). A holder who is being attacked gets a longer leash (see leash()).
        double near = stand + s.leash() + 0.3;
        double limit = s.hold && !com.warbanner.WarBanner.kingdomCombat() ? Math.max(s.unit.reach + 0.6, near) : near;
        boolean recovering = s.tickCount < s.recoverUntil && s.staminaFrac < 0.35f;
        if (recovering) limit = Math.min(limit, 2.6);   // just rallied: only fights what is on him
        SoldierEntity best = null;
        boolean bestOverShoulder = false;
        double bs = Double.MAX_VALUE;
        List<SoldierEntity> friendlies = s.level().getEntitiesOfClass(SoldierEntity.class,
                s.getBoundingBox().inflate(8.0), ally -> ally != s && ally.isAlive() && ally.team == s.team);
        for (SoldierEntity c : threats) {
            boolean urgentAttacker = isRecentAttacker(s, c);
            // KCC refuses to enter combat beyond six blocks. Do not assign a target outside that
            // window: it leaves the soldier looking engaged to WarBanner while KCC has no target.
            if (!c.isAlive() || s.distanceToSqr(c) > sq(6.0)) continue;
            boolean laneBlocked = friendlyBlocksLane(s, c, friendlies);
            // The soldier KCC profile starts attacks at 2.2 blocks; weapon reach alone is insufficient.
            boolean overShoulder = laneBlocked && isPolearm(s.unit)
                    && Math.sqrt(s.distanceToSqr(c)) <= Math.min(s.unit.reach * 0.92, 2.2);
            if (!c.isAlive() || (!urgentAttacker && (blocked(s, c) || behindIntactFormation(s, c)
                    || (laneBlocked && !overShoulder)))) continue;
            // A reserve must enter through the assist system so he gets a real support position
            // and is removed from the slot pool. Assigning him as a direct target kept him planted
            // at his old rank slot, which looked like he was watching the fight instead of helping.
            boolean defending = defendingAlly(s, c, ctx);
            // During a march or regroup the assist system is intentionally disabled. Let nearby
            // defenders engage these threats directly instead of filtering them out with no rescue assigned.
            if (defending && !allowDirectDefense && !urgentAttacker) continue;
            double d = Math.sqrt(Math.min(c.distanceToSqr(slotPos), c.distanceToSqr(s)));
            double localRadius = Math.max(Math.max(s.unit.reach + 2.5, Formation.SPACING * 4.0),
                    allowDirectDefense ? 8.0 : 0.0);
            boolean localThreat = s.distanceToSqr(c) <= sq(localRadius);
            // Recovery restriction must take precedence over the local-threat extension,
            // except that a soldier may always answer an enemy who just landed a hit on him.
            double allowed = urgentAttacker ? Math.max(limit, Math.max(8.0, s.unit.reach + 5.0))
                    : recovering ? limit : localThreat ? Math.max(limit, localRadius) : limit;
            if (d > allowed) continue;
            double sc = score(s, c, d, ctx, ratio, urgentAttacker);
            // Prefer taking an available opponent over redirecting into an active duel.
            // This is a soft preference, not a restriction: a soldier may still join that fight
            // when the lane, pressure, or lack of alternatives makes it the right decision.
            if (!defending && c.combatTarget instanceof SoldierEntity engaged
                    && engaged != s && engaged.team == s.team && occupied(c))
                sc += 3.5;
            // During a formed engagement, prefer the enemy in this soldier's own frontage lane.
            // This keeps the line distributed across its width instead of letting nearby men drift
            // toward the same attractive target in the centre. Rescue/intercept targets still use
            // the support system above and are not constrained by this lane preference.
            Squad ownFormation = SquadManager.get(s.squadId);
            if (ownFormation != null && ownFormation.engaged && ownFormation.centroid != null) {
                double yaw = ownFormation.yaw * Mth.DEG_TO_RAD;
                double lx = Math.cos(yaw), lz = Math.sin(yaw);
                double soldierLane = (slotPos.x - ownFormation.centroid.x) * lx
                        + (slotPos.z - ownFormation.centroid.z) * lz;
                double enemyLane = (c.getX() - ownFormation.centroid.x) * lx
                        + (c.getZ() - ownFormation.centroid.z) * lz;
                double laneError = Math.abs(enemyLane - soldierLane);
                // Keep men working across their own part of the frontage. Make the preference strong
                // enough to beat a small distance advantage, but soften it for an existing target so
                // soldiers do not churn targets while the lines move.
                double lanePenalty = Math.min(7.0, laneError * 0.55);
                if (c == s.combatTarget) lanePenalty *= 0.35;
                sc += lanePenalty;
            }
            // Immediate self-defense outranks lane preference and an existing target, but only briefly.
            if (urgentAttacker) sc -= 18.0;
            if (sc < bs) { bs = sc; best = c; bestOverShoulder = overShoulder; }
        }
        s.supportFire = best != null && bestOverShoulder;
        // Target selection needs hysteresis: a moving front, a temporary crowding block, or
        // a one-update lane change should not make a soldier drop a perfectly valid opponent.
        // Keep his current foe slightly beyond the normal acquisition leash, but never chase
        // indefinitely or retain a target that has become invalid / deliberately avoided.
        if (best == null && s.combatTarget instanceof SoldierEntity current
                && current.isAlive() && current.team != s.team && threats.contains(current)
                && !blocked(s, current) && !behindIntactFormation(s, current)
                && !friendlyBlocksLane(s, current, friendlies)) {
            double currentDistance = Math.sqrt(Math.min(current.distanceToSqr(slotPos), current.distanceToSqr(s)));
            double retainRange = Math.max(near + 3.0, Formation.SPACING * 5.0);
            if (currentDistance <= retainRange && s.distanceToSqr(current) <= sq(6.0)) best = current;
        }
        return best;
    }

    // ------------------------------------------------------------------ assisting

    private static double ringRadius(SoldierEntity s) { return Math.max(1.4, s.unit.reach * 0.8); }

    /**
     * A spot on the ring round the foe at a fixed WORLD bearing. The ring used to turn with the foe's facing, and a foe
     * fighting his attacker turns to face him, so a man who wanted "behind him" chased a spot that kept running away:
     * two men circling each other for ever. The bearing is now picked once (relative to the foe's facing at that
     * moment) and then stays put.
     */
    private static Vec3 ringWorld(SoldierEntity foe, double bearing, double r) {
        return new Vec3(foe.getX() + Math.cos(bearing) * r, foe.getY(), foe.getZ() + Math.sin(bearing) * r);
    }

    private static Vec3 ringAt(SoldierEntity foe, double angle, double r) {
        double fy = foe.yBodyRot * Mth.DEG_TO_RAD;
        double fx = -Math.sin(fy), fz = Math.cos(fy);
        double dx = fx * Math.cos(angle) - fz * Math.sin(angle);
        double dz = fx * Math.sin(angle) + fz * Math.cos(angle);
        return new Vec3(foe.getX() + dx * r, foe.getY(), foe.getZ() + dz * r);
    }

    /** Picks the free side of the foe (angle 0 = in front of him, PI = behind) and returns the angle. */
    private static double pickAngle(SoldierEntity s, SoldierEntity foe, Context ctx, boolean allowRear) {
        double r = ringRadius(s);
        double exposure = (occupied(foe) ? 2.5 : 1.5) + (foe.unit.shielded ? 1.0 : 0.0);
        Map<UUID, Vec3> claimed = ctx.claims.getOrDefault(foe.getUUID(), Map.of());
        Squad enemyFormation = SquadManager.get(foe.squadId);
        boolean intactRank = enemyFormation != null && !enemyFormation.routed
                && enemyFormation.members.size() >= 3;
        // Keep helpers on the front and flanks of a formed enemy line. Rear approaches are
        // reserved for isolated or routed enemies; otherwise multiple helpers converge behind
        // the same rank and turn the engagement into a circle around a small knot of soldiers.
        boolean useRear = allowRear && !intactRank;
        double[] approachAngles = useRear
                ? new double[]{0.0, Math.PI / 4.0, -Math.PI / 4.0, Math.PI / 2.0,
                        -Math.PI / 2.0, 3.0 * Math.PI / 4.0, -3.0 * Math.PI / 4.0, Math.PI}
                : intactRank
                    // Direct attackers already occupy the front. Put the limited support pair on
                    // opposite flanks instead of filling every angle around one defender.
                    ? new double[]{Math.PI / 2.0, -Math.PI / 2.0}
                    : new double[]{0.0, Math.PI / 4.0, -Math.PI / 4.0, Math.PI / 2.0, -Math.PI / 2.0};
        double bestA = 0.0, bestC = Double.MAX_VALUE;
        for (double a : approachAngles) {
            Vec3 p = ringAt(foe, a, r);
            double cost = exposure * Math.cos(a) + 0.2 * Math.sqrt(s.distanceToSqr(p));
            for (Vec3 q : claimed.values()) if (q.distanceToSqr(p) < 2.25) cost += 5.0;   // keep 1.5 blocks apart
            if (cost < bestC) { bestC = cost; bestA = a; }
        }
        return bestA;
    }

    /**
     * Waypoint just past the end of the enemy rank the foe stands in, on the side the man is already nearer to, or null
     * if he can walk straight in (his spot is on the foe's front/side, or he is already beside or behind the foe).
     */
    private static Vec3 flankWaypoint(SoldierEntity s, SoldierEntity foe, double angle, List<SoldierEntity> threats,
                                      UnaryOperator<Vec3> ground) {
        if (Math.cos(angle) > -0.2) return null;
        double fy = foe.yBodyRot * Mth.DEG_TO_RAD;
        double fx = -Math.sin(fy), fz = Math.cos(fy);          // foe's forward
        double lx = Math.cos(fy), lz = Math.sin(fy);           // foe's lateral
        double vx = s.getX() - foe.getX(), vz = s.getZ() - foe.getZ(), dist = Math.sqrt(vx * vx + vz * vz);
        if (dist < 4.0 || (vx * fx + vz * fz) / dist < 0.2) return null;
        double side = (vx * lx + vz * lz) >= 0 ? 1.0 : -1.0;
        double extent = 2.5;
        for (SoldierEntity e : threats) {
            if (!e.isAlive()) continue;
            double ex = e.getX() - foe.getX(), ez = e.getZ() - foe.getZ();
            if (ex * ex + ez * ez > 225.0 || Math.abs(ex * fx + ez * fz) > 4.0) continue;   // same rank, within 15 blocks
            extent = Math.max(extent, (ex * lx + ez * lz) * side + 2.0);
        }
        extent = Math.min(extent, 14.0);
        return ground.apply(new Vec3(foe.getX() + lx * side * extent, foe.getY(), foe.getZ() + lz * side * extent));
    }

    /**
     * Re-validates men who are already out of the line helping someone, refreshes where they stand (the foe moves and
     * turns) and returns them. Anyone who no longer qualifies is released and rejoins the ranks.
     */
    static List<SoldierEntity> keepAssists(Squad sq, List<SoldierEntity> mine, Context ctx, Pace pace,
                                           UnaryOperator<Vec3> ground) {
        List<SoldierEntity> free = new ArrayList<>();
        for (SoldierEntity s : mine) {
            if (s.assistTarget == null) continue;
            boolean routPursuit = s.routPursuit;
            boolean ok = !isPolearm(s.unit) && s.assistTarget instanceof SoldierEntity foe && foe.isAlive()
                    && foe.level() == s.level() && foe.team != s.team && !sq.routed
                    && s.staminaFrac >= ASSIST_DROP_STAMINA && s.phase() != CombatState.STAGGERED
                    && (routPursuit
                        ? foe.routing && !sq.hold && s.distanceToSqr(foe) <= sq(ROUT_PURSUIT_RELEASE_RANGE)
                        : (sq.attackTarget == 0 || foe.squadId == sq.attackTarget || defendingAlly(s, foe, ctx))
                            && (!sq.hold || defendingAlly(s, foe, ctx))
                            && s.distanceToSqr(foe) <= sq(pace.assistRadius * 2.0 + 6.0)
                            && !blocked(s, foe) && !behindIntactFormation(s, foe));
            if (!ok) {
                s.assistTarget = null;
                s.routPursuit = false;
                s.assistVia = null;
                s.slotIndex = -1; // re-match him into the formed ranks when he returns
                continue;
            }
            s.slotIndex = -1; // assisting men never own a formation slot
            SoldierEntity foe = (SoldierEntity) s.assistTarget;
            SoldierEntity hitBy = s.recentAttacker;
            if (hitBy != null && hitBy != foe && isRecentAttacker(s, hitBy)) {
                foe = hitBy;
                s.assistTarget = foe;
                s.routPursuit = false;
                s.assistAngle = pickAngle(s, foe, ctx, true);
                Vec3 pick = ringAt(foe, s.assistAngle, ringRadius(s));
                s.assistBearing = Math.atan2(pick.z - foe.getZ(), pick.x - foe.getX());
                s.assistVia = null;
                s.assistViaUntil = s.tickCount + 200;
            }
            if (s.assistVia != null && (s.tickCount > s.assistViaUntil || s.distanceToSqr(s.assistVia) < 6.25))
                s.assistVia = null;                                  // reached the end of the line (or gave up)
            if (s.assistVia == null) {
                List<SoldierEntity> friendlies = s.level().getEntitiesOfClass(SoldierEntity.class,
                        s.getBoundingBox().inflate(8.0), ally -> ally != s && ally.isAlive() && ally.team == s.team);
                SoldierEntity blocker = laneBlocker(s, foe, friendlies);
                if (blocker != null) {
                    s.assistVia = allyBypassWaypoint(s, foe, blocker, friendlies, ground);
                    if (s.assistVia != null) s.assistViaUntil = s.tickCount + 100;
                }
            }
            Vec3 p;
            if (s.assistVia != null) {
                p = s.assistVia;
            } else if (s.routPursuit) {
                Vec3 travel = foe.getDeltaMovement();
                double tx = travel.x, tz = travel.z;
                double travelLength = Math.sqrt(tx * tx + tz * tz);
                if (travelLength < 0.05 && foe.fleeGoal != null) {
                    tx = foe.fleeGoal.x - foe.getX();
                    tz = foe.fleeGoal.z - foe.getZ();
                    travelLength = Math.sqrt(tx * tx + tz * tz);
                }
                if (travelLength < 0.05) {
                    tx = foe.getX() - s.getX();
                    tz = foe.getZ() - s.getZ();
                    travelLength = Math.sqrt(tx * tx + tz * tz);
                }
                if (travelLength < 0.05) {
                    tx = 1.0;
                    tz = 0.0;
                    travelLength = 1.0;
                }
                double radius = Math.min(2.0, Math.max(1.2, s.unit.reach * 0.55));
                p = ground.apply(new Vec3(foe.getX() - tx / travelLength * radius, foe.getY(),
                        foe.getZ() - tz / travelLength * radius));
                s.assistBearing = Math.atan2(p.z - foe.getZ(), p.x - foe.getX());
            } else {
                p = ground.apply(ringWorld(foe, s.assistBearing, ringRadius(s)));
            }
            s.slot = p;
            s.slotYaw = (float) (Mth.atan2(-(foe.getX() - p.x), foe.getZ() - p.z) * Mth.RAD_TO_DEG);
            retarget(ctx, s, foe, p);
            free.add(s);
        }
        return free;
    }

    /**
     * Sends only a small reserve after nearby routers. The rest of the line stays committed to the battle instead of
     * turning the rout into an uncontrolled chase.
     */
    static int startRoutPursuits(Squad sq, List<SoldierEntity> idle, Set<UUID> supportOnly,
                                 List<SoldierEntity> routers, Context ctx, int alreadyFree, int squadSize,
                                 UnaryOperator<Vec3> ground) {
        if (sq.routed || sq.hold || sq.regrouping || sq.moveOrderActive || routers.isEmpty() || idle.isEmpty())
            return 0;

        int pursuitCap = Math.min(MAX_NEW_ROUT_PURSUITS, Math.max(1, (int) Math.ceil(squadSize * 0.08)));
        int freeCap = Math.max(1, squadSize / 3);
        int budget = Math.min(pursuitCap, Math.max(0, freeCap - alreadyFree));
        if (budget <= 0) return 0;

        List<SoldierEntity> order = new ArrayList<>(idle);
        order.sort(Comparator.comparingDouble((SoldierEntity s) -> routers.stream()
                .filter(r -> r.isAlive() && r.routing)
                .mapToDouble(s::distanceToSqr).min().orElse(Double.MAX_VALUE)));

        int assigned = 0;
        double acquireSq = sq(ROUT_PURSUIT_ACQUIRE_RANGE);
        for (SoldierEntity s : order) {
            if (budget <= 0) break;
            if (supportOnly.contains(s.getUUID()) || isPolearm(s.unit) || s.staminaFrac < ASSIST_MIN_STAMINA
                    || s.morale < 30 || s.tickCount < s.recoverUntil || s.phase() == CombatState.STAGGERED)
                continue;

            SoldierEntity best = null;
            double bestScore = Double.MAX_VALUE;
            for (SoldierEntity foe : routers) {
                if (!foe.isAlive() || !foe.routing || foe.level() != s.level()
                        || (sq.attackTarget != 0 && foe.squadId != sq.attackTarget)) continue;
                double distanceSq = s.distanceToSqr(foe);
                if (distanceSq > acquireSq) continue;
                int load = ctx.loads.getOrDefault(foe.getUUID(), 0);
                if (load >= 2) continue;
                double score = Math.sqrt(distanceSq) + load * 3.0;
                if (score < bestScore) { bestScore = score; best = foe; }
            }
            if (best == null) continue;

            releaseLane(ctx, s);
            s.assistTarget = best;
            s.routPursuit = true;
            s.assistVia = null;
            s.assistViaUntil = s.tickCount + 200;
            s.slotIndex = -1;

            double dx = s.getX() - best.getX(), dz = s.getZ() - best.getZ();
            if (dx * dx + dz * dz < 1.0e-4) {
                double angle = (s.getUUID().hashCode() & 0xFFFF) * (Math.PI * 2.0 / 65536.0);
                dx = Math.cos(angle);
                dz = Math.sin(angle);
            }
            s.assistBearing = Math.atan2(dz, dx);
            Vec3 p = ground.apply(ringWorld(best, s.assistBearing, ringRadius(s)));
            s.slot = p;
            s.slotYaw = (float) (Mth.atan2(-(best.getX() - p.x), best.getZ() - p.z) * Mth.RAD_TO_DEG);
            retarget(ctx, s, best, p);
            idle.remove(s);
            budget--;
            assigned++;
        }
        return assigned;
    }

    /**
     * Lets men with nothing to hit help someone who needs it. Closest-to-the-fight first, capped by how loose this
     * squad's ranks may be at the current pace and how rested it is.
     */
    static void startAssists(Squad sq, List<SoldierEntity> idle, Set<UUID> supportOnly,
                             List<SoldierEntity> threats, Context ctx, Pace pace, float avgStamina,
                             int alreadyFree, int squadSize, double ratio, UnaryOperator<Vec3> ground) {
        if (sq.routed || threats.isEmpty() || idle.isEmpty()) return;
        // Numerical edge (0 = even or worse, 1 = two-to-one or better): a bigger army frees a bigger share of its men and
        // lets them look farther, so the rear ranks join the fight instead of watching the front line.
        double edge = Mth.clamp((ratio - 1.0) / 1.0, 0.0, 1.0);
        double fraction = pace.freeFraction + (1.0 - pace.freeFraction) * 0.5 * edge;
        int maxFree = sq.hold ? Math.max(1, squadSize / 5)
                : Math.min((int) Math.ceil(squadSize * fraction * Mth.clamp(avgStamina * 1.5f, 0.3f, 1.0f)),
                        Math.max(1, squadSize / 3)); // keep at least two-thirds of the squad in its main ranks
        // A genuine rescue may use one extra support slot beyond the normal flank/reserve cap.
        if (!sq.hold && !supportOnly.isEmpty()) maxFree = Math.min(squadSize, Math.max(maxFree, alreadyFree + 1));
        int budget = Math.min(MAX_NEW_ASSISTS, maxFree - alreadyFree);
        if (budget <= 0) return;

        double radius = sq.hold ? 6.0 : pace.assistRadius * (1.0 + 0.6 * edge);
        // order the idle men by how near the nearest foe is
        Map<SoldierEntity, Double> nearest = new HashMap<>();
        for (SoldierEntity s : idle) {
            double bd = Double.MAX_VALUE;
            for (SoldierEntity c : threats) bd = Math.min(bd, s.distanceToSqr(c));
            nearest.put(s, bd);
        }
        List<SoldierEntity> order = new ArrayList<>(idle);
        order.sort(Comparator.<SoldierEntity>comparingInt(s -> supportOnly.contains(s.getUUID()) ? 0 : 1)
                .thenComparingDouble(nearest::get));

        for (SoldierEntity s : order) {
            if (budget <= 0) break;
            // Polearms remain in their assigned ranks; peeling them into flank/support waypoints
            // removes their reach advantage and pulls the whole pike line into melee range.
            if (isPolearm(s.unit)) continue;
            if (s.staminaFrac < ASSIST_MIN_STAMINA || s.morale < 30 || s.tickCount < s.recoverUntil || s.phase() == CombatState.STAGGERED) continue;
            double reachR = radius * (s.idleTicks > 80 ? 1.5 : 1.0);
            if (nearest.get(s) > reachR * reachR) continue;        // too far for this man (restless men look farther)
            SoldierEntity best = null;
            SoldierEntity bestBlocker = null;
            double bs = Double.MAX_VALUE;
            boolean peelingForSupport = supportOnly.contains(s.getUUID());
            List<SoldierEntity> friendlies = s.level().getEntitiesOfClass(SoldierEntity.class,
                    s.getBoundingBox().inflate(8.0), ally -> ally != s && ally.isAlive() && ally.team == s.team);
            for (SoldierEntity c : threats) {
                if (!c.isAlive() || blocked(s, c) || behindIntactFormation(s, c)
                        || (peelingForSupport && !defendingAlly(s, c, ctx))
                        || (sq.hold && !defendingAlly(s, c, ctx))) continue;
                double d = Math.sqrt(s.distanceToSqr(c));
                if (d > reachR) continue;
                SoldierEntity blocker = laneBlocker(s, c, friendlies);
                boolean laneBypass = blocker != null;
                double sc = score(s, c, d, ctx, ratio, false, laneBypass);
                // A blocked target is worth approaching from another angle when the normal lane is occupied.
                if (laneBypass) sc -= 1.0;
                if (sc < bs) { bs = sc; best = c; bestBlocker = blocker; }
            }
            if (best == null) continue;
            s.assistTarget = best;
            s.routPursuit = false;
            s.slotIndex = -1; // release his old rank slot while he is out supporting
            s.assistAngle = pickAngle(s, best, ctx, edge >= 0.25);
            Vec3 pick = ringAt(best, s.assistAngle, ringRadius(s));
            s.assistBearing = Math.atan2(pick.z - best.getZ(), pick.x - best.getX());     // freeze it in world space
            Vec3 p = ground.apply(ringWorld(best, s.assistBearing, ringRadius(s)));
            retarget(ctx, s, best, p);
            // when we outnumber them, a man who has to reach the far side of his foe walks round the end of the enemy
            // line instead of pushing through it
            s.assistVia = bestBlocker != null
                    ? allyBypassWaypoint(s, best, bestBlocker, friendlies, ground) : null;
            if (s.assistVia == null && !sq.hold && edge >= 0.25)
                s.assistVia = flankWaypoint(s, best, s.assistAngle, threats, ground);
            s.assistViaUntil = s.tickCount + 200;
            Vec3 goal = s.assistVia != null ? s.assistVia : p;
            s.slot = goal;
            s.slotYaw = (float) (Mth.atan2(-(best.getX() - goal.x), best.getZ() - goal.z) * Mth.RAD_TO_DEG);
            budget--;
        }
    }

    // ------------------------------------------------------------------ formation vs. attackers

    /**
     * If most of the men hitting this squad are coming from outside its front arc, returns the heading (degrees) the
     * squad should wheel toward; NaN otherwise. Never used while holding or marching.
     */
    static float threatHeading(Squad sq, List<SoldierEntity> threats, Vec3 centroid) {
        int front = 0, side = 0;
        double sx = 0, sz = 0;
        for (SoldierEntity e : threats) {
            if (!(e.combatTarget instanceof SoldierEntity f) || f.squadId != sq.id) continue;
            if (e.distanceToSqr(f) > 64.0) continue;
            double vx = e.getX() - centroid.x, vz = e.getZ() - centroid.z;
            if (vx * vx + vz * vz < 1e-3) continue;
            float yawTo = (float) (Mth.atan2(-vx, vz) * Mth.RAD_TO_DEG);
            if (Math.abs(Mth.wrapDegrees(yawTo - sq.yaw)) < 55f) front++;
            else { side++; sx += vx; sz += vz; }
        }
        if (side < 3 || side <= front) return Float.NaN;
        return (float) (Mth.atan2(-sx, sz) * Mth.RAD_TO_DEG);
    }
}
