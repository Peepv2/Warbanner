package com.warbanner.battle;

import com.warbanner.entity.SoldierEntity;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * Timed melee: WINDUP (readable, can be interrupted) -> ACTIVE (the blow lands) -> RECOVERY (open) -> IDLE.
 * Damage goes through vanilla doHurtTarget, so weapon, armor and enchantment values from mods still apply.
 */
public class CombatService {

    // ---- tuning (20 ticks = 1 second) ----
    public static final int ACTIVE_TICKS = 3, RECOVERY_TICKS = 8, STAGGER_TICKS = 14, HEAVY_EXTRA_WINDUP = 5;
    public static final float MAX_STAMINA = 100.0f;
    public static final float STAMINA_REGEN_PER_TICK = 0.5f;    // not swinging
    public static final float STAMINA_REGEN_SWINGING = 0.1f;
    public static final float STAMINA_ATTACK_COST = 12.0f;
    public static final float STAMINA_HEAVY_COST = 25.0f;
    public static final float STAMINA_EXHAUSTED_THRESHOLD = 10.0f;

    public static void tryAttack(SoldierEntity s, LivingEntity target) {
        if (s.phase() != CombatState.IDLE || s.attackCooldown > 0) return;
        boolean heavy = s.stamina > 60 && s.getRandom().nextFloat() < 0.25f;
        float cost = heavy ? STAMINA_HEAVY_COST : STAMINA_ATTACK_COST;
        if (s.stamina < cost) return;                            // too tired: guard and catch breath

        s.stamina -= cost;
        s.heavyAttack = heavy;
        s.swingTarget = target;
        boolean polearm = s.unit == UnitType.SPEARMAN || s.unit == UnitType.PIKEMAN;
        s.setAttackStyle(polearm ? SoldierEntity.THRUST
                : heavy ? SoldierEntity.OVERHEAD : s.getRandom().nextInt(3));

        double weaponSpeed = Math.max(0.25, s.getAttributeValue(Attributes.ATTACK_SPEED));
        int windup = Mth.clamp((int) Math.round(11.0 / Math.sqrt(weaponSpeed)), 7, 16);
        if (heavy) windup += HEAVY_EXTRA_WINDUP;
        s.setPhase(CombatState.WINDUP, windup);
        // random spacing so a line doesn't swing in unison
        s.attackCooldown = windup + ACTIVE_TICKS + RECOVERY_TICKS + s.unit.attackInterval / 2 + s.getRandom().nextInt(24);
        if (target instanceof SoldierEntity d) tryGuard(s, d, windup);
    }

    /** A man without a raised shield may read the windup and get his weapon in the way. */
    private static void tryGuard(SoldierEntity attacker, SoldierEntity d, int windup) {
        if (d.phase() != CombatState.IDLE || d.isBlocking() || d.stamina < 15 || !facing(d, attacker)) return;
        float chance = attacker.heavyAttack || attacker.attackStyle() == SoldierEntity.THRUST ? 0.25f : 0.5f;
        if (d.getRandom().nextFloat() >= chance * (0.5f + 0.5f * d.stamina / MAX_STAMINA)) return;
        d.guardingAgainst = attacker;
        d.setAttackStyle(attacker.attackStyle());
        d.setPhase(CombatState.GUARD, windup + 2);
    }

    private static boolean facing(SoldierEntity s, LivingEntity t) {
        double dx = t.getX() - s.getX(), dz = t.getZ() - s.getZ(), len = Math.sqrt(dx * dx + dz * dz);
        double yr = s.getYRot() * Mth.DEG_TO_RAD;
        return len < 1e-4 || (dx * -Math.sin(yr) + dz * Math.cos(yr)) / len > 0.4;
    }

    private static void parry(SoldierEntity attacker, SoldierEntity d) {
        d.playSound(SoundEvents.SHIELD_BLOCK, 0.7f, 1.6f + d.getRandom().nextFloat() * 0.2f);
        d.stamina = Math.max(0, d.stamina - (attacker.heavyAttack ? 22f : 8f));
        attacker.setPhase(CombatState.RECOVERY, RECOVERY_TICKS * 2);   // bounced off: left open
        d.setPhase(CombatState.IDLE, 0);
        d.attackCooldown = Math.min(d.attackCooldown, 3);              // riposte
    }

    public static void stagger(SoldierEntity s) {
        if (s.isUsingItem()) s.stopUsingItem();
        s.swingTarget = null;                                    // interrupts a windup
        s.setPhase(CombatState.STAGGERED, STAGGER_TICKS);
    }

    public static void tick(SoldierEntity s) {
        if (s.attackCooldown > 0) s.attackCooldown--;

        CombatState state = s.phase();
        boolean swinging = state == CombatState.WINDUP || state == CombatState.ACTIVE;
        s.stamina = Math.min(MAX_STAMINA, s.stamina + (swinging ? STAMINA_REGEN_SWINGING : STAMINA_REGEN_PER_TICK));

        if (state == CombatState.IDLE || --s.phaseTimer > 0) return;
        switch (state) {
            case WINDUP -> {
                s.setPhase(CombatState.ACTIVE, ACTIVE_TICKS);
                strike(s);
            }
            case ACTIVE -> s.setPhase(CombatState.RECOVERY, RECOVERY_TICKS);
            default -> s.setPhase(CombatState.IDLE, 0);
        }
    }

    /** The blow only lands if the target is still alive, in reach and in front. */
    private static void strike(SoldierEntity s) {
        LivingEntity t = s.swingTarget;
        s.swingTarget = null;
        if (t == null || !t.isAlive() || t.level() != s.level()) return;
        double reach = s.unit.reach + 0.8;
        if (s.distanceToSqr(t) > reach * reach) return;
        double dx = t.getX() - s.getX(), dz = t.getZ() - s.getZ(), len = Math.sqrt(dx * dx + dz * dz);
        double yr = s.getYRot() * Mth.DEG_TO_RAD;
        if (len > 1e-4 && (dx * -Math.sin(yr) + dz * Math.cos(yr)) / len < 0.3) return;
        if (t instanceof SoldierEntity d && d.phase() == CombatState.GUARD && d.guardingAgainst == s && facing(d, s)) {
            parry(s, d);
            return;
        }
        s.doHurtTarget(t);
    }
}
