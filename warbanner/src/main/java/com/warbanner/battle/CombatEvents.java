package com.warbanner.battle;

import com.warbanner.WarBanner;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** Direction-aware damage: front / flank / rear, shields, stagger and anti-cavalry. Applies to any attacker. */
@EventBusSubscriber(modid = WarBanner.MODID)
public class CombatEvents {
    public static final float COMBAT_SCALE = 0.6f;     // global pacing knob (soldier vs soldier)
    public static final float REAR_MUL = 1.5f, FLANK_MUL = 1.2f, SHIELD_FRONT_MUL = 0.15f, HEAVY_MUL = 1.35f;

    @SubscribeEvent
    public static void onHurt(LivingIncomingDamageEvent e) {
        if (!(e.getEntity() instanceof SoldierEntity victim) || victim.level().isClientSide) return;
        SoldierEntity attacker = e.getSource().getEntity() instanceof SoldierEntity s ? s : null;
        Vec3 from = e.getSource().getSourcePosition();
        // Direct melee damage may not provide a source position; keep attacker tracking reliable.
        if (from == null && attacker != null) from = attacker.position();
        if (from == null) return;                          // fire, falling, etc.
        if (attacker != null && attacker.team == victim.team) { e.setCanceled(true); return; }  // no friendly fire
        if (attacker != null) {
            victim.recentAttacker = attacker;
            victim.lastAttackedTick = victim.tickCount;
        }
        if (WarBanner.kingdomCombat()) {
            // KCC handles blocks, stamina and stagger. We only add what it does not know about: how tired / shaken the
            // attacker is, and the flank / rear bonus that makes getting round an enemy worth the walk.
            if (attacker != null) {
                float kcc = e.getAmount() * Fatigue.damageFactor(attacker);
                double fdx = from.x - victim.getX(), fdz = from.z - victim.getZ(), flen = Math.sqrt(fdx * fdx + fdz * fdz);
                double fyr = victim.yBodyRot * Mth.DEG_TO_RAD;
                double fdot = flen > 1e-4 ? (fdx * -Math.sin(fyr) + fdz * Math.cos(fyr)) / flen : 1;
                if (fdot < -0.5) kcc *= REAR_MUL;
                else if (fdot <= 0.4) kcc *= FLANK_MUL;
                if (fdot <= 0.4 && victim.tickCount - victim.lastFlankShock > 40) {   // being hit from behind / the side rattles him
                    victim.lastFlankShock = victim.tickCount;
                    Morale.shock(victim, fdot < -0.5 ? 2 : 1);
                }
                e.setAmount(kcc);
            }
            return;
        }
        float amt = e.getAmount();
        boolean heavy = false;
        if (attacker != null) {
            heavy = attacker.heavyAttack;
            amt *= COMBAT_SCALE * (float) attacker.unit.damageMul * (heavy ? HEAVY_MUL : 1f);
            if (attacker.unit.antiCavalryMul > 0 && victim.unit.role == UnitType.Role.CAVALRY)
                amt *= (float) attacker.unit.antiCavalryMul;
        }

        double dx = from.x - victim.getX(), dz = from.z - victim.getZ(), len = Math.sqrt(dx * dx + dz * dz);
        double yr = victim.yBodyRot * Mth.DEG_TO_RAD;
        double dot = len > 1e-4 ? (dx * -Math.sin(yr) + dz * Math.cos(yr)) / len : 1;  // 1 = directly in front

        if (dot > 0.4 && victim.isBlocking()) {
            amt *= SHIELD_FRONT_MUL;
            victim.stamina = Math.max(0, victim.stamina - (heavy ? 30f : 12f));
            victim.playSound(SoundEvents.SHIELD_BLOCK, 0.8f, 0.9f + victim.getRandom().nextFloat() * 0.2f);
            if (victim.stamina <= CombatService.STAMINA_EXHAUSTED_THRESHOLD) CombatService.stagger(victim);  // guard broken
        } else {
            boolean rear = dot < -0.5;
            if (rear) amt *= REAR_MUL;
            else if (dot <= 0.4) amt *= FLANK_MUL;
            if (heavy || rear || victim.stamina < 25f) CombatService.stagger(victim);
        }
        e.setAmount(amt);
    }
}
