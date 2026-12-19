package com.warbanner.battle;

import com.warbanner.WarBanner;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Shield push: a short shove with the shield. It does no damage. It shoves the foe back, drains his stamina (so under
 * Kingdom Come Combat he cannot swing as freely), slows him briefly and shakes his morale, which opens him up to the
 * men flanking him. Costs the pusher stamina and has a cooldown. Used automatically against shielded or tired foes
 * and when pressed, and on demand with the Shove order for every ready shield-bearer in the squad.
 */
final class ShieldPush {
    static final int COOLDOWN = 160;        // 8 s
    static final int ANIM_TICKS = 8;
    static final double RANGE = 2.7;
    static final double COST = 14.0;        // pusher stamina (0-100 pool)
    static final double FOE_DRAIN = 20.0;
    static final int ORDER_WINDOW = 60;     // ticks a Shove order stays active

    private ShieldPush() {}

    static boolean canShove(SoldierEntity s) {
        return !s.getOffhandItem().isEmpty() && (s.hasShield() || s.unit.shielded);
    }

    static boolean tryPush(SoldierEntity s, SoldierEntity foe) {
        if (s.routing || s.tickCount < s.pushReadyAt || !canShove(s)) return false;
        if (s.phase() == CombatState.STAGGERED || s.staminaFrac < 0.25f) return false;
        if (foe == null || !foe.isAlive() || foe.team == s.team) return false;
        double dx = foe.getX() - s.getX(), dz = foe.getZ() - s.getZ(), d = Math.sqrt(dx * dx + dz * dz);
        if (d > RANGE || d < 1e-3) return false;
        double yr = s.yBodyRot * Mth.DEG_TO_RAD;
        if ((dx * -Math.sin(yr) + dz * Math.cos(yr)) / d < 0.3) return false;      // must be in front of him

        s.pushReadyAt = s.tickCount + COOLDOWN;
        s.startShove(ANIM_TICKS);
        SoldierStamina.drain(s, COST);

        double strength = foe.isBlocking() ? 0.45 : 0.85;                           // a braced shield absorbs some of it
        foe.setDeltaMovement(foe.getDeltaMovement().add(dx / d * strength, 0.12, dz / d * strength));
        foe.hurtMarked = true;
        SoldierStamina.drain(foe, FOE_DRAIN);
        foe.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 25, 1, false, false));
        Morale.shock(foe, 2.0);
        s.playSound(SoundEvents.SHIELD_BLOCK, 0.9f, 0.7f);
        return true;
    }

    /**
     * Runs each squad update. Only men who actually carry a shield ever push, and there is no order for it: a shield-bearer
     * who is in contact decides for himself, more readily when the enemy is attacking him, guarding behind a shield, tired,
     * or when he has just charged into him.
     */
    static void update(Squad sq, List<SoldierEntity> mine, ServerLevel level) {
        int shields = 0, ready = 0;
        for (SoldierEntity s : mine) {
            if (!canShove(s)) continue;
            shields++;
            if (s.tickCount < s.pushReadyAt) continue;
            ready++;
            SoldierEntity foe = pushTarget(s);
            if (foe != null && wants(s, foe) && tryPush(s, foe)) ready--;
        }
        sq.shieldCount = shields;
        sq.shoveReady = Math.max(0, ready);
    }

    /** The man he is fighting if he is within shield range, otherwise the nearest enemy right in front of him. */
    private static SoldierEntity pushTarget(SoldierEntity s) {
        if (s.combatTarget instanceof SoldierEntity f && f.isAlive() && f.team != s.team
                && s.distanceToSqr(f) <= RANGE * RANGE) return f;
        SoldierEntity best = null;
        double bd = RANGE * RANGE;
        for (SoldierEntity e : s.level().getEntitiesOfClass(SoldierEntity.class, s.getBoundingBox().inflate(RANGE),
                e -> e.isAlive() && e.team != s.team && !e.routing)) {
            double d = s.distanceToSqr(e);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    /** Chance per squad update (about four a second) that a ready shield-bearer in contact shoves his man. */
    private static boolean wants(SoldierEntity s, SoldierEntity foe) {
        double chance = 0.06;
        if (foe.combatTarget == s) chance += 0.10;                        // he is the one being attacked
        if (foe.isBlocking() || foe.unit.shielded) chance += 0.08;        // open a guard
        if (foe.staminaFrac < 0.45f) chance += 0.10;                      // press a tired man
        if (s.underAttack) chance += 0.06;
        if (s.pace == Pace.CHARGE) chance += 0.10;                        // shield first on contact
        if (s.staminaFrac < 0.35f) chance *= 0.3;                         // too tired to heave
        return s.getRandom().nextFloat() < Math.min(0.45, chance);
    }
}
