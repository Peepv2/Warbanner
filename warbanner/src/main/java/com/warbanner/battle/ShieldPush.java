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

        double strength = foe.isBlocking() ? 0.35 : 0.7;                           // a braced shield absorbs some of it
        foe.setDeltaMovement(foe.getDeltaMovement().add(dx / d * strength, 0.12, dz / d * strength));
        foe.hurtMarked = true;
        SoldierStamina.drain(foe, FOE_DRAIN);
        foe.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 25, 1, false, false));
        Morale.shock(foe, 2.0);
        s.playSound(SoundEvents.SHIELD_BLOCK, 0.9f, 0.7f);
        return true;
    }

    /** Runs each squad update: counts shield-bearers for the HUD and pushes where it makes sense. */
    static void update(Squad sq, List<SoldierEntity> mine, ServerLevel level) {
        boolean ordered = level.getGameTime() < sq.shoveUntil;
        int shields = 0, ready = 0;
        for (SoldierEntity s : mine) {
            if (!canShove(s)) continue;
            shields++;
            boolean rdy = s.tickCount >= s.pushReadyAt;
            if (rdy) ready++;
            if (!rdy || !(s.combatTarget instanceof SoldierEntity foe)) continue;
            boolean wants = ordered
                    || ((s.underAttack || foe.isBlocking() || foe.staminaFrac < 0.45f) && s.getRandom().nextFloat() < 0.10f);
            if (wants && tryPush(s, foe)) ready--;
        }
        sq.shieldCount = shields;
        sq.shoveReady = Math.max(0, ready);
    }
}
