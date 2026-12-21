package com.warbanner.battle;

import com.kingdomcomecombat.ai.HumanoidCombatAiProfile;
import com.kingdomcomecombat.ai.HumanoidCombatAiProfiles;
import com.kingdomcomecombat.ai.HumanoidCombatAiState;
import com.kingdomcomecombat.combat.AttackMoveConfig;
import com.kingdomcomecombat.combat.CombatControlConfig;
import com.kingdomcomecombat.combat.CombatWeaponUtil;
import com.kingdomcomecombat.combat.ServerCombatControlState;
import com.kingdomcomecombat.combat.ServerCombatState;
import com.kingdomcomecombat.stamina.ServerStaminaState;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only window into KCC's humanoid attack lifecycle for WarBanner soldiers: shared by the KCC mixins (decision
 * window tightening) and by "/battle attackdebug" (why is this man not swinging?). Only call while KCC is loaded.
 */
public final class KccAttackDebug {
    private static final Logger LOG = LoggerFactory.getLogger("warbanner/kcc");
    private static Map<UUID, HumanoidCombatAiState> states;
    private static boolean tried;

    private KccAttackDebug() {}

    @SuppressWarnings("unchecked")
    private static Map<UUID, HumanoidCombatAiState> states() {
        if (!tried) {
            tried = true;
            try {
                Field f = Class.forName("com.kingdomcomecombat.ai.HumanoidCombatAiTicker").getDeclaredField("STATES");
                f.setAccessible(true);
                states = (Map<UUID, HumanoidCombatAiState>) f.get(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                LOG.warn("WarBanner: cannot read KCC AI states ({}); decision-window tightening and attackdebug are off", ex.toString());
            }
        }
        return states;
    }

    public static HumanoidCombatAiState state(Mob mob) {
        Map<UUID, HumanoidCombatAiState> m = states();
        return m == null ? null : m.get(mob.getUUID());
    }

    public static boolean isAttacking(Mob mob) {
        return ServerCombatState.getAttack(mob.getUUID()) != null;
    }

    /**
     * KCC resets its 10-tick decision timer before checking any gate, so one failed gate (target mid-swing, lock,
     * stamina, out of range) costs half a second. When a soldier decided this tick and did not start an attack, retry
     * in 3 ticks; when he is only waiting on his attack cooldown, decide exactly when it ends.
     */
    public static void tightenDecisionWindow(Mob mob) {
        HumanoidCombatAiState st = state(mob);
        if (st == null) return;
        if (st.attackCooldownTicks > 0) {
            if (st.decisionTicks > st.attackCooldownTicks) st.decisionTicks = st.attackCooldownTicks;
        } else if (st.decisionTicks >= 10 && !isAttacking(mob)) {
            st.decisionTicks = 3;
        }
    }

    /** Ordered like KCC's tickMob gates; the first line marked BLOCKED is what stops this soldier right now. */
    public static List<String> explain(SoldierEntity s) {
        List<String> out = new ArrayList<>();
        HumanoidCombatAiProfile base = HumanoidCombatAiProfiles.getProfile(s);
        HumanoidCombatAiState st = state(s);
        LivingEntity t = s.getTarget();
        String head = s.unit.label + " #" + s.getId();
        if (base == null || st == null) { out.add(head + ": no KCC profile/state (not ticked by KCC yet)"); return out; }
        if (t == null) { out.add(head + ": BLOCKED no KCC target (WarBanner has not assigned one)"); return out; }
        double dist = s.distanceTo(t);
        double gate = SoldierEntity.attackGate(s.unit, base.attackDistance());
        boolean enemySoldier = t instanceof SoldierEntity o && o.team != s.team;
        AttackMoveConfig nextMove = CombatWeaponUtil.resolveAttackMove(s, st.direction);
        double nextStaminaCost = nextMove == null ? 0.0
                : nextMove.staminaCost() * CombatControlConfig.MOB_ATTACK_STAMINA_COST_MULTIPLIER;
        String why = "ready";
        if (dist > base.combatEnterDistance()) why = "BLOCKED outside KCC combat distance " + base.combatEnterDistance();
        else if (isAttacking(s)) why = "BLOCKED own attack active";
        else if (st.attackCooldownTicks > 0) why = "BLOCKED attack cooldown " + st.attackCooldownTicks;
        else if (!ServerCombatControlState.canAttack(s)) why = "BLOCKED KCC canAttack=false (blocking/stunned/dodging)";
        else if (st.handSwitchCooldownTicks > 0) why = "BLOCKED hand-switch cooldown " + st.handSwitchCooldownTicks;
        else if (dist > gate) why = String.format("BLOCKED out of range %.2f > %.2f", dist, gate);
        else if (!enemySoldier && ServerCombatState.getAttack(t.getUUID()) != null) why = "BLOCKED target mid-attack (not exempt)";
        else if (st.stanceSwitchLockTicks > 0) why = "BLOCKED stance lock " + st.stanceSwitchLockTicks;
        else if (!ServerStaminaState.hasAtLeast(s, nextStaminaCost))
            why = String.format("BLOCKED insufficient KCC stamina %.1f < %.1f",
                    ServerStaminaState.getCurrent(s), nextStaminaCost);
        else if (st.decisionTicks > 0) why = "waiting decision timer " + st.decisionTicks;
        out.add(String.format("%s: %s | dir=%s dist=%.2f gate=%.2f stamina=%.1f/%.1f nextCost=%.1f targetSwinging=%b",
                head, why, st.direction, dist, gate, ServerStaminaState.getCurrent(s), ServerStaminaState.getMax(s),
                nextStaminaCost, ServerCombatState.getAttack(t.getUUID()) != null));
        return out;
    }
}