package com.warbanner.battle;

import com.kingdomcomecombat.ai.AiAttackCoordinator;
import com.warbanner.WarBanner;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;

/**
 * Kingdom Come Combat's AiAttackCoordinator hands out one "attack turn" per target: while one mob is mid-attack on a
 * target, no other mob may start an attack on that same target. That is right for a lone player fighting a mob pack,
 * but in a battle it turns every 2v1 into a queue. This bridge drops those per-target turns for Warbanner soldiers
 * only (every tick, before and after KCC's own tick), so flanking men can attack together.
 *
 * It does not touch KCC's blocking, parrying, stamina or animation. If KCC's internals ever change and the lookup
 * fails, it logs once and does nothing; soldiers then simply fall back to KCC's queueing.
 */
@EventBusSubscriber(modid = WarBanner.MODID)
public final class KccBridge {
    private static final Logger LOG = LoggerFactory.getLogger("warbanner/kcc");
    private static Map<Object, Object> turns;
    private static boolean tried;

    private KccBridge() {}

    @SuppressWarnings("unchecked")
    private static void init() {
        tried = true;
        if (!WarBanner.kingdomCombat()) return;
        try {
            Field f = AiAttackCoordinator.class.getDeclaredField("ATTACK_TURNS_BY_TARGET");
            f.setAccessible(true);
            turns = (Map<Object, Object>) f.get(null);
            LOG.info("Warbanner: KCC attack-turn queue bridged for soldiers");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            LOG.warn("Warbanner: could not bridge KCC attack turns ({}); soldiers will queue per target", ex.toString());
        }
    }

    /** True if the bridge is active (for /battle debug output). */
    public static boolean active() { return turns != null; }

    private static void clear() {
        if (!tried) init();
        if (turns == null || turns.isEmpty()) return;
        try {
            turns.keySet().removeIf(k -> k instanceof UUID id && SquadManager.isSoldier(id));
        } catch (RuntimeException ex) {
            LOG.warn("Warbanner: KCC turn clearing failed, disabling bridge ({})", ex.toString());
            turns = null;
        }
    }

    @SubscribeEvent
    public static void pre(ServerTickEvent.Pre e) { clear(); }

    @SubscribeEvent
    public static void post(ServerTickEvent.Post e) { clear(); }
}
