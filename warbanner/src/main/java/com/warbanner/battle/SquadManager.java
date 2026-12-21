package com.warbanner.battle;

import com.warbanner.WarBanner;
import com.warbanner.entity.SoldierEntity;
import com.warbanner.net.SquadInfo;
import com.warbanner.net.SquadSyncPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.pathfinder.Path;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;
import java.util.function.UnaryOperator;

@EventBusSubscriber(modid = WarBanner.MODID)
public class SquadManager {
    private static final Map<Integer, Squad> SQUADS = new LinkedHashMap<>();
    private static final Set<UUID> SOLDIERS = new HashSet<>();
    private static final Map<UUID, Integer> SELECTION = new HashMap<>();
    private static int nextId = 1;

    private static final double ENGAGE_RADIUS = 18.0;   // idle squads auto-engage enemies this close
    private static final double MARCH_RADIUS = 26.0;    // beyond this a ordered attack advances in formation

    public static boolean isSoldier(UUID id) { return SOLDIERS.contains(id); }
    public static Collection<Squad> all() { return SQUADS.values(); }
    public static Squad get(int id) { return SQUADS.get(id); }

    public static void select(UUID player, int squadId) { SELECTION.put(player, squadId); }
    public static Squad selected(UUID player) {
        Integer id = SELECTION.get(player);
        return id == null ? null : SQUADS.get(id);
    }

    public static Squad squadOf(UUID soldier) {
        for (Squad s : SQUADS.values()) if (s.members.contains(soldier)) return s;
        return null;
    }

    public static boolean canCommand(ServerPlayer p, Squad s) {
        return s.owner != null && s.owner.equals(p.getUUID());
    }

    public static Squad create(ServerLevel level, int team, int count, Vec3 anchor, float yaw, Formation f,
                               UUID owner, UnitType unit) {
        Squad squad = new Squad(nextId++, team, level.dimension(), anchor, yaw, f);
        squad.owner = owner;
        squad.centroid = anchor;
        squad.unit = unit;
        SQUADS.put(squad.id, squad);
        for (Vec3 slot : f.slots(count, anchor, yaw)) {
            SoldierEntity s = WarBanner.SOLDIER.get().create(level);
            if (s == null) continue;
            Vec3 p = groundAt(level, slot);
            s.moveTo(p.x, p.y, p.z, yaw, 0);
            s.setYHeadRot(yaw);
            s.setYBodyRot(yaw);
            s.applyUnit(unit, team);
            squad.kit.apply(s, unit);
            SoldierProfiles.onCreated(level.getServer(), s, unit, owner);   // every soldier gets a persistent identity
            squad.members.add(s.getUUID());
            SOLDIERS.add(s.getUUID());
            level.addFreshEntity(s);
        }
        return squad;
    }

    /** Re-equips every loaded man in a squad with an equipment set. */
    public static void setKit(MinecraftServer server, Squad sq, Kit kit) {
        sq.kit = kit;
        ServerLevel lvl = server.getLevel(sq.dimension);
        if (lvl == null) return;
        for (UUID u : sq.members) {
            if (lvl.getEntity(u) instanceof SoldierEntity s) {
                float health = s.getHealth(), stamina = s.stamina;
                int morale = s.morale;
                s.applyUnit(sq.unit, sq.team);
                kit.apply(s, sq.unit);
                s.setHealth(Math.min(health, s.getMaxHealth()));
                s.stamina = stamina;
                s.morale = morale;
            }
        }
    }

    /** A router who has escaped far enough permanently deserts; remove him from the live army count. */
    static void desert(SoldierEntity s, Squad sq) {
        UUID id = s.getUUID();
        sq.members.remove(id);
        SOLDIERS.remove(id);
        if (id.equals(sq.leader)) sq.leader = null;
        s.getNavigation().stop();
        s.discard();
    }

    public static void remove(MinecraftServer server, int id) {
        Squad sq = SQUADS.remove(id);
        if (sq == null) return;
        ServerLevel lvl = server.getLevel(sq.dimension);
        for (UUID u : sq.members) {
            SOLDIERS.remove(u);
            if (lvl != null) { Entity e = lvl.getEntity(u); if (e != null) e.discard(); }
        }
    }

    public static void clearAll(MinecraftServer server) {
        for (Integer id : new ArrayList<>(SQUADS.keySet())) remove(server, id);
    }

    static Vec3 groundAt(ServerLevel level, Vec3 p) {
        // Search around the requested elevation instead of taking the highest block in the
        // entire column. A heightmap can mistake a roof, tree trunk, or other structure for terrain.
        int baseY = Mth.floor(p.y);
        int x = Mth.floor(p.x), z = Mth.floor(p.z);
        int bestY = Integer.MIN_VALUE;
        double bestDelta = Double.MAX_VALUE;
        for (int y = baseY + 8; y >= baseY - 12; y--) {
            BlockPos feet = new BlockPos(x, y, z);
            BlockPos below = feet.below();
            if (!level.getFluidState(feet).isEmpty()
                    || !level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP)
                    || !level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    || !level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty())
                continue;
            double delta = Math.abs(y - p.y);
            // If a roof and the ground below are equally close, prefer the supported surface
            // below the requested point. This avoids snapping a formation onto nearby roofs.
            boolean lowerTie = Math.abs(delta - bestDelta) < 1.0e-6 && y <= baseY && bestY > baseY;
            if (delta < bestDelta || lowerTie) { bestDelta = delta; bestY = y; }
        }
        if (bestY != Integer.MIN_VALUE) return new Vec3(p.x, bestY, p.z);

