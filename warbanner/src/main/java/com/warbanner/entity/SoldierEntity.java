package com.warbanner.entity;

import com.warbanner.WarBanner;
import com.warbanner.battle.CombatService;
import com.warbanner.battle.CombatState;
import com.warbanner.battle.Pace;
import com.warbanner.battle.SquadManager;
import com.warbanner.battle.UnitType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;

import java.util.UUID;

/**
 * Lightweight follower. Tactical state lives on the Squad; this class only fights and holds its slot.
 */
public class SoldierEntity extends PathfinderMob {


    /** Synced to clients so the model can animate each attack phase. */
    private static final EntityDataAccessor<Integer> PHASE =
            SynchedEntityData.defineId(SoldierEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> PHASE_LENGTH =
            SynchedEntityData.defineId(SoldierEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> ATTACK_STYLE =
            SynchedEntityData.defineId(SoldierEntity.class, EntityDataSerializers.INT);

    /** Shield push animation (ticks left) and movement mode for the run / charge / rout poses. */
    private static final EntityDataAccessor<Integer> SHOVE =
            SynchedEntityData.defineId(SoldierEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MOVE =
            SynchedEntityData.defineId(SoldierEntity.class, EntityDataSerializers.INT);

    /** KCC's configured attack_distance for soldiers (data/kingdom_come_combat/.../ai/warbanner.json). */
    public static final double KCC_ATTACK_DISTANCE = 2.2;
    /** How far a holding man may step out of his place to strike someone who is attacking him. */
    public static final double HOLD_COUNTER_LEASH = 1.1;
    private static final double POLEARM_LANE_DRIFT_RATIO = 0.65;
    public static final int OVERHEAD = 0, SLASH_RIGHT = 1, SLASH_LEFT = 2, THRUST = 3;

    public UnitType unit = UnitType.SWORDSMAN;
    public int team;
    public int squadId = -1;
    /** Formation slot assigned by the SquadManager (null while fighting). */
    public Vec3 slot;
    public float slotYaw;
    /** Nearest foe this man can reach from his place in the ranks. */
    public LivingEntity combatTarget;
    public SoldierEntity guardingAgainst;  // whose blow this man is ready to parry
    public int morale = 50;                // 0-100
    public boolean hold = false;

    // ---- tactical state, written by SquadManager / TacticalAI (server only)
    public Pace pace = Pace.WALK;          // movement order currently applied to this man
    public float staminaFrac = 1f;         // 0..1, refreshed each squad update
    public boolean tired;                  // too winded to leave the ranks
    // ---- individual morale / routing (see Morale, Rout)
    public int pushReadyAt;                // tickCount when the shield push is ready again
    public boolean limitOn;                // contact-line movement boundary
    public double limDirX, limDirZ, limDist;
    public boolean routing;                // broken: running away, takes no orders and does not fight
    public boolean deserting;              // a router who will leave the army instead of rallying
    public int routStart;                  // tickCount when he broke
    public int rallyLockUntil;             // cannot be routed again before this tickCount (unless morale collapses)
    public int recoverUntil;               // after rallying he only fights what is on him until this tickCount
    public Vec3 fleeGoal;                  // where he is running to
    public int fleeRepath;                 // tickCount at which he may pick a new flight goal
    public Vec3 lastFleePos;               // for stuck detection
    public int lastFleeCheck;
    public int lastFlankShock;             // tickCount of the last morale hit for being hit from behind / the side
    /** 0..1 experience hook: veterans resist panic and are better leaders. Nothing awards it yet (future stage). */
    public float veterancy = 0f;
    public boolean profileApplied;         // runtime only: profile name/veterancy already attached since this entity loaded
    public boolean underAttack;            // an enemy is engaging this man (refreshed each squad update)
    public SoldierEntity recentAttacker;    // last enemy soldier to land a hit; tactical AI uses this to react
    public int lastAttackedTick = -1000;
    public Vec3 fleeProgressPos;           // where a router was one squad update ago (stuck check)
    public int fleeStill;
    public int moveDelay;                  // reaction time after a new order, in ticks (set by OrderHandler)
    private final float gait = 0.94f + (getUUID().hashCode() & 0xFF) / 255.0f * 0.12f;   // each man walks a touch differently
    private final float formationTurnRate = 3.4f + ((getUUID().hashCode() >>> 8) & 0xFF) / 255.0f * 2.6f; // varied turn pace
    private final float formationTurnAcceleration = 0.22f + ((getUUID().hashCode() >>> 16) & 0xFF) / 255.0f * 0.42f;
    private final float combatTurnRate = 8.0f + ((getUUID().hashCode() >>> 24) & 0xFF) / 255.0f * 5.0f;
    private final float headTurnRate = 18.0f + ((getUUID().hashCode() >>> 4) & 0xFF) / 255.0f * 8.0f;
    private float formationTurnVelocity;
    private final int lookPhase = getUUID().hashCode() & 0x3FF;                  // offset for idle head glances
    public boolean reposition;             // out of a fight: walk straight to the slot without turning to face the way he walks
    public int idleTicks;                  // ticks spent in an engaged squad with nothing to hit
    public int slotIndex = -1;             // which formation slot he held last update (keeps ranks stable)
    public LivingEntity assistTarget;      // foe he left the line to help against, null = holding his slot
    public boolean routPursuit;             // a limited reserve assignment that follows a fleeing enemy
    public double assistBearing;           // world-space direction from the foe to his spot (fixed, so he does not orbit a turning foe)
    public double assistAngle;             // where around that foe he stands (0 = in front of the foe, PI = behind)
    public int stareTicks;                 // ticks spent at his post but short of his foe
    public UUID avoidTarget;               // a foe he could not get at; pick someone else for a while
    public int avoidUntil;
    public Vec3 assistVia;                 // waypoint beside the enemy line he is circling round to reach a flank/rear spot
    public int assistViaUntil;             // tickCount after which he gives up on the waypoint
    public UUID laneFoe;                   // enemy whose direct attack ring this soldier has reserved
    public double laneAngle = Double.NaN;  // fixed world-space bearing around that enemy
    public boolean laneWaiting;            // no unoccupied attack lane is currently available
    public boolean supportFire;            // rear-rank polearm target is inside KCC's attack-start window

    // ---- combat, driven by CombatService
    public float stamina = CombatService.MAX_STAMINA;
    public int phaseTimer;
    public int attackCooldown;
    public boolean heavyAttack;
    public LivingEntity swingTarget;       // locked in when the windup starts
    private boolean enemyNear;

    private BlockPos trackedNavTarget;
    private Vec3 trackedNavExactTarget;
    private int trackedNavSlotIndex = -1;
    private Vec3 navProgressPosition;
    private int navProgressTick;
    private int navProgressNode = -1;
    private int navRepathAt;
    private boolean navWasInProgress;

    public void navigateToSlot(double x, double y, double z) {
        BlockPos target = BlockPos.containing(x, y, z);
        var nav = getNavigation();
        Vec3 exactTarget = new Vec3(x, y, z);
        // A new slot can share the old BlockPos. Notice ownership changes and meaningful offsets, but tolerate
        // small anchor drift while marching so a moving formation does not force a fresh path every update.
        if (trackedNavTarget == null || !trackedNavTarget.equals(target) || trackedNavSlotIndex != slotIndex
                || trackedNavExactTarget == null || trackedNavExactTarget.distanceToSqr(exactTarget) > 0.36) {
            trackedNavTarget = target;
            trackedNavExactTarget = exactTarget;
            trackedNavSlotIndex = slotIndex;
            navProgressPosition = position();
            navProgressTick = tickCount;
            navProgressNode = -1;
            navRepathAt = tickCount;
            navWasInProgress = false;
            nav.stop();
        } else if (tickCount - navProgressTick >= 30) {
            var path = nav.getPath();
            int nodeIndex = path == null ? -1 : path.getNextNodeIndex();
            boolean advanced = nodeIndex > navProgressNode;
            // Position alone is not enough in a crowded formation: a soldier can move slowly
            // while still advancing through path nodes. Only treat it as blocked when neither
            // physical movement nor navigation progress has happened.
            boolean noProgress = navProgressPosition != null
                    && position().distanceToSqr(navProgressPosition) < 0.16 && !advanced;
            if (!nav.isDone() && (nav.isStuck() || noProgress)) {
                nav.stop();
                navRepathAt = tickCount;
                navWasInProgress = false;
                navProgressNode = -1;
            } else {
                navProgressNode = nodeIndex;
            }
            navProgressPosition = position();
            navProgressTick = tickCount;
        }

        boolean wrongTarget = nav.getTargetPos() != null && !nav.getTargetPos().equals(target);
        if (!nav.isDone()) {
            navWasInProgress = true;
        } else if (navWasInProgress) {
            // A path can finish short of its destination. Retry after a brief pause rather
            // than recalculating every tick or waiting for the full periodic refresh.
            navWasInProgress = false;
            navRepathAt = Math.min(navRepathAt, tickCount + 10);
        }

        if (wrongTarget || tickCount >= navRepathAt) {
            if (nav.moveTo(x, y, z, pace.speedMod * gait) && !nav.isDone()) {
                navWasInProgress = true;
                navProgressNode = -1;
                navProgressPosition = position();
                navProgressTick = tickCount;
                navRepathAt = tickCount + 100; // periodically refresh long paths as the battlefield changes
            } else {
                nav.stop();
                navWasInProgress = false;
                navRepathAt = tickCount + 10;  // retry failed/empty paths without hammering pathfinding
            }
        }
    }

    private int clientPhaseStart;          // client only: tickCount when the current phase began

    public SoldierEntity(EntityType<? extends SoldierEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        this.xpReward = 0;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.STEP_HEIGHT, 1.0)
                .add(Attributes.FOLLOW_RANGE, 32.0)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.ATTACK_SPEED, 4.0);   // weapons (modded too) lower this, which lengthens the windup
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, CombatState.IDLE.ordinal());
        builder.define(PHASE_LENGTH, 1);
        builder.define(ATTACK_STYLE, OVERHEAD);
        builder.define(SHOVE, 0);
        builder.define(MOVE, 0);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (PHASE.equals(key)) clientPhaseStart = tickCount;
    }

