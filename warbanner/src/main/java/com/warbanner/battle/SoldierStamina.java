package com.warbanner.battle;

import com.kingdomcomecombat.stamina.ServerStaminaState;
import com.warbanner.WarBanner;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.util.Mth;

/**
 * One stamina pool per soldier. With Kingdom Come Combat loaded that pool is KCC's own (the one its attacks, blocks and
 * "exhausted retreat" already spend), so running tires a man for fighting too. Without KCC it is the built-in
 * SoldierEntity.stamina used by the fallback combat. Warbanner never keeps a second pool.
 */
public final class SoldierStamina {
    private SoldierStamina() {}

    /** 0..1 */
    public static float fraction(SoldierEntity s) {
        if (WarBanner.kingdomCombat()) {
            try {
                double max = ServerStaminaState.getMax(s);
                if (max > 0) return (float) Mth.clamp(ServerStaminaState.getCurrent(s) / max, 0.0, 1.0);
            } catch (LinkageError | RuntimeException ignored) { /* fall through to the built-in pool */ }
        }
        return Mth.clamp(s.stamina / CombatService.MAX_STAMINA, 0f, 1f);
    }

    /** Lifts a man's stamina to at least this fraction (used when a routed man rallies, so KCC lets him fight). */
    public static void restoreTo(SoldierEntity s, float frac) {
        if (fraction(s) >= frac) return;
        if (WarBanner.kingdomCombat()) {
            try {
                ServerStaminaState.setCurrent(s, ServerStaminaState.getMax(s) * frac);
                return;
            } catch (LinkageError | RuntimeException ignored) { /* fall through */ }
        }
        s.stamina = Math.max(s.stamina, CombatService.MAX_STAMINA * frac);
    }

    /** Spends stamina (0-100 scale), flooring at empty. KCC then delays regeneration as it does after any exertion. */
    public static void drain(SoldierEntity s, double amount) {
        if (amount <= 0) return;
        if (WarBanner.kingdomCombat()) {
            try {
                if (!ServerStaminaState.consume(s, amount)) ServerStaminaState.setCurrent(s, 0.0);
                return;
            } catch (LinkageError | RuntimeException ignored) { /* fall through */ }
        }
        s.stamina = Math.max(0f, s.stamina - (float) amount);
    }
}