        // Never fall back to the column heightmap here: it can select a roof or tree canopy
        // and teleport the formation vertically. If no nearby safe surface exists, preserve the
        // requested elevation and let navigation handle the inaccessible position. 
        return p;
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent e) {
        if (!(e.getEntity() instanceof SoldierEntity s)) return;
        Morale.onDeath(s, e.getSource());
        SoldierProfiles.onDeath(s, e.getSource());
        UUID u = s.getUUID();
        SOLDIERS.remove(u);
        for (Squad sq : SQUADS.values()) sq.members.remove(u);
    }

    static Squad nearestEnemySquad(Squad sq, double radius) {
        Squad best = null; double bd = radius * radius;
        for (Squad o : SQUADS.values()) {
            if (o.team == sq.team || o.dimension != sq.dimension || o.centroid == null) continue;
            double d = o.centroid.subtract(sq.centroid).horizontalDistanceSqr();
            if (d < bd) { bd = d; best = o; }
        }
        return best;
    }

    /** Aim attacks at the densest active pocket, using the nearest equally dense pocket as a tie-break. */
    private static Vec3 enemyConcentration(List<SoldierEntity> enemies, Vec3 fallback, Vec3 origin) {
        if (enemies == null || enemies.isEmpty()) return fallback;
        final double radiusSqr = 9.0 * 9.0;
        SoldierEntity seed = null;
        int most = 0;
        double nearest = Double.MAX_VALUE;
        for (SoldierEntity candidate : enemies) {
            if (!candidate.isAlive() || candidate.routing) continue;
            int nearby = 0;
            for (SoldierEntity other : enemies)
                if (other.isAlive() && !other.routing
                        && candidate.position().subtract(other.position()).horizontalDistanceSqr() <= radiusSqr) nearby++;
            double distance = candidate.position().subtract(origin).horizontalDistanceSqr();
            if (nearby > most || (nearby == most && nearby > 0 && distance < nearest)) {
                most = nearby;
                nearest = distance;
                seed = candidate;
            }
        }
        if (seed == null) return fallback;
        if (most == 1) return seed.position();  // a lone survivor is still the correct attack objective
        double x = 0, y = 0, z = 0;
        int count = 0;
        for (SoldierEntity other : enemies) {
            if (!other.isAlive() || other.routing
                    || seed.position().subtract(other.position()).horizontalDistanceSqr() > radiusSqr) continue;
            x += other.getX(); y += other.getY(); z += other.getZ();
            count++;
        }
        return count == 0 ? seed.position() : new Vec3(x / count, y / count, z / count);
    }

    private static final int UPDATE_TICKS = 5;

    /** How far behind his place a man may be before the formation waits for him, and how many such men it tolerates. */
    private static double tetherDist(Pace p) { return p == Pace.CHARGE ? 5.0 : p == Pace.RUN ? 3.5 : 3.0; }
    private static double tetherFrac(Pace p) { return p == Pace.CHARGE ? 0.6 : p == Pace.RUN ? 0.4 : 0.25; }

    private static void notifyOwner(MinecraftServer server, Squad sq, String text) {
        if (sq.owner == null) return;
        ServerPlayer p = server.getPlayerList().getPlayer(sq.owner);
        if (p != null) p.sendSystemMessage(Component.literal(text));
    }

    /**
     * Degrees per squad update the formation may turn. Limited so the man on the outside of the line is never asked to
     * move faster than the squad's pace while the line wheels (the old fixed 12 deg made wide lines sprint round).
     */
    private static float turnRate(Squad sq, int men, Pace pace) {
        int w = sq.formation == Formation.WEDGE ? (int) Math.sqrt(2.0 * men) : Math.min(sq.effectiveWidth(), Math.max(1, men));
        double half = Math.max(1.5, w * Formation.SPACING / 2.0);
        double perUpdate = pace.anchorStep * UPDATE_TICKS;
        return (float) Mth.clamp(Math.toDegrees(0.9 * perUpdate / half), 2.0, 12.0);
    }

    /** Rotate the slot grid around the soldiers' centre, not around the front-rank anchor. */
    private static void rotateAnchorAroundCentroid(Squad sq, float nextYaw) {
        float delta = Mth.wrapDegrees(nextYaw - sq.yaw);
        if (Math.abs(delta) < 0.001f) {
            sq.yaw = nextYaw;
            return;
        }
        if (sq.centroid != null) {
            double radians = delta * Mth.DEG_TO_RAD;
            double cos = Math.cos(radians), sin = Math.sin(radians);
            double dx = sq.anchor.x - sq.centroid.x;
            double dz = sq.anchor.z - sq.centroid.z;
            sq.anchor = new Vec3(sq.centroid.x + dx * cos - dz * sin, sq.anchor.y,
                    sq.centroid.z + dx * sin + dz * cos);
        }
        sq.yaw = nextYaw;
    }

    /** Clears cached marching state whenever a goal is cancelled or completed. */
    static void clearFormationRoute(Squad sq) {
        sq.formationPath = null;
        sq.formationPathTarget = null;
        sq.formationPathNode = 0;
        sq.formationPathRefreshAt = 0;
        sq.formationProgressPosition = null;
        sq.formationProgressTick = 0;
        sq.formationProgressNode = -1;
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post e) {
        MinecraftServer server = e.getServer();
        if (server.getTickCount() % UPDATE_TICKS != 0) return;   // 4 Hz squad update

        // ---- pass 1: resolve loaded soldiers, prune, centroid, health
        Map<Squad, List<SoldierEntity>> alive = new HashMap<>();
        Iterator<Squad> it = SQUADS.values().iterator();
        while (it.hasNext()) {
            Squad sq = it.next();
            ServerLevel level = server.getLevel(sq.dimension);
            if (level == null) continue;
            List<SoldierEntity> list = new ArrayList<>();
            sq.members.removeIf(u -> {
                Entity en = level.getEntity(u);
                if (en instanceof SoldierEntity s && s.isAlive()) { list.add(s); return false; }
                if (en == null) return false;   // unloaded chunk: keep
                SOLDIERS.remove(u);
                return true;
            });
            if (sq.members.isEmpty()) { it.remove(); continue; }
            if (!list.isEmpty()) {
                double cx = 0, cy = 0, cz = 0; float hp = 0, maxHp = 0;
                double totalMorale = 0;
                boolean anyHeld = false;
                for (SoldierEntity a : list) if (!a.routing) anyHeld = true;
                int held = 0;
                for (SoldierEntity a : list) {
                    hp += a.getHealth(); maxHp += a.getMaxHealth();
                    totalMorale += a.morale;
                    if (a.routing && anyHeld) continue;        // men running away do not drag the squad's centre with them
                    cx += a.getX(); cy += a.getY(); cz += a.getZ(); held++;
                }
                sq.centroid = new Vec3(cx / held, cy / held, cz / held);
                if (sq.leader == null || list.stream().noneMatch(a -> a.getUUID().equals(sq.leader) && !a.routing)) {
                    SoldierEntity replacement = list.stream().filter(a -> !a.routing).findFirst().orElse(list.get(0));
                    sq.leader = replacement.getUUID();         // replace a dead, missing, or routed leader with a man still holding the line
                }
                sq.healthPct = maxHp > 0 ? Math.round(100f * hp / maxHp) : 100;
                sq.morale = list.size() > 0 ? (int) (totalMorale / list.size()) : 0;
            } else {
                sq.centroid = sq.anchor;
            }

            // (routing is individual now: see Morale.update in pass 2)
            alive.put(sq, list);
        }

        // ---- pass 2: engagement decisions and movement
        TacticalAI.Context ctx = TacticalAI.begin(alive.values());
        ContactLine.update(alive);
        for (Squad sq : SQUADS.values()) {
            List<SoldierEntity> mine = alive.get(sq);
            ServerLevel level = server.getLevel(sq.dimension);
            if (mine == null || level == null) continue;

            if (sq.attackTarget != 0 && !SQUADS.containsKey(sq.attackTarget)) {   // target destroyed: regroup here
                sq.attackTarget = 0; sq.settled = false; sq.goal = null; clearFormationRoute(sq);
                if (!sq.engaged) sq.anchor = sq.centroid;      // an engaged line reforms where it stands
            }
            if (!sq.regrouping && !sq.moveOrderActive && sq.attackTarget == 0 && sq.settled && sq.goal == null && !sq.hold) {   // idle squads defend themselves
                Squad near = nearestEnemySquad(sq, ENGAGE_RADIUS);
                if (near != null) sq.attackTarget = near.id;
            }
            Squad tsq = sq.attackTarget != 0 ? SQUADS.get(sq.attackTarget) : null;
            List<SoldierEntity> enemies = tsq != null ? alive.get(tsq) : null;
            List<SoldierEntity> targetEnemies = enemies == null ? List.of()
                    : enemies.stream().filter(enemy -> enemy.isAlive() && !enemy.routing).toList();
            boolean hasTarget = !sq.regrouping && tsq != null && !targetEnemies.isEmpty() && tsq.centroid != null;
            // Members absent from the loaded-entity list are in unloaded chunks, not necessarily dead.
            // Preserve an attack order while any target members are unloaded so it can resume when they load.
            boolean targetHasUnloadedMembers = tsq != null && tsq.members.size() > (enemies == null ? 0 : enemies.size());
            if (tsq != null && !hasTarget && !targetHasUnloadedMembers && sq.attackTarget != 0) {
                // Do not keep marching toward a squad that has no formed soldiers left to fight.
                sq.attackTarget = 0;
                sq.engaged = false;
                sq.engagedTarget = 0;
                sq.goal = null;
                clearFormationRoute(sq);
                sq.goalYaw = Float.NaN;
                tsq = null;
            }

            // All nearby hostiles still affect morale and routing.
            List<SoldierEntity> threats = new ArrayList<>();
            List<SoldierEntity> routedEnemies = new ArrayList<>();
            for (Squad o : SQUADS.values()) {
                if (o.team == sq.team || o.dimension != sq.dimension || o.centroid == null) continue;
                List<SoldierEntity> ol = alive.get(o);
                if (ol == null) continue;
                boolean squadNearby = o.centroid.subtract(sq.centroid).horizontalDistanceSqr() <= 30.0 * 30.0;
                for (SoldierEntity enemy : ol) {
                    if (enemy.routing) {
                        boolean closeEnoughToPursue = false;
                        for (SoldierEntity own : mine) {
                            if (!own.routing && own.distanceToSqr(enemy) <= 16.0 * 16.0) {
                                closeEnoughToPursue = true;
                                break;
                            }
                        }
                        if (closeEnoughToPursue) routedEnemies.add(enemy);
                        continue;
                    }
                    // A squad can stretch far beyond its centroid during a flank, chase, or retreat.
                    // Keep its nearby soldiers in this formation's threat picture even when the
                    // enemy squad's average position is outside the normal scan radius.
                    boolean locallyNearby = squadNearby;
                    if (!locallyNearby) {
                        for (SoldierEntity own : mine) {
                            if (!own.routing && own.distanceToSqr(enemy) <= 30.0 * 30.0) {
                                locallyNearby = true;
                                break;
                            }
                        }
                    }
                    if (locallyNearby) threats.add(enemy);
                }
            }

            // During an explicit attack order, target the assigned squad first. Other squads only
            // enter the combat candidate list when one of them is actively attacking this formation.
            List<SoldierEntity> combatThreats = threats;
            if (hasTarget) {
                Set<UUID> ownIds = new HashSet<>();
                for (SoldierEntity soldier : mine) ownIds.add(soldier.getUUID());
                Map<UUID, SoldierEntity> focused = new LinkedHashMap<>();
                for (SoldierEntity enemy : targetEnemies) focused.put(enemy.getUUID(), enemy);
                for (SoldierEntity enemy : threats) {
                    if (focused.containsKey(enemy.getUUID())) continue;
                    if (enemy.combatTarget instanceof SoldierEntity victim && ownIds.contains(victim.getUUID())) {
                        double defenseRange = enemy.unit.reach + 2.5;
                        if (enemy.distanceToSqr(victim) <= defenseRange * defenseRange)
                            focused.put(enemy.getUUID(), enemy);
                    }
                }
                combatThreats = new ArrayList<>(focused.values());
            }

            // A fresh hit is a defensive exception to explicit attack-order focus. Include the actual
            // attacker even if he is not currently assigned to this soldier or this squad's target pocket.
            Set<UUID> includedThreats = new HashSet<>();
            for (SoldierEntity enemy : combatThreats) includedThreats.add(enemy.getUUID());
            for (SoldierEntity soldier : mine) {
                SoldierEntity attacker = soldier.recentAttacker;
                if (soldier.routing || !TacticalAI.isRecentAttacker(soldier, attacker)
                        || attacker.level() != level || !includedThreats.add(attacker.getUUID())) continue;
                if (combatThreats == threats) combatThreats = new ArrayList<>(threats);
                combatThreats.add(attacker);
            }

            // individual morale: every man breaks or rallies on his own; the broken run, the rest carry on
            List<SoldierEntity> everyone = mine;
            for (SoldierEntity s : everyone) s.staminaFrac = SoldierStamina.fraction(s);
            Morale.update(sq, everyone, threats, server.getTickCount() % 40 == 0, ctx);
            mine = new ArrayList<>();
            for (SoldierEntity s : everyone) {
                if (s.routing) Rout.flee(level, s, threats, sq);
                else mine.add(s);
            }
            Morale.countStages(sq, everyone);
            boolean broken = sq.routingN * 2 >= everyone.size();
            if (broken != sq.routed) {
                sq.routed = broken;
                if (!broken) {
                    beginRegroup(level, sq);
                    hasTarget = false;
                    tsq = null;
                    enemies = null;
                }
                notifyOwner(server, sq, broken
                        ? "Squad #" + sq.id + " has broken! (" + sq.routingN + " of " + everyone.size() + " running)"
                        : "Squad #" + sq.id + " is regrouping away from the enemy.");
            }
            if (mine.isEmpty()) continue;                      // everyone has fled

            // movement order in force: what the squad can actually sustain, given how tired it is
            Pace eff = resolvePace(sq, mine);
            float avgStamina = sq.staminaPct / 100f;

            Vec3 enemyFocus = hasTarget
                    ? enemyConcentration(targetEnemies, tsq.anchor, sq.centroid != null ? sq.centroid : sq.anchor) : null;
            double dist = hasTarget ? Math.sqrt(enemyFocus.subtract(sq.anchor).horizontalDistanceSqr()) : 0;
            boolean continuingEngagement = hasTarget && sq.engaged && sq.engagedTarget == tsq.id;
            double engageLimit = MARCH_RADIUS + (continuingEngagement ? 6.0 : 0.0);
            if (hasTarget && dist <= engageLimit) {
                sq.goal = null;
                clearFormationRoute(sq);
                advanceLine(level, sq, mine, tsq, targetEnemies, enemyFocus, eff);   // ENGAGE: close on the densest enemy pocket
            } else {
                sq.engaged = false;
                sq.engagedTarget = 0;
                if (hasTarget) {                           // MARCH: advance in formation toward the densest enemy pocket
                    Vec3 dir = enemyFocus.subtract(sq.anchor);
                    double len = Math.sqrt(dir.horizontalDistanceSqr());
                    if (len > 1) {
                        dir = new Vec3(dir.x / len, 0, dir.z / len);
                        sq.goal = enemyFocus.subtract(dir.scale(16));
                        sq.goalYaw = (float) (Mth.atan2(-dir.x, dir.z) * Mth.RAD_TO_DEG);
                    }
                }
                advanceToGoal(level, sq, mine, eff);
            }
            if (sq.goal != null) sq.settled = false;
            else clearFormationRoute(sq);

            // wheel to face men who are hitting the flank or rear
            if (!sq.hold && !sq.engaged && !sq.moveOrderActive && sq.goal == null) {
                float heading = TacticalAI.threatHeading(sq, threats, sq.centroid);
                if (!Float.isNaN(heading) && Math.abs(Mth.wrapDegrees(heading - sq.yaw)) > 55f)
                    rotateAnchorAroundCentroid(sq,
                            Mth.approachDegrees(sq.yaw, heading, Math.min(4f, turnRate(sq, mine.size(), eff))));
            }

            holdRanks(level, sq, mine, combatThreats, routedEnemies, ctx, eff, avgStamina);
            drainStamina(mine);
            ShieldPush.update(sq, mine, level);
        }
    }

    private static boolean pursuingSquad(SoldierEntity enemy, Squad sq) {
        return enemy.combatTarget instanceof SoldierEntity victim
                && victim.team == sq.team && victim.squadId == sq.id;
    }

    private static double nearestEnemyDistance(Vec3 position, List<SoldierEntity> enemies) {
        double nearest = Double.MAX_VALUE;
        for (SoldierEntity enemy : enemies)
            if (enemy.isAlive() && !enemy.routing)
                nearest = Math.min(nearest, position.subtract(enemy.position()).horizontalDistanceSqr());
        return nearest == Double.MAX_VALUE ? Double.MAX_VALUE : Math.sqrt(nearest);
    }

    /** Finds room to reform using actual enemy soldiers, especially anyone actively chasing this squad. */
    private static Vec3 regroupDestination(ServerLevel level, Squad sq, Vec3 away, List<SoldierEntity> enemies) {
        Vec3 best = null;
        double bestScore = -Double.MAX_VALUE;
        SoldierEntity pathfinder = null;
        double nearestPathfinder = Double.MAX_VALUE;
        for (UUID id : sq.members) {
            if (!(level.getEntity(id) instanceof SoldierEntity soldier) || soldier.routing) continue;
            double distanceToCenter = soldier.distanceToSqr(sq.centroid);
            if (distanceToCenter < nearestPathfinder) {
                nearestPathfinder = distanceToCenter;
                pathfinder = soldier;
            }
        }
        double currentClearance = nearestEnemyDistance(sq.centroid, enemies);
        double minimumClearance = currentClearance == Double.MAX_VALUE ? 0.0
                : Math.max(8.0, Math.min(18.0, currentClearance - 2.0));
        double[] distances = {28.0, 36.0, 44.0};
        double[] angles = {0.0, 0.35, -0.35, 0.70, -0.70, 1.05, -1.05, Math.PI};
        for (double distance : distances) {
            for (double angle : angles) {
                double cos = Math.cos(angle), sin = Math.sin(angle);
                double dx = away.x * cos - away.z * sin;
                double dz = away.x * sin + away.z * cos;
                Vec3 candidate = groundAt(level, sq.centroid.add(dx * distance, 0, dz * distance));
                if (Math.abs(candidate.y - sq.centroid.y) > 6.0) continue;

                BlockPos feet = BlockPos.containing(candidate);
                BlockPos below = feet.below();
                if (!level.getFluidState(feet).isEmpty()
                        || !level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP)
                        || !level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                        || !level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty())
                    continue;
                if (pathfinder != null) {
                    var path = pathfinder.getNavigation().createPath(candidate.x, candidate.y, candidate.z, 1);
                    if (path == null || !path.canReach()) continue;
                }

                double nearestEnemy = Double.MAX_VALUE;
                int nearbyEnemies = 0, nearbyPursuers = 0;
                for (SoldierEntity enemy : enemies) {
                    if (!enemy.isAlive() || enemy.routing) continue;
                    double enemyDistanceSq = candidate.subtract(enemy.position()).horizontalDistanceSqr();
                    nearestEnemy = Math.min(nearestEnemy, enemyDistanceSq);
                    if (enemyDistanceSq <= 24.0 * 24.0) nearbyEnemies++;
                    if (enemyDistanceSq <= 32.0 * 32.0 && pursuingSquad(enemy, sq)) nearbyPursuers++;
                }
                double clearance = nearestEnemy == Double.MAX_VALUE ? 80.0 : Math.sqrt(nearestEnemy);
                // Do not send a rallied squad to a point that is closer to the enemy than where it
                // started, or directly into an enemy already within striking distance.
                if (clearance < minimumClearance || clearance < 8.0) continue;
                double score = Math.min(clearance, 80.0) * 2.0
                        - nearbyEnemies * 7.0 - nearbyPursuers * 14.0
                        + distance * 0.12 - Math.abs(candidate.y - sq.centroid.y) * 2.0
                        + (dx * away.x + dz * away.z) * 8.0;
                if (score > bestScore) { bestScore = score; best = candidate; }
            }
        }
        // If every retreat candidate is unsafe or inaccessible, reform where the squad already
        // stands rather than walking toward a nearby pursuer.
        return best != null ? best : sq.centroid;
    }

    /** Disengage after the squad rallies; face away from the closest active pursuer, not just its squad centroid. */
    private static void beginRegroup(ServerLevel level, Squad sq) {
        List<SoldierEntity> enemies = new ArrayList<>();
        SoldierEntity closestEnemy = null, closestPursuer = null;
        double nearestEnemySq = Double.MAX_VALUE, nearestPursuerSq = Double.MAX_VALUE;
        for (Squad other : SQUADS.values()) {
            if (other.team == sq.team || other.dimension != sq.dimension) continue;
            for (UUID id : other.members) {
                if (!(level.getEntity(id) instanceof SoldierEntity enemy) || !enemy.isAlive() || enemy.routing) continue;
                enemies.add(enemy);
                double distance = enemy.distanceToSqr(sq.centroid);
                if (distance < nearestEnemySq) { nearestEnemySq = distance; closestEnemy = enemy; }
                if (pursuingSquad(enemy, sq) && distance < nearestPursuerSq) {
                    nearestPursuerSq = distance;
                    closestPursuer = enemy;
                }
            }
        }
        SoldierEntity threat = closestPursuer != null ? closestPursuer : closestEnemy;
        Vec3 away;
        if (threat != null) {
            away = sq.centroid.subtract(threat.position());
        } else {
            Squad enemy = nearestEnemySquad(sq, 90.0);
            if (enemy != null && enemy.centroid != null) away = sq.centroid.subtract(enemy.centroid);
            else {
                double yaw = sq.yaw * Mth.DEG_TO_RAD;
                away = new Vec3(-Math.sin(yaw), 0, -Math.cos(yaw));
            }
        }
        double len = Math.sqrt(away.horizontalDistanceSqr());
        if (len < 1.0e-4) away = new Vec3(0, 0, -1);
        else away = new Vec3(away.x / len, 0, away.z / len);
        Vec3 retreat = regroupDestination(level, sq, away, enemies);
        sq.attackTarget = 0;
        sq.engaged = false;
        sq.engagedTarget = 0;
        sq.yielding = false;
        sq.hold = false;
        sq.regroupPace = sq.pace;
        sq.regrouping = true;
        sq.moveOrderActive = false;
        sq.anchor = sq.centroid;
        sq.goal = retreat;
        clearFormationRoute(sq);                 // regrouping starts a fresh route, never inherits an old attack/move path
        sq.travelWidth = 0;
        sq.travelWidthCandidate = 0;
        sq.travelWidthCandidateTicks = 0;
        sq.goalYaw = (float) (Mth.atan2(-away.x, away.z) * Mth.RAD_TO_DEG);
        sq.pace = Pace.RUN;
        for (UUID id : sq.members) {
            if (level.getEntity(id) instanceof SoldierEntity s) {
                s.combatTarget = null;
                s.assistTarget = null;
                s.assistVia = null;
                s.slot = null;
                s.slotIndex = -1;
            }
        }
    }

    /**
     * What pace the squad can really hold. A squad whose men are spent walks until they have caught their breath;
     * a charge that has burned most of the stamina drops to a run. Also refreshes each man's stamina reading.
     */
    private static Pace resolvePace(Squad sq, List<SoldierEntity> mine) {
        float sum = 0;
        for (SoldierEntity s : mine) { s.staminaFrac = SoldierStamina.fraction(s); sum += s.staminaFrac; }
        float avg = mine.isEmpty() ? 1f : sum / mine.size();
        sq.staminaPct = Math.round(avg * 100f);

        if (sq.winded && avg >= 0.40f) sq.winded = false;
        if (!sq.winded && avg <= 0.10f) sq.winded = true;
        Pace eff = sq.regrouping ? Pace.RUN : sq.pace;
        if (!sq.regrouping && sq.winded) eff = Pace.WALK;
        else if (!sq.regrouping && eff == Pace.CHARGE && avg < 0.30f) eff = Pace.RUN;
        sq.effPace = eff;

        for (SoldierEntity s : mine) {
            s.tired = s.staminaFrac < 0.20f;
            Fatigue.applySpeed(s);
            s.pace = eff != Pace.WALK && s.staminaFrac < 0.08f ? Pace.WALK : eff;   // an exhausted man falls behind
            if (s.tickCount < s.recoverUntil && s.pace == Pace.CHARGE) s.pace = Pace.RUN;   // just rallied: no charging
        }
        return eff;
    }

    /** Running and charging cost stamina only while the man is actually moving. */
    private static void drainStamina(List<SoldierEntity> mine) {
        for (SoldierEntity s : mine) {
            if (s.pace.drain <= 0) continue;
            if (s.getDeltaMovement().horizontalDistanceSqr() < 0.0036) continue;   // standing / locked in melee
            // KCC owns the combat stamina pool. Stop charging/running formation drain once a
            // soldier has a valid nearby opponent so he reaches the actual exchange with stamina.
            if (WarBanner.kingdomCombat() && s.combatTarget != null && s.combatTarget.isAlive()
                    && s.distanceToSqr(s.combatTarget) <= 36.0) continue;
            SoldierStamina.drain(s, s.pace.drain * UPDATE_TICKS);
        }
    }

    /**
     * Moves the formation anchor toward its goal at the squad's pace. It waits whenever a quarter of the men are
     * still more than three blocks off their places, so the ranks arrive together instead of strung out.
     */
    private static void advanceToGoal(ServerLevel level, Squad sq, List<SoldierEntity> mine, Pace pace) {
        if (sq.goal == null) return;
        double goalDx = sq.goal.x - sq.anchor.x, goalDz = sq.goal.z - sq.anchor.z;
        double goalDistance = Math.sqrt(goalDx * goalDx + goalDz * goalDz);
        boolean wantsYaw = !Float.isNaN(sq.goalYaw);
        if (goalDistance < 0.35) {                     // arrived: take the ordered facing, the men walk to their new places
            sq.anchor = groundAt(level, sq.goal);
            setTravelWidth(sq, mine, 0);
            sq.travelWidthCandidate = 0;
            sq.travelWidthCandidateTicks = 0;
            clearFormationRoute(sq);
            if (wantsYaw && Math.abs(Mth.wrapDegrees(sq.goalYaw - sq.yaw)) > 2f) {
                sq.yaw = sq.goalYaw;
                for (SoldierEntity s : mine) s.slotIndex = -1;        // re-deal the slots to the nearest men
            }
            sq.goal = null;
            return;
        }
        float rate = turnRate(sq, mine.size(), pace);
        // Keep the ordered formation facing throughout the march. Turning the whole slot grid
        // toward the travel bearing and then back toward goalYaw made the ranks wheel twice,
        // forcing outside soldiers to run around their places and sometimes spin the line.
        // Marching toward an enemy the line faces him as it goes; a plain move order keeps its facing until it arrives.
        if (sq.attackTarget != 0 && wantsYaw && Math.abs(Mth.wrapDegrees(sq.goalYaw - sq.yaw)) > 2f)
            rotateAnchorAroundCentroid(sq, Mth.approachDegrees(sq.yaw, sq.goalYaw, rate));

        long lagging = mine.stream().filter(s -> s.assistTarget == null && s.slot != null
                && s.distanceToSqr(s.slot) > tetherDist(pace) * tetherDist(pace)).count();
        // A manually ordered march should not let a small squad leave one straggler far
        // behind. The old strict comparison tolerated exactly one lagging man in a 4-man
        // walking formation, so the anchor kept advancing while that soldier fell further back.
        double laggingLimit = mine.size() * tetherFrac(pace);
        if (sq.moveOrderActive ? lagging >= laggingLimit : lagging > laggingLimit) return;

        Vec3 waypoint = formationWaypoint(level, sq, mine);
        if (waypoint == null) return;                           // no safe route yet; retry without driving into the obstacle
        // Terrain frontage checks are more expensive than anchor steering; 2 Hz is enough to react
        // to a corridor while avoiding repeated collision scans on every squad update.
        if (sq.formation != Formation.WEDGE && level.getServer().getTickCount() % 10 == 0)
            updateTravelWidth(level, sq, mine, waypoint);
        double dx = waypoint.x - sq.anchor.x, dz = waypoint.z - sq.anchor.z;
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < 0.35) return;
        double step = Math.min(d, pace.anchorStep * UPDATE_TICKS);
        sq.anchor = groundAt(level, sq.anchor.add(dx / d * step, 0, dz / d * step));
    }

    /**
     * Narrows only the marching frontage when the next part of the route cannot fit the selected line.
     * The player's configured formation width is never changed; a short hysteresis prevents width flicker.
     */
    private static void updateTravelWidth(ServerLevel level, Squad sq, List<SoldierEntity> mine, Vec3 waypoint) {
        int baseWidth = Math.min(sq.effectiveWidth(), mine.size());
        if (baseWidth <= 1) { setTravelWidth(sq, mine, 0); return; }
        SoldierEntity reference = nearestTo(mine, sq.anchor);
        if (reference == null) return;

        Vec3 direction = waypoint.subtract(sq.anchor);
        double distance = Math.sqrt(direction.horizontalDistanceSqr());
        if (distance < 1.0e-4) return;
        Vec3 lookAhead = sq.anchor.add(direction.x / distance * Math.min(1.4, distance), 0,
                direction.z / distance * Math.min(1.4, distance));
        int safeWidth = 1;
        for (int width = baseWidth; width >= 1; width--) {
            List<Vec3> row = sq.formation.slots(width, sq.anchor, sq.yaw, width);
            Vec3 offset = lookAhead.subtract(sq.anchor);
            boolean fits = hasSafeFooting(level, reference, row.get(0))
                    && hasSafeFooting(level, reference, row.get(0).add(offset));
            if (fits && width > 1) {
                Vec3 outer = row.get(row.size() - 1);
                fits = hasSafeFooting(level, reference, outer)
                        && hasSafeFooting(level, reference, outer.add(offset));
            }
            // The edges establish the available frontage; still check interior posts for pillars or
            // other isolated obstructions before committing to that width.
            for (int i = 1; fits && i < row.size() - 1; i++) {
                Vec3 slot = row.get(i);
                fits = hasSafeFooting(level, reference, slot)
                        && hasSafeFooting(level, reference, slot.add(offset));
            }
            if (fits) { safeWidth = width; break; }
        }

        int currentWidth = sq.travelWidth > 0 ? sq.travelWidth : baseWidth;
        if (safeWidth < currentWidth) {
            sq.travelWidthCandidate = safeWidth;
            sq.travelWidthCandidateTicks = 0;
            setTravelWidth(sq, mine, safeWidth == baseWidth ? 0 : safeWidth);
        } else if (safeWidth > currentWidth) {
            if (sq.travelWidthCandidate == safeWidth) sq.travelWidthCandidateTicks++;
            else {
                sq.travelWidthCandidate = safeWidth;
                sq.travelWidthCandidateTicks = 1;
            }
            if (sq.travelWidthCandidateTicks >= 3) {
                setTravelWidth(sq, mine, safeWidth == baseWidth ? 0 : safeWidth);
                sq.travelWidthCandidateTicks = 0;
            }
        } else {
            sq.travelWidthCandidate = safeWidth;
            sq.travelWidthCandidateTicks = 0;
        }
    }

    private static boolean hasSafeFooting(ServerLevel level, SoldierEntity reference, Vec3 requested) {
        Vec3 point = groundAt(level, requested);
        BlockPos feet = BlockPos.containing(point);
        BlockPos below = feet.below();
        if (!level.getFluidState(feet).isEmpty()
                || !level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP))
            return false;
        AABB box = reference.getBoundingBox().move(
                point.x - reference.getX(), point.y - reference.getY(), point.z - reference.getZ());
        // Check terrain only. Other soldiers occupying the planned slots must not make the
        // formation think the passage itself is too narrow.
        return level.noBlockCollision(reference, box);
    }

    private static void setTravelWidth(Squad sq, List<SoldierEntity> mine, int width) {
        if (sq.travelWidth == width) return;
        sq.travelWidth = width;
        for (SoldierEntity soldier : mine) soldier.slotIndex = -1;
    }

    /** Finds and follows a vanilla ground-navigation path for the formation anchor. */
    private static Vec3 formationWaypoint(ServerLevel level, Squad sq, List<SoldierEntity> mine) {
        int now = level.getServer().getTickCount();
        BlockPos target = BlockPos.containing(sq.goal);
        boolean targetChanged = sq.formationPathTarget == null
                || sq.formationPathTarget.distSqr(target) > 9.0; // small enemy-focus shifts should not restart a useful route
        if (targetChanged) {
            sq.formationPath = null;
            sq.formationPathTarget = target;
            sq.formationPathNode = 0;
            sq.formationPathRefreshAt = now;
            sq.formationProgressPosition = sq.anchor;
            sq.formationProgressTick = now;
            sq.formationProgressNode = -1;
        }

        if (sq.formationPath == null || now >= sq.formationPathRefreshAt) {
            SoldierEntity pathfinder = nearestTo(mine, sq.anchor);
            if (pathfinder == null) return null;
            Path path = pathfinder.getNavigation().createPath(sq.goal.x, sq.goal.y, sq.goal.z, 1);
            if (path == null || path.getNodeCount() == 0) {
                sq.formationPath = null;
                sq.formationPathRefreshAt = now + 10;
                return null;
            }
            sq.formationPath = path;
            sq.formationPathNode = 0;
            sq.formationPathRefreshAt = now + 100;
            sq.formationProgressPosition = sq.anchor;
            sq.formationProgressTick = now;
            sq.formationProgressNode = -1;
        }

        Path path = sq.formationPath;
        // A cached route can become unusable when blocks change or the anchor gets boxed in.
        // Replan only after a meaningful no-progress window, not on every crowded update.
        if (now - sq.formationProgressTick >= 30) {
            boolean advanced = sq.formationPathNode > sq.formationProgressNode;
            boolean stalled = sq.formationProgressPosition != null
                    && sq.anchor.distanceToSqr(sq.formationProgressPosition) < 0.16 && !advanced;
            if (stalled) {
                sq.formationPath = null;
                sq.formationPathRefreshAt = now;
                sq.formationProgressPosition = sq.anchor;
                sq.formationProgressTick = now;
                sq.formationProgressNode = -1;
                return null;
            }
            sq.formationProgressPosition = sq.anchor;
            sq.formationProgressTick = now;
            sq.formationProgressNode = sq.formationPathNode;
        }
        while (sq.formationPathNode < path.getNodeCount()) {
            BlockPos node = path.getNodePos(sq.formationPathNode);
            Vec3 point = new Vec3(node.getX() + 0.5, node.getY(), node.getZ() + 0.5);
            if (sq.anchor.subtract(point).horizontalDistanceSqr() > 0.64
                    || Math.abs(sq.anchor.y - point.y) > 1.0) {
                // A cached path can outlive the blocks it was planned through. Validate the next
                // step against the current terrain before moving the shared formation anchor.
                SoldierEntity reference = nearestTo(mine, sq.anchor);
                Vec3 safePoint = groundAt(level, point);
                if (reference == null || !hasSafeFooting(level, reference, safePoint)) {
                    sq.formationPath = null;
                    sq.formationPathRefreshAt = now + 10;
                    return null;
                }
                return safePoint;
            }
            sq.formationPathNode++;
        }

        if (path.canReach() && sq.anchor.subtract(sq.goal).horizontalDistanceSqr() <= 1.0
                && Math.abs(sq.anchor.y - sq.goal.y) <= 1.0)
            return groundAt(level, sq.goal);
        // The navigator found only a partial route, or the goal shifted away from the route's end.
        // Recalculate from the new position instead of pushing the anchor through terrain.
        sq.formationPath = null;
        sq.formationPathRefreshAt = now + 10;
        return null;
    }

    /** Creeps the front rank forward until it reaches the enemy, keeping the shape. */
    private static void advanceLine(ServerLevel level, Squad sq, List<SoldierEntity> mine, Squad tsq, List<SoldierEntity> enemies, Vec3 enemyFocus, Pace pace) {
        Vec3 to = enemyFocus.subtract(sq.anchor);
        float wanted = to.horizontalDistanceSqr() > 1 ? (float) (Mth.atan2(-to.x, to.z) * Mth.RAD_TO_DEG) : sq.yaw;

        if (!sq.engaged || sq.engagedTarget != tsq.id) {  // lock the front's bearing for this engagement
            sq.engaged = true;
            sq.engagedTarget = tsq.id;
            sq.goalYaw = wanted;
        }
        if (!sq.hold && !sq.yielding) {
            float nextYaw = Mth.approachDegrees(sq.yaw, sq.goalYaw, Math.min(4.0f, turnRate(sq, mine.size(), pace)));
            rotateAnchorAroundCentroid(sq, nextYaw);
        }
        if (sq.hold || sq.yielding) return;

        double yaw = sq.yaw * Mth.DEG_TO_RAD;
        double fx = -Math.sin(yaw), fz = Math.cos(yaw), lx = Math.cos(yaw), lz = Math.sin(yaw);
        int width = sq.formation == Formation.WEDGE ? (int) Math.sqrt(2.0 * mine.size()) : Math.min(sq.effectiveWidth(), mine.size());
        double half = width * Formation.SPACING / 2.0 + 1.0;
        double gap = Double.MAX_VALUE;
        for (SoldierEntity e : enemies) {
            double ex = e.getX() - sq.anchor.x, ez = e.getZ() - sq.anchor.z;
            double ahead = ex * fx + ez * fz;
            if (Math.abs(ex * lx + ez * lz) <= half && ahead > -1.0) gap = Math.min(gap, ahead);
        }
        if (gap == Double.MAX_VALUE)
            gap = (enemyFocus.x - sq.anchor.x) * fx + (enemyFocus.z - sq.anchor.z) * fz;

        // men out on assist missions are not "behind": only the ranks themselves have to be closed up
        long lagging = mine.stream().filter(s -> s.assistTarget == null && s.slot != null
                && (s.slot.x - s.getX()) * (s.slot.x - s.getX()) + (s.slot.z - s.getZ()) * (s.slot.z - s.getZ()) > tetherDist(pace) * tetherDist(pace)).count();
        if (lagging > mine.size() * tetherFrac(pace)) return;   // wait for the ranks to close up (a charge barely waits)

        double move = Mth.clamp(gap - Math.max(1.6, sq.unit.reach * 0.8), 0.0, pace.engageStep);
        sq.anchor = groundAt(level, sq.anchor.add(fx * move, 0, fz * move));
    }

    /**
     * Gives every man a place and a foe. Men already out of the line helping someone keep their post at the foe;
     * the rest fill the formation slots (front ranks first, so the man behind steps into a gap). Men in the line
     * strike whoever they can reach; the ones left with nothing to hit may peel off to help (see TacticalAI).
     */
    private static void holdRanks(ServerLevel level, Squad sq, List<SoldierEntity> mine, List<SoldierEntity> threats,
                                   List<SoldierEntity> routedEnemies, TacticalAI.Context ctx, Pace pace, float avgStamina) {
        UnaryOperator<Vec3> ground = p -> groundAt(level, p);
        double ratio = threats.isEmpty() ? 99.0 : (double) mine.size() / threats.size();
        for (SoldierEntity s : mine) {
            s.hold = sq.hold;
            s.squadId = sq.id;
            // Use the same validated recent-hit window as target selection. A stale attacker
            // reference (dead, unloaded, or in another dimension) must not keep a soldier flagged
            // as under attack and distort support / formation decisions.
            boolean recentlyHit = TacticalAI.isRecentAttacker(s, s.recentAttacker);
            s.underAttack = ctx.pressure.getOrDefault(s.getUUID(), 0) > 0 || recentlyHit;
            TacticalAI.watchStare(s, ctx);
        }

        if (sq.moveOrderActive) {
            for (SoldierEntity s : mine) {
                if (s.assistTarget != null) s.slotIndex = -1;
                s.assistTarget = null;
                s.routPursuit = false;
                s.assistVia = null;
            }
        }
        List<SoldierEntity> free = (sq.regrouping || sq.moveOrderActive)
                ? new ArrayList<>() : TacticalAI.keepAssists(sq, mine, ctx, pace, ground);
        List<SoldierEntity> formed = new ArrayList<>(mine);
        formed.removeAll(free);

        // Keep the layout sized to the soldiers currently holding ranks. Assistants are
        // temporarily outside the formation; retaining their empty posts made the fallback
        // nearest-slot logic pull other soldiers out of their assigned places and churn the line.
        if (sq.goal == null && sq.travelWidth != 0) {
            setTravelWidth(sq, mine, 0);
            sq.travelWidthCandidate = 0;
            sq.travelWidthCandidateTicks = 0;
        }
        int slotWidth = sq.goal != null && sq.travelWidth > 0 ? sq.travelWidth : sq.width;
        List<Vec3> slots = sq.formation.slots(formed.size(), sq.anchor, sq.yaw, slotWidth);
        if (!hasUniqueSlotAssignments(formed, slots.size())) matchSlots(formed, slots);
        List<SoldierEntity> pool = new ArrayList<>(formed);
        List<SoldierEntity> idle = new ArrayList<>();
        Set<UUID> supportOnly = new HashSet<>();
        boolean allSettled = true;
        int fighting = 0, idling = 0, assisting = 0;
        sq.idleWhy.clear();
        for (int i = 0; i < slots.size(); i++) {
            Vec3 p = groundAt(level, slots.get(i));
            SoldierEntity s = takeForSlot(pool, p, i);
            if (s == null) break;
            pool.remove(s);
            s.slot = p;
            s.slotIndex = i;
            s.slotYaw = sq.yaw;

            // A regrouping formation keeps withdrawing, but men still defend themselves against nearby pursuers.
            // Do not let the whole squad turn around and re-engage at range.
            List<SoldierEntity> immediateThreats = sq.regrouping
                    ? threats.stream().filter(c -> c.distanceToSqr(s) <= (s.unit.reach + 1.5) * (s.unit.reach + 1.5)
                            || TacticalAI.defendingAlly(s, c, ctx)).toList()
                    : sq.moveOrderActive
                        ? threats.stream().filter(c -> c.distanceToSqr(s) <= 64.0).toList()
                        : threats;
            SoldierEntity best = TacticalAI.pickDirect(s, p, immediateThreats, ctx, ratio,
                    sq.regrouping || sq.moveOrderActive);
            // A reserve holding an active line should watch the nearest enemy, not keep
            // staring at the squad's old locked bearing while his neighbours fight.
            if (sq.regrouping) {
                if (s.assistTarget != null) s.slotIndex = -1;
                s.assistTarget = null;
                s.routPursuit = false;
                s.assistVia = null;
            }
            boolean peelForSupport = !sq.regrouping && !sq.moveOrderActive
                    && TacticalAI.shouldPeelForSupport(s, threats, ctx);
            // Do not drop a soldier's current opponent just because a rescue candidate exists.
            // The assist system will replace the target only if it can actually assign the rescue.
            if (!peelForSupport) TacticalAI.retarget(ctx, s, best);
            if (!peelForSupport && best != null) TacticalAI.ensureLane(s, best, ctx);
            else { TacticalAI.releaseLane(ctx, s); s.supportFire = false; }
            if (best == null || peelForSupport) idle.add(s);
            if (peelForSupport) supportOnly.add(s.getUUID());
            s.reposition = sq.moveOrderActive || (sq.goal == null && !sq.engaged && !sq.regrouping);
            if (best == null && !threats.isEmpty() && sq.engaged) s.idleTicks += UPDATE_TICKS; else s.idleTicks = 0;
            if (best != null) fighting++; else idling++;
            if (best == null && !threats.isEmpty() && sq.engaged)
                sq.idleWhy.merge(TacticalAI.idleReason(s, p, threats, ctx, ratio), 1, Integer::sum);

            double dx = p.x - s.getX(), dy = p.y - s.getY(), dz = p.z - s.getZ();
            // A man actively holding off an immediate pursuer should not keep the entire
            // squad in "regrouping" forever just because he has stepped out of his slot.
            // Elevation still counts: a man below or above his assigned ground position is not settled.
            if (dx * dx + dy * dy + dz * dz > 6.25 && !(sq.regrouping && best != null)) allSettled = false;
            drive(s, p);
        }

        if (!sq.regrouping && !sq.moveOrderActive) {
            int pursuing = TacticalAI.startRoutPursuits(sq, idle, supportOnly, routedEnemies, ctx,
                    free.size(), mine.size(), ground);
            TacticalAI.startAssists(sq, idle, supportOnly, threats, ctx, pace, avgStamina,
                    free.size() + pursuing, mine.size(), ratio * ContactLine.assistMultiplier(sq), ground);
        }
        for (SoldierEntity s : mine) if (s.assistTarget != null) { drive(s, s.slot); s.idleTicks = 0; s.reposition = false; assisting++; }
        sq.fightN = fighting; sq.idleN = idling; sq.assistN = assisting;
        sq.settled = allSettled;
        if (sq.moveOrderActive && sq.goal == null && allSettled) sq.moveOrderActive = false;
        if (sq.regrouping && sq.goal == null && allSettled && sq.routingN == 0
                && mine.stream().noneMatch(s -> s.tickCount < s.recoverUntil)) {
            sq.regrouping = false;
            sq.pace = sq.regroupPace;
        }
    }

    /** Far from his place: pathfind there at the squad's pace (close in, SoldierEntity moves him itself). */
    private static void drive(SoldierEntity s, Vec3 p) {
        double dx = p.x - s.getX(), dy = p.y - s.getY(), dz = p.z - s.getZ();
        if (dx * dx + dy * dy + dz * dz <= 6.25) return;
        s.navigateToSlot(p.x, p.y, p.z);
    }

    /** Every soldier holding ranks must own one distinct post in the compressed layout. */
    private static boolean hasUniqueSlotAssignments(List<SoldierEntity> men, int slotCount) {
        if (men.size() != slotCount) return false;
        boolean[] taken = new boolean[slotCount];
        for (SoldierEntity soldier : men) {
            int index = soldier.slotIndex;
            if (index < 0 || index >= slotCount || taken[index]) return false;
            taken[index] = true;
        }
        return true;
    }

    /** Preserve valid posts and match only soldiers whose previous post no longer exists. */
    private static void matchSlots(List<SoldierEntity> men, List<Vec3> slots) {
        if (men.isEmpty() || slots.isEmpty()) return;
        boolean[] slotTaken = new boolean[slots.size()];
        List<SoldierEntity> unassigned = new ArrayList<>();

        for (SoldierEntity soldier : men) {
            int index = soldier.slotIndex;
            if (index >= 0 && index < slots.size() && !slotTaken[index]) {
                slotTaken[index] = true;
            } else {
                soldier.slotIndex = -1;
                unassigned.add(soldier);
            }
        }

        List<Integer> freeSlots = new ArrayList<>();
        for (int i = 0; i < slots.size(); i++) if (!slotTaken[i]) freeSlots.add(i);
        int n = Math.min(unassigned.size(), freeSlots.size());
        if (n == 0) return;

        double[] distances = new double[unassigned.size() * freeSlots.size()];
        Integer[] pairs = new Integer[distances.length];
        for (int i = 0; i < unassigned.size(); i++) {
            for (int j = 0; j < freeSlots.size(); j++) {
                Vec3 p = slots.get(freeSlots.get(j));
                SoldierEntity soldier = unassigned.get(i);
                double dx = p.x - soldier.getX(), dz = p.z - soldier.getZ();
                int pair = i * freeSlots.size() + j;
                distances[pair] = dx * dx + dz * dz;
                pairs[pair] = pair;
            }
        }
        Arrays.sort(pairs, Comparator.comparingDouble(pair -> distances[pair]));
        boolean[] manDone = new boolean[unassigned.size()];
        boolean[] freeDone = new boolean[freeSlots.size()];
        int assigned = 0;
        for (int pair : pairs) {
            int man = pair / freeSlots.size(), slot = pair % freeSlots.size();
            if (manDone[man] || freeDone[slot]) continue;
            unassigned.get(man).slotIndex = freeSlots.get(slot);
            manDone[man] = true;
            freeDone[slot] = true;
            if (++assigned >= n) break;
        }
    }

    /** Keeps a soldier in his assigned slot so proximity changes do not make ranks swap places. */
    private static SoldierEntity takeForSlot(List<SoldierEntity> pool, Vec3 p, int index) {
        SoldierEntity nearest = nearestTo(pool, p);
        if (nearest == null) return null;
        // Keep the same soldier in each slot during both marching and contact. Reassign only when its holder
        // has left the formed pool (assist/rout) or died; proximity-based swaps caused formations to churn and spin.
        for (SoldierEntity s : pool) if (s.slotIndex == index) return s;
        return nearest;
    }

    private static SoldierEntity nearestTo(List<SoldierEntity> list, Vec3 p) {
        SoldierEntity best = null; double bd = Double.MAX_VALUE;
        for (SoldierEntity s : list) {
            double d = s.distanceToSqr(p);
            if (d < bd) { bd = d; best = s; }
        }
        return best;
    }

    /** Reapply the squad's saved equipment when a soldier's chunk loads. */
    @SubscribeEvent
    public static void onSoldierJoin(EntityJoinLevelEvent e) {
        if (!(e.getEntity() instanceof SoldierEntity soldier) || e.getLevel().isClientSide()) return;
        MinecraftServer server = e.getLevel().getServer();
        if (server != null && !soldier.profileApplied) SoldierProfiles.attach(server, soldier);
        Squad squad = squadOf(soldier.getUUID());
        if (squad == null) return;
        float health = soldier.getHealth();
        float stamina = soldier.stamina;
        int morale = soldier.morale;
        soldier.applyUnit(squad.unit, squad.team);
        squad.kit.apply(soldier, squad.unit);
        soldier.setHealth(Math.min(health, soldier.getMaxHealth()));
        soldier.stamina = stamina;
        soldier.morale = morale;
        soldier.squadId = squad.id;
        soldier.hold = squad.hold;
        soldier.pace = squad.pace;
    }

    /** Sends every squad snapshot to every player in the same dimension (fog of war comes later). */
    @SubscribeEvent
    public static void onSyncTick(ServerTickEvent.Post e) {
        MinecraftServer server = e.getServer();
        if (server.getTickCount() % 10 != 5) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            List<SquadInfo> list = new ArrayList<>();
            for (Squad sq : SQUADS.values()) {
                if (sq.dimension != p.level().dimension()) continue;
                Vec3 c = sq.centroid != null ? sq.centroid : sq.anchor;
                list.add(new SquadInfo(sq.id, sq.team, c.x, c.y, c.z, sq.members.size(), sq.formation.ordinal(),
                        sq.effectiveWidth(), sq.healthPct, sq.unit.ordinal(), sq.yaw, canCommand(p, sq), sq.hold,
                        sq.pace.ordinal(), sq.staminaPct, sq.morale, sq.confidentN, sq.worriedN, sq.shakenN, sq.routingN,
                        sq.kit.ordinal(), sq.shieldCount, sq.shoveReady));
            }
            PacketDistributor.sendToPlayer(p, new SquadSyncPayload(list));
        }
    }

    @SubscribeEvent
    public static void onStopping(ServerStoppingEvent e) {
        SQUADS.clear(); SOLDIERS.clear(); SELECTION.clear(); ContactLine.clear(); nextId = 1;
    }
}
