package com.warbanner.battle;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Individual morale (0-100) and routing. Every soldier carries his own morale and decides for himself when to break.
 *
 * Stages (see the constants): 80+ confident, 60+ steady, 40+ worried, 20+ shaken, below 20 routing.
 *
 * What moves a man's morale (nothing changes it for no reason):
 *  - friends dying near him (squad mates hurt more), enemies dying near him (lifts him), a kill he makes (+3)
 *  - the squad leader dying (everyone in the squad)
 *  - men near him breaking and running (panic, falls off with distance)
 *  - being hit from behind or the side, being attacked by two or more enemies, being cut off from friends, being spent
 *  - every two seconds morale drifts toward a baseline set by the odds (60 outnumbering 1.5:1, 40 outnumbered 1.5:1)
 *  - a living, steady squad leader nearby steadies him (weaker with distance, stronger for an experienced leader)
 *
 * Every loss is scaled by {@link #susceptibility}: veterans (SoldierEntity.veterancy, 0..1) resist, and so does a man
 * close to his leader. Nothing here depends on squad size.
 */
final class Morale {
    // ---- tunables: stage boundaries and timings (all in one place)
    static final int CONFIDENT = 80, STEADY = 60, WORRIED = 40, ROUT_AT = 20;
    static final int HARD_ROUT = 5;                      // below this a recently rallied man breaks again regardless of the lock
    static final int RALLY_AT = 40;                      // a fleeing man must be back at this morale to rally
    static final int MIN_FLEE_TICKS = 100;               // a man runs for at least 5 s before he can rally
    static final int RALLY_LOCK_TICKS = 600;             // 30 s after rallying he cannot be routed again (unless HARD_ROUT)
    static final int RECOVER_TICKS = 240;                // 12 s after rallying he only fights what is on him
    static final double SAFE_DIST = 24.0;                // no enemy this close = a fleeing man is out of danger
    static final double PANIC_RADIUS = 10.0;             // a man breaking shakes friends within this range
    static final double PANIC_STRENGTH = 7.0;            // morale lost by a friend standing right beside him
    static final double WITNESS_RADIUS = 8.0;            // men within this range of a death / a rout see it
    static final double LEADER_RADIUS = 14.0;            // base reach of the squad leader's influence

    private Morale() {}

    static void add(SoldierEntity s, int d) { s.morale = Mth.clamp(s.morale + d, 0, 100); }

    static String stage(int m) {
        return m >= CONFIDENT ? "Confident" : m >= STEADY ? "Steady" : m >= WORRIED ? "Worried" : m >= ROUT_AT ? "Shaken" : "Routing";
    }

    // ------------------------------------------------------------------ leader and susceptibility

    static SoldierEntity leaderOf(SoldierEntity s) {
        Squad q = SquadManager.get(s.squadId);
        if (q == null || q.leader == null || !(s.level() instanceof ServerLevel sl)) return null;
        return sl.getEntity(q.leader) instanceof SoldierEntity l && l.isAlive() ? l : null;
    }

    /** 0..1: how much the squad leader steadies this man (0 if he is dead, running, reeling, or too far). */
    static double leaderInfluence(SoldierEntity s, SoldierEntity leader) {
        if (leader == null || leader == s || leader.routing || leader.phase() == CombatState.STAGGERED) return 0.0;
        double r = LEADER_RADIUS * (1.0 + 0.5 * leader.veterancy);
        double d = Math.sqrt(s.distanceToSqr(leader));
        return d >= r ? 0.0 : 1.0 - d / r;
    }

    /** Multiplier on every morale loss: 1.0 for a raw recruit, down to 0.3 for a veteran beside his leader. */
    static double susceptibility(SoldierEntity s, double leaderInfluence) {
        return (1.0 - 0.5 * s.veterancy) * (1.0 - 0.4 * leaderInfluence);
    }

    /** A morale loss that respects experience and leadership. */
    static void shock(SoldierEntity s, double amount) {
        double k = susceptibility(s, leaderInfluence(s, leaderOf(s)));
        add(s, -(int) Math.round(amount * k));
    }

    // ------------------------------------------------------------------ periodic update (every 2 s)

    private static double nearestThreatDistance(SoldierEntity s) {
        // The squad threat snapshot is centred on its formation. A router may be far from
        // that centre, so use his actual surroundings when deciding whether he is safe to rally.
        AABB area = s.getBoundingBox().inflate(SAFE_DIST);
        double best = Double.MAX_VALUE;
        for (SoldierEntity e : s.level().getEntitiesOfClass(SoldierEntity.class, area,
                enemy -> enemy != s && enemy.isAlive() && enemy.team != s.team && !enemy.routing))
            best = Math.min(best, s.distanceToSqr(e));
        return best == Double.MAX_VALUE ? SAFE_DIST + 1.0 : Math.sqrt(best);
    }

    private static boolean isolated(SoldierEntity s, List<SoldierEntity> all) {
        for (SoldierEntity o : all) if (o != s && !o.routing && s.distanceToSqr(o) < 49.0) return false;
        return true;
    }

    private static int routersNear(SoldierEntity s, List<SoldierEntity> all) {
        int n = 0;
        for (SoldierEntity o : all) if (o != s && o.routing && s.distanceToSqr(o) < WITNESS_RADIUS * WITNESS_RADIUS) n++;
        return n;
    }

    static void tick(List<SoldierEntity> all, List<SoldierEntity> threats, SoldierEntity leader,
                     TacticalAI.Context ctx, Map<UUID, Double> threatDistances) {
        int holding = 0;
        for (SoldierEntity s : all) if (!s.routing) holding++;
        double ratio = threats.isEmpty() ? 99.0 : (double) holding / threats.size();
        int baseline = threats.isEmpty() ? 50 : ratio >= 1.5 ? 60 : ratio <= 0.67 ? 40 : 50;
        for (SoldierEntity s : all) {
            double lead = leaderInfluence(s, leader);
            if (s.routing) {                                   // a fleeing man calms down once he is clear of the enemy
                int d = threatDistances.getOrDefault(s.getUUID(), SAFE_DIST) > SAFE_DIST ? 4 : 0;
                add(s, d + (int) Math.round(3 * lead));
                continue;
            }
            int d = Integer.compare(baseline, s.morale);       // drift one point toward the baseline
            double loss = 0;
            if (ctx.pressure.getOrDefault(s.getUUID(), 0) >= 2) loss += 2;   // two or more enemies on him
            if (s.staminaFrac < 0.15f) loss += 1;                              // spent
            if (isolated(s, all)) loss += 1;                                   // cut off from his friends
            if (routersNear(s, all) >= 2) loss += 1;                           // men running all around him
            d -= (int) Math.round(loss * susceptibility(s, lead));
            if (lead > 0.3) d += 1;                                            // the leader steadies him
            add(s, d);
        }
    }

    // ------------------------------------------------------------------ individual state changes

    /** Called every squad update: breaks men whose morale has gone, rallies men who have recovered. */
    static void update(Squad sq, List<SoldierEntity> all, List<SoldierEntity> threats, boolean slowTick, TacticalAI.Context ctx) {
        SoldierEntity leader = null;
        if (sq.leader != null) for (SoldierEntity s : all) if (s.getUUID().equals(sq.leader)) { leader = s; break; }
        // Reuse one local threat scan for both morale recovery and the rally decision.
        // Most routed soldiers are not yet eligible to rally, so avoid querying their area at all.
        Map<UUID, Double> threatDistances = new HashMap<>();
        for (SoldierEntity s : all) {
            if (!s.routing) continue;
            boolean rallyEligible = !s.deserting && s.tickCount - s.routStart >= MIN_FLEE_TICKS
                    && s.morale >= RALLY_AT;
            if (slowTick || rallyEligible)
                threatDistances.put(s.getUUID(), nearestThreatDistance(s));
        }
        if (slowTick) tick(all, threats, leader, ctx, threatDistances);

        // Low morale is an individual warning, not an automatic one-man rout.
        // A squad breaks when its standing morale collapses, several men have already fled,
        // or it is badly outnumbered and its morale is failing.
        int standing = 0, alreadyRouted = 0, moraleTotal = 0;
        for (SoldierEntity s : all) {
            if (s.routing) alreadyRouted++;
            else { standing++; moraleTotal += s.morale; }
        }
        double averageMorale = standing == 0 ? 0.0 : (double) moraleTotal / standing;
        boolean squadBreaking = averageMorale <= 28.0
                || alreadyRouted >= Math.max(2, (int) Math.ceil(all.size() * 0.20))
                || (threats.size() >= all.size() * 1.5 && averageMorale <= 38.0);

        for (SoldierEntity s : all) {
            if (!s.routing) {
                boolean locked = s.tickCount < s.rallyLockUntil;
                // A single man at rock-bottom morale does not abandon an otherwise steady, even fight.
                // Severe individual panic can break through only after the squad is already losing men
                // or is badly outnumbered.
                boolean hardShock = s.morale <= HARD_ROUT
                        && (alreadyRouted > 0 || threats.size() >= all.size() * 1.5);
                if (s.morale <= ROUT_AT && (squadBreaking || hardShock)
                        && (!locked || hardShock)) startRout(s);
            } else if (!s.deserting && s.tickCount - s.routStart >= MIN_FLEE_TICKS && s.morale >= RALLY_AT
                    && threatDistances.getOrDefault(s.getUUID(), SAFE_DIST) > SAFE_DIST) {
                rally(s);
            }
        }
    }

    private static void startRout(SoldierEntity s) {
        s.routing = true;
        s.deserting = s.getRandom().nextFloat() < 0.22f; // some broken men abandon the army permanently
        s.routStart = s.tickCount;
        s.fleeGoal = null; s.lastFleePos = null;
        s.combatTarget = null; s.assistTarget = null; s.assistVia = null; s.slot = null;
        s.setTarget(null);
        s.getNavigation().stop();
        s.setGlowingTag(true);                               // visible outline: this man has broken
        // panic: nearby friends see him go. Distance matters, experience and leadership protect.
        for (SoldierEntity f : s.level().getEntitiesOfClass(SoldierEntity.class, s.getBoundingBox().inflate(PANIC_RADIUS),
                x -> x != s && x.isAlive() && x.team == s.team && !x.routing)) {
            double dist = Math.sqrt(s.distanceToSqr(f));
            double near = 1.0 - dist / PANIC_RADIUS;
            if (near > 0) shock(f, PANIC_STRENGTH * near);
        }
    }

    /** The man stops running, gets his orders back, but must catch his breath and cannot break again at once. */
    static void rally(SoldierEntity s) {
        s.routing = false;
        s.setGlowingTag(false);
        s.fleeGoal = null; s.lastFleePos = null;
        s.rallyLockUntil = s.tickCount + RALLY_LOCK_TICKS;
        s.recoverUntil = s.tickCount + RECOVER_TICKS;
        SoldierStamina.restoreTo(s, 0.45f);    // KCC will not let an empty man attack; he must be able to fight again
        s.morale = Math.max(s.morale, RALLY_AT);
    }

    /** Fills the squad's stage counts for the HUD and the debug command. */
    static void countStages(Squad sq, List<SoldierEntity> all) {
        int c = 0, w = 0, sh = 0, r = 0;
        for (SoldierEntity s : all) {
            if (s.routing) r++;
            else if (s.morale >= STEADY) c++;
            else if (s.morale >= WORRIED) w++;
            else sh++;
        }
        sq.confidentN = c; sq.worriedN = w; sq.shakenN = sh; sq.routingN = r;
    }

    // ------------------------------------------------------------------ events

    static void onDeath(SoldierEntity dead, DamageSource src) {
        if (dead.level().isClientSide) return;
        Squad q = SquadManager.get(dead.squadId);
        boolean leaderDown = q != null && dead.getUUID().equals(q.leader);
        AABB box = dead.getBoundingBox().inflate(WITNESS_RADIUS + 2.0);
        for (SoldierEntity f : dead.level().getEntitiesOfClass(SoldierEntity.class, box, x -> x != dead && x.isAlive())) {
            if (f.team == dead.team) shock(f, f.squadId == dead.squadId ? 3 : 1);    // a friend falls beside him
            else add(f, 1);                                                           // an enemy falls beside him
        }
        if (leaderDown) {                                                             // the whole squad feels it
            q.leader = null;
            if (dead.level() instanceof ServerLevel sl)
                for (java.util.UUID u : q.members)
                    if (sl.getEntity(u) instanceof SoldierEntity m && m != dead && m.isAlive()) shock(m, 6);
        }
        if (src.getEntity() instanceof SoldierEntity k && k.team != dead.team) add(k, 3);
    }
}
