package com.warbanner.battle;

import com.warbanner.WarBanner;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * How tiredness and morale change what a soldier can do in a fight. One place for every number.
 * Above half stamina a man is at full strength; below it his blows get weaker and (through the attack-speed attribute)
 * slower, down to {@link #MIN_DAMAGE} / {@link #MAX_SLOWDOWN} at empty. A shaken man hits a little softer, a confident one
 * a little harder.
 */
public final class Fatigue {
    static final float FRESH_ABOVE = 0.5f;          // stamina fraction at which fatigue starts to bite
    static final float MIN_DAMAGE = 0.65f;          // damage multiplier at zero stamina
    static final double MAX_SLOWDOWN = 0.35;        // share of attack speed lost at zero stamina
    private static final ResourceLocation SPEED_ID = ResourceLocation.fromNamespaceAndPath(WarBanner.MODID, "fatigue");

    private Fatigue() {}

    /** Multiplier on the damage this soldier deals. */
    public static float damageFactor(SoldierEntity s) {
        float f = s.staminaFrac;
        float stamina = f >= FRESH_ABOVE ? 1f : MIN_DAMAGE + (1f - MIN_DAMAGE) * (f / FRESH_ABOVE);
        float resolve = s.morale >= 70 ? 1.05f : s.morale < 30 ? 0.9f : 1f;
        return stamina * resolve;
    }

    /** Keeps an attack-speed modifier on the soldier in step with his stamina (server side, called each squad update). */
    static void applySpeed(SoldierEntity s) {
        AttributeInstance a = s.getAttribute(Attributes.ATTACK_SPEED);
        if (a == null) return;
        float f = s.staminaFrac;
        double loss = f >= FRESH_ABOVE ? 0.0 : MAX_SLOWDOWN * (1.0 - f / FRESH_ABOVE);
        loss = Math.round(loss * 20.0) / 20.0;       // steps of 5% so the modifier is not rewritten every update
        AttributeModifier cur = a.getModifier(SPEED_ID);
        if (loss <= 0.0) {
            if (cur != null) a.removeModifier(SPEED_ID);
        } else if (cur == null || Math.abs(cur.amount() + loss) > 1e-6) {
            a.addOrReplacePermanentModifier(new AttributeModifier(SPEED_ID, -loss, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }
}