    public CombatState phase() { return CombatState.values()[entityData.get(PHASE)]; }
    public int attackStyle() { return entityData.get(ATTACK_STYLE); }
    public void setAttackStyle(int style) { entityData.set(ATTACK_STYLE, style); }

    public void setPhase(CombatState state, int ticks) {
        phaseTimer = ticks;
        entityData.set(PHASE_LENGTH, Math.max(1, ticks));
        entityData.set(PHASE, state.ordinal());
    }

    /** 0..1 progress through the current phase, for animation. */
    public float phaseProgress(float ageInTicks) {
        return Mth.clamp((ageInTicks - clientPhaseStart) / entityData.get(PHASE_LENGTH), 0f, 1f);
    }

    /** Changes equipment only when the desired stack differs, avoiding needless equip sounds and sync packets. */
    private void setEquipmentIfChanged(EquipmentSlot slot, ItemStack desired) {
        ItemStack current = getItemBySlot(slot);
        if (current.getCount() != desired.getCount()
                || !ItemStack.isSameItemSameComponents(current, desired)) {
            setItemSlot(slot, desired);
        }
    }

    /** Sets stats and equipment. Armor/weapon attributes then come from the items themselves. */
    public void applyUnit(UnitType u, int team) {
        this.unit = u; this.team = team;
        this.stamina = CombatService.MAX_STAMINA;
        this.morale = 50;
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(u.health);
        getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(u.speed);
        setHealth(u.health);
        // Rank/unit equipment is not used to communicate faction identity.
        setEquipmentIfChanged(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
        setEquipmentIfChanged(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
        setEquipmentIfChanged(EquipmentSlot.MAINHAND, new ItemStack(u.mainHand));
        setEquipmentIfChanged(EquipmentSlot.OFFHAND,
                u.offHand != null ? new ItemStack(u.offHand) : ItemStack.EMPTY);
        setEquipmentIfChanged(EquipmentSlot.CHEST,
                u.chest != null ? new ItemStack(u.chest) : ItemStack.EMPTY);
        setEquipmentIfChanged(EquipmentSlot.LEGS,
                u.legs != null ? new ItemStack(u.legs) : ItemStack.EMPTY);
        for (EquipmentSlot s : EquipmentSlot.values()) setDropChance(s, 0f);
    }

    public int shoveTicks() { return entityData.get(SHOVE); }
    public void startShove(int ticks) { entityData.set(SHOVE, ticks); }
    /** 0 walk, 1 run, 2 charge, 3 routing (client animation only). */
    public int moveMode() { return entityData.get(MOVE); }

    /** Finds the nearest supported, collision-free spot when terrain or knockback leaves a man inside blocks. */
    private void unstick() {
        double bestScore = Double.MAX_VALUE;
        Vec3 best = null;
        // Only make a small correction for a genuine block intersection. Use sub-block offsets
        // so recovery cannot visibly snap a soldier a full block sideways or vertically.
        double[] offsets = {0.0, 0.25, -0.25, 0.5, -0.5, 0.75, -0.75};
        double[] vertical = {0.0, 0.25, -0.25, 0.5, -0.5};
        for (double dx : offsets) {
            for (double dz : offsets) {
                for (double dy : vertical) {
                    if (dx * dx + dy * dy + dz * dz > 0.5625) continue;
                    double x = getX() + dx;
                    double y = getY() + dy;
                    double z = getZ() + dz;
                    BlockPos feet = BlockPos.containing(x, y, z);
                    BlockPos below = feet.below();
                    if (!level().getFluidState(feet).isEmpty()
                            || !level().getBlockState(below).isFaceSturdy(level(), below, net.minecraft.core.Direction.UP))
                        continue;
                    if (!level().noCollision(this, getBoundingBox().move(dx, dy, dz))) continue;
                    double score = dx * dx + dz * dz + Math.abs(dy) * 1.5;
                    if (score < bestScore) {
                        bestScore = score;
                        best = new Vec3(x, y, z);
                    }
                }
            }
        }
        if (best != null) setPos(best.x, best.y, best.z);
    }

    /**
     * Reforming outside a fight: a man walks straight to his place at a walking pace, turning first if the destination
     * is substantially behind him. Small corrections preserve his heading so whole formations do not spin. Falls back
     * to pathfinding when the straight line is blocked.
     */
    private boolean tryWalkIn(double dx, double dy, double dz, double horizontal, LivingEntity t) {
        if (!reposition || assistVia != null || assistTarget != null || routing) return false;
        if (horizontal <= 0.05 || horizontal > 16.0 || Math.abs(dy) > 1.2) return false;
        float travelYaw = (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG);
        float facingDelta = Math.abs(Mth.wrapDegrees(travelYaw - getYRot()));
        if (facingDelta > 75.0f) {
            getNavigation().stop();
            getMoveControl().setWantedPosition(getX(), getY(), getZ(), 0.0);
            setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
            return true; // turn toward the destination before walking instead of backing into it
        }
        double v = Math.min(0.2 * pace.speedMod * gait, horizontal * 0.35 + 0.03);
        double mx = dx / horizontal * v, mz = dz / horizontal * v;
        AABB swept = getBoundingBox().expandTowards(mx * 3.0, 0.0, mz * 3.0);
        boolean soldierInLane = !level().getEntitiesOfClass(SoldierEntity.class, swept,
                e -> e != this && e.isAlive()).isEmpty();
        if (!level().noBlockCollision(this, swept) || soldierInLane) return false;
        getNavigation().stop();
        getMoveControl().setWantedPosition(getX(), getY(), getZ(), 0.0);    // cancel any pending turn-to-walk
        setDeltaMovement(mx, getDeltaMovement().y, mz);
        return true;
    }

    public boolean hasShield() {
        return getOffhandItem().canPerformAction(ItemAbilities.SHIELD_BLOCK);
    }

    /** Vanilla shields negate 100% of frontal damage. CombatEvents handles blocking instead. */
    @Override
    public boolean isDamageSourceBlocked(DamageSource source) {
        return WarBanner.kingdomCombat() && super.isDamageSourceBlocked(source);
    }

    /** Heavy infantry barely move when struck; a staggered man gives a little ground. */
    @Override
    public void knockback(double strength, double x, double z) {
        double scale = phase() == CombatState.STAGGERED ? 0.3 : (hold || isBlocking()) ? 0.0 : 0.1;
        super.knockback(strength * scale, x, z);
    }

    /** Gentle ally-only separation for soldiers that have already drifted into one another. */
    private void separateFromAllies() {
        double pushX = 0.0, pushZ = 0.0;
        AABB nearby = getBoundingBox().inflate(0.8, 0.15, 0.8);
        for (SoldierEntity ally : level().getEntitiesOfClass(SoldierEntity.class, nearby,
                other -> other != this && other.isAlive() && other.team == team && !other.routing)) {
            if (Math.abs(ally.getY() - getY()) > 1.0) continue;
            double dx = getX() - ally.getX(), dz = getZ() - ally.getZ();
            double distance = Math.sqrt(dx * dx + dz * dz);
            if (distance >= 0.8) continue;
            if (distance < 0.01) {
                double angle = ((getUUID().hashCode() ^ ally.getUUID().hashCode()) & 0xFFFF)
                        * (Math.PI * 2.0 / 65536.0);
                dx = Math.cos(angle); dz = Math.sin(angle); distance = 1.0;
            }
            double force = (0.8 - distance) * 0.10;
            pushX += dx / distance * force;
            pushZ += dz / distance * force;
        }
        double length = Math.sqrt(pushX * pushX + pushZ * pushZ);
        if (length < 1.0e-4) return;
        double cap = 0.045;
        if (length > cap) { pushX *= cap / length; pushZ *= cap / length; }
        if (!level().noCollision(this, getBoundingBox().move(pushX, 0.0, pushZ))) return;
        setDeltaMovement(getDeltaMovement().add(pushX, 0.0, pushZ));
    }

    /** Soldiers never shove each other or the player; formation slots stay exact. */
    @Override
    public boolean isPushable() { return false; }

    @Override
    public boolean removeWhenFarAway(double distance) { return false; }

    /** Preferred distance from a foe. KCC uses weapon hitboxes, so each role holds its own range instead of sharing one cap. */
    public static double standOff(UnitType u) {
        return WarBanner.kingdomCombat() ? Math.max(u.combatSpacing, u.reach * 0.82) : Math.max(1.3, u.reach * 0.85);
    }

    /** Centre-to-centre distance at which KCC may start a swing. Polearms use their full reach; everyone else never
     * gets a gate shorter than his own stand-off (plus a small margin) so he can always swing from where he stands.
     */
    public static double attackGate(UnitType u, double kccBase) {
        if (u == UnitType.SPEARMAN || u == UnitType.PIKEMAN) return u.reach;
        return Math.max(kccBase, standOff(u) + 0.4);
    }

    /** Polearm users protect their weapon distance with a controlled backstep instead of following foes into melee. */
    private Vec3 polearmRetreatGoal(LivingEntity target) {
        if ((unit != UnitType.SPEARMAN && unit != UnitType.PIKEMAN) || routing || reposition) return null;
        double dx = target.getX() - getX(), dz = target.getZ() - getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        // Hold just inside the preferred attack ring: pikes stay farther out than spears.
        // The old 2.4/1.9 thresholds let both roles get dragged well inside their useful reach.
        double minReach = standOff(unit);
        if (distance < 0.1 || distance >= minReach - 0.15) return null;
        if (WarBanner.kingdomCombat() && com.warbanner.battle.KccAttackDebug.isAttacking(this)) return null;
        double ux = dx / distance, uz = dz / distance;
        double yaw = yBodyRot * Mth.DEG_TO_RAD;
        double front = ux * -Math.sin(yaw) + uz * Math.cos(yaw);
        if (front < -0.15) return null; // if the enemy has passed the point, turn and fight rather than backing away
        double retreat = Mth.clamp(minReach - distance + 0.35, 0.2, 1.1);
        Vec3 candidate = position().add(-ux * retreat, 0.0, -uz * retreat);
        double sx = candidate.x - slot.x, sz = candidate.z - slot.z;
        double slotDrift = Math.sqrt(sx * sx + sz * sz);
        double maxSlotDrift = polearmSlotDriftLimit();
        if (slotDrift > maxSlotDrift) {
            double scale = maxSlotDrift / slotDrift;
            candidate = new Vec3(slot.x + sx * scale, candidate.y, slot.z + sz * scale);
        }
        Vec3 delta = candidate.subtract(position());
        if (delta.horizontalDistanceSqr() < 0.0025) return null;
        AABB swept = getBoundingBox().expandTowards(delta.x, 0.0, delta.z);
        if (!level().noBlockCollision(this, swept)) return null;
        boolean allyBlocks = !level().getEntitiesOfClass(SoldierEntity.class, swept,
                e -> e != this && e.isAlive() && e.team == team).isEmpty();
        return allyBlocks ? null : candidate;
    }

    /** Maximum step-out from a formation slot. Polearms keep their distance; shieldmen stay close and anchor the line. */
    public double leash() {
        double roleLeash = WarBanner.kingdomCombat() ? unit.combatLeash : Double.MAX_VALUE;
        if (hold) return underAttack && !tired
                ? Math.min(HOLD_COUNTER_LEASH, roleLeash) : Math.min(0.2, roleLeash);
        double paceLeash = tired ? Math.min(pace.leash, 0.9) : pace.leash;
        return Math.min(paceLeash, roleLeash);
    }

    /**
     * Polearm attack lanes need enough room to recover their weapon distance after KCC's attack lunge.
     * Keep the adjustment relative to the assigned slot so soldiers do not drift indefinitely.
     */
    private double polearmSlotDriftLimit() {
        return Math.max(leash(), unit.reach * POLEARM_LANE_DRIFT_RATIO);
    }

    private void updateShield() {
        if (!hasShield()) return;
        if (tickCount % 10 == 0) {
            enemyNear = !level().getEntitiesOfClass(SoldierEntity.class, getBoundingBox().inflate(7.0D),
                    e -> e.isAlive() && e.team != team).isEmpty();
        }
        boolean targetNear = combatTarget != null && combatTarget.isAlive()
                && distanceToSqr(combatTarget) <= (unit.reach + 4.0) * (unit.reach + 4.0);
        CombatState p = phase();
        boolean want = (enemyNear || targetNear) && (p == CombatState.IDLE || p == CombatState.GUARD)
                && stamina > CombatService.STAMINA_EXHAUSTED_THRESHOLD;
        if (want && !isUsingItem()) startUsingItem(InteractionHand.OFF_HAND);
        else if (!want && isUsingItem()) stopUsingItem();
    }

    /**
     * The enemy who landed a hit on this man in the last 1.5 s, if he is close and outside the man's front arc. Facing
     * him is purely local: the soldier's slot, his target choice and the squad's facing are all left alone, so one man
     * being stabbed in the back does not turn the formation or pull him out of the line.
     */
    private SoldierEntity rearThreat() {
        SoldierEntity a = recentAttacker;
        if (a == null || !a.isAlive() || a.level() != level() || a.team == team) return null;
        int elapsed = tickCount - lastAttackedTick;
        if (elapsed < 0 || elapsed > 30 || distanceToSqr(a) > (unit.reach + 3.0) * (unit.reach + 3.0)) return null;
        double dx = a.getX() - getX(), dz = a.getZ() - getZ(), len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-3) return null;
        double yr = yBodyRot * Mth.DEG_TO_RAD;
        double front = (dx * -Math.sin(yr) + dz * Math.cos(yr)) / len;      // 1 = straight ahead
        return front < 0.3 ? a : null;
    }

    private float formationTurnStep(float targetYaw) {
        float delta = Mth.wrapDegrees(targetYaw - getYRot());
        float desired = Mth.clamp(delta * 0.20f, -formationTurnRate, formationTurnRate);
        formationTurnVelocity += Mth.clamp(desired - formationTurnVelocity,
                -formationTurnAcceleration, formationTurnAcceleration);
        if (Math.abs(delta) <= Math.abs(formationTurnVelocity)) {
            formationTurnVelocity = 0.0f;
            return delta;
        }
        return formationTurnVelocity;
    }

    private void face(LivingEntity t) {
        formationTurnVelocity = 0.0f;
        float yaw = (float) (Mth.atan2(t.getZ() - getZ(), t.getX() - getX()) * Mth.RAD_TO_DEG) - 90f;
        float delta = Math.abs(Mth.wrapDegrees(yaw - getYRot()));
        float bodyRate = combatTurnRate * (delta > 120.0f ? 0.9f : 1.0f);
        float bodyYaw = Mth.approachDegrees(getYRot(), yaw, bodyRate);
        setYRot(bodyYaw);
        setYBodyRot(bodyYaw);
        // Let the head pick up the threat before the shoulders finish turning.
        setYHeadRot(Mth.approachDegrees(getYHeadRot(), yaw, headTurnRate));
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        int sv = entityData.get(SHOVE);
        if (sv > 0) entityData.set(SHOVE, sv - 1);
        int mode = routing ? 3 : Math.min(2, pace.ordinal());
        if (entityData.get(MOVE) != mode) entityData.set(MOVE, mode);
        if (tickCount % 10 == 0 && !level().noCollision(this)) unstick();
        if (tickCount % 40 == 0 && !SquadManager.isSoldier(getUUID())) { discard(); return; }

        if (WarBanner.kingdomCombat()) {
            LivingEntity assigned = combatTarget;
            if (reposition && assigned != null && distanceToSqr(assigned) > (unit.reach + 1.0) * (unit.reach + 1.0)) assigned = null;
            if (getTarget() != assigned) setTarget(assigned);   // do not let a distant defender cancel an explicit move
        } else {
            CombatService.tick(this);
            updateShield();
        }

        if (phase() == CombatState.STAGGERED && !routing) { // a broken man must still be able to flee while staggered
            getNavigation().stop();
            return;
        }

        LivingEntity t = combatTarget;
        if (t != null && (!t.isAlive() || t.level() != level())) { combatTarget = null; t = null; }
        if (assistTarget != null && (!assistTarget.isAlive() || assistTarget.level() != level())) {
            assistTarget = null;
            routPursuit = false;
        }
        if (slot == null) return;                      // routing: the squad manager drives us
        if (moveDelay > 0 && combatTarget == null) { moveDelay--; getNavigation().stop(); return; }   // men do not all react in the same tick

        // Only abandon a target when it is genuinely outside this soldier's engagement leash.
        // Being a little short of weapon reach is normal in a crowded frontage; clearing that target
        // every two seconds made men repeatedly stop, reacquire the same enemy, and start again.
        double staleTargetRange = unit.reach + leash() + 2.0;
        if (t != null && assistVia == null && distanceToSqr(slot) < 4.0
                && distanceToSqr(t) > staleTargetRange * staleTargetRange
                && getNavigation().isDone()) stareTicks++;
        else stareTicks = 0;

        double goalX = slot.x, goalZ = slot.z;
        if (t != null && !reposition) {
            getLookControl().setLookAt(t, 30f, 30f);
            // Polearms react to a closing enemy instead of blindly accepting a point-blank engagement.
            Vec3 retreatGoal = assistVia != null ? null : polearmRetreatGoal(t);
            if (retreatGoal != null) {
                goalX = retreatGoal.x;
                goalZ = retreatGoal.z;
            } else if (supportFire || laneWaiting) {
                // Hold the assigned post until a legal attack lane opens.
            } else if (laneFoe != null && laneFoe.equals(t.getUUID()) && !Double.isNaN(laneAngle)) {
                double desired = standOff(unit);
                double laneX = t.getX() + Math.cos(laneAngle) * desired;
                double laneZ = t.getZ() + Math.sin(laneAngle) * desired;
                double offsetX = laneX - slot.x, offsetZ = laneZ - slot.z;
                double offset = Math.sqrt(offsetX * offsetX + offsetZ * offsetZ);
                double maxOffset = unit == UnitType.SPEARMAN || unit == UnitType.PIKEMAN
                        ? polearmSlotDriftLimit() : leash();
                if (offset > maxOffset && offset > 1.0e-4) {
                    laneX = slot.x + offsetX / offset * maxOffset;
                    laneZ = slot.z + offsetZ / offset * maxOffset;
                }
                goalX = laneX;
                goalZ = laneZ;
            } else if (phase() != CombatState.RECOVERY && assistVia == null) {
                // Non-polearms close to their preferred distance; polearms use the same attack window but can step out above.
                double vx = slot.x - t.getX(), vz = slot.z - t.getZ(), len = Math.sqrt(vx * vx + vz * vz);
                if (len > 1e-4) {
                    double want = standOff(unit);
                    double step = Mth.clamp(len - want, 0.0, leash());
                    goalX -= vx / len * step;
                    goalZ -= vz / len * step;
                }
            }
        }

        if (limitOn) {
            double projection = goalX * limDirX + goalZ * limDirZ;
            if (projection > limDist) {
                goalX -= (projection - limDist) * limDirX;
                goalZ -= (projection - limDist) * limDirZ;
            }
        }
        double dx = goalX - getX(), dy = slot.y - getY(), dz = goalZ - getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        double d2 = dx * dx + dy * dy + dz * dz;
        boolean walkedIn = tryWalkIn(dx, dy, dz, horizontal, t);
        if (walkedIn) {
            // moved: formation walk-in
        } else if (d2 <= 6.25 && Math.abs(dy) <= 0.75) {
            if (horizontal <= 0.05) {
                getNavigation().stop();
                setDeltaMovement(0.0, getDeltaMovement().y, 0.0);
            } else {
                // Use a slow final shuffle only when the complete movement sweep is collision-free.
                // If a wall, fence, or ledge blocks it, hand the approach back to pathfinding.
                double v = Math.min(pace.closeSpeed * gait, horizontal * 0.35);
                double mx = dx / horizontal * v, mz = dz / horizontal * v;
                AABB swept = getBoundingBox().expandTowards(mx, 0.0, mz);
                boolean soldierInLane = !level().getEntitiesOfClass(SoldierEntity.class, swept,
                        e -> e != this && e.isAlive()).isEmpty();
                if (level().noBlockCollision(this, swept) && !soldierInLane) {
                    getNavigation().stop();
                    setDeltaMovement(mx, getDeltaMovement().y, mz);
                } else {
                    navigateToSlot(goalX, slot.y, goalZ);
                }
            }
        } else if (d2 <= 36.0) {
            // Restore the older, responsive close-range steering. Navigation remains the fallback
            // when a wall, fence, or terrain edge blocks the soldier's short approach.
            double distance = Math.sqrt(d2);
            double step = Math.min(0.35, distance * 0.25);
            double mx = distance > 0.05 ? dx / distance * step : 0.0;
            double mz = distance > 0.05 ? dz / distance * step : 0.0;
            AABB swept = getBoundingBox().expandTowards(mx * 2.0, 0.0, mz * 2.0);
            boolean soldierInLane = !level().getEntitiesOfClass(SoldierEntity.class, swept,
                    e -> e != this && e.isAlive()).isEmpty();
            if (level().noBlockCollision(this, swept) && !soldierInLane) {
                getNavigation().stop();
                getMoveControl().setWantedPosition(goalX, slot.y, goalZ, pace.speedMod * gait);
            } else {
                navigateToSlot(goalX, slot.y, goalZ);
            }
        } else {
            navigateToSlot(goalX, slot.y, goalZ);
        }
        SoldierEntity rear = rearThreat();
        if (rear != null) face(rear);                   // someone behind / beside him just hit him: turn to him, keep his place
        else if (t != null && (!reposition || distanceToSqr(t) <= (unit.reach + 1.0) * (unit.reach + 1.0))) face(t);
        else {                                          // turn to the formation's facing smoothly, never snap
            boolean keepHeadingWhileWalking = walkedIn && horizontal > 1.5 && !reposition;
            if (keepHeadingWhileWalking) formationTurnVelocity = 0.0f;
            float targetYaw = reposition && horizontal > 0.4
                    ? (float) (Mth.atan2(-dx, dz) * Mth.RAD_TO_DEG)
                    : keepHeadingWhileWalking ? getYRot() : slotYaw;
            float y = getYRot() + formationTurnStep(targetYaw);
            setYRot(y);
            setYBodyRot(y);
            setYHeadRot(Mth.approachDegrees(getYHeadRot(), targetYaw, formationTurnRate * 1.65f));
        }

        if (t == null && rear == null && horizontal < 0.4 && !routing) {   // standing at ease: now and then glance about
            double wave = Math.sin((tickCount + lookPhase) * 0.045) * Math.max(0.0, Math.sin((tickCount + lookPhase) * 0.011));
            setYHeadRot(getYRot() + (float) (wave * 32.0));
        }

        if (!routing && tickCount % 2 == 0) separateFromAllies();

        if (limitOn) {
            double over = getX() * limDirX + getZ() * limDirZ - limDist;
            if (over > 0.05) {
                double back = Math.min(0.25, over * 0.6);
                setDeltaMovement(getDeltaMovement().add(-limDirX * back, 0.0, -limDirZ * back));
            }
        }

        if (t != null) {
            double reach = unit.reach + 0.5;
            if (!WarBanner.kingdomCombat() && distanceToSqr(t) <= reach * reach) CombatService.tryAttack(this, t);
        }
    }
}
