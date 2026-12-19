package com.warbanner.battle;

import com.warbanner.net.OrderPayload;
import com.warbanner.entity.SoldierEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Server-side validation and execution of client order requests. */
public class OrderHandler {
    private static final double MAX_ORDER_DIST_SQ = 400.0 * 400.0;
    private static final double CHARGE_SEEK_RADIUS = 80.0;
    /** Orders shorter than this just re-deal the slots: every man walks to his new place, nobody wheels. */
    private static final double REFORM_DISTANCE = 24.0;


    /** A changed formation shape gives every soldier a new nearest slot; keep indices only while geometry is unchanged. */
    private static void invalidateSlotAssignments(ServerPlayer player, Squad squad) {
        for (UUID id : squad.members) {
            if (player.serverLevel().getEntity(id) instanceof SoldierEntity soldier) soldier.slotIndex = -1;
        }
    }

    /** Explicit orders replace cached marching routes and any temporary narrow-passage frontage. */
    private static void clearMarchState(ServerPlayer player, Squad squad) {
        SquadManager.clearFormationRoute(squad);
        if (squad.travelWidth != 0) {
            squad.travelWidth = 0;
            for (UUID id : squad.members) {
                if (player.serverLevel().getEntity(id) instanceof SoldierEntity soldier)
                    soldier.slotIndex = -1;
            }
        }
        squad.travelWidthCandidate = 0;
        squad.travelWidthCandidateTicks = 0;
    }

    public static void apply(ServerPlayer p, OrderPayload o) {
        if (o.ids().isEmpty() || o.ids().size() > 32) return;
        List<Squad> squads = new ArrayList<>();
        for (int id : o.ids()) {
            Squad s = SquadManager.get(id);
            if (s != null && s.dimension == p.level().dimension() && SquadManager.canCommand(p, s)) squads.add(s);
        }
        if (squads.isEmpty()) return;

        if (o.kind() == 1) {                       // set formation
            Formation[] v = Formation.values();
            if (o.formation() < 0 || o.formation() >= v.length) return;
            for (Squad s : squads) {
                Formation next = v[o.formation()];
                if (s.formation != next || s.width != 0) {
                    s.formation = next;
                    s.width = 0;
                    clearMarchState(p, s);
                    invalidateSlotAssignments(p, s);
                }
            }
            return;
        }
        if (o.kind() == 2) {                       // widen / narrow (formation field carries the delta)
            int delta = o.formation();
            if (Math.abs(delta) > 10) return;
            for (Squad s : squads) {
                if (s.formation == Formation.WEDGE) continue;
                int nextWidth = Mth.clamp(s.effectiveWidth() + delta, 1, Math.max(1, s.members.size()));
                if (nextWidth != s.effectiveWidth()) {
                    s.width = nextWidth;
                    clearMarchState(p, s);
                    invalidateSlotAssignments(p, s);
                }
            }
            return;
        }
        if (o.kind() == 3) {                       // attack squad (target id carried in sx)
            Squad target = SquadManager.get((int) o.sx());
            if (target == null || target.dimension != p.level().dimension()) return;
            for (Squad s : squads) if (s.team != target.team) {
                s.attackTarget = target.id;
                s.hold = false;
                s.moveOrderActive = false;
                s.goal = null;
                clearMarchState(p, s);
                s.goalYaw = Float.NaN;
                s.engaged = false;
                s.engagedTarget = 0;
                s.yielding = false;
                if (s.regrouping) s.pace = s.regroupPace;
                s.regrouping = false;
            }
            return;
        }
        if (o.kind() == 5) {                       // hold-position stance (formation field: 1 = on)
            boolean hold = o.formation() != 0;
            for (Squad s : squads) {
                s.hold = hold;
                if (!hold) continue;
                // HOLD is a position order, not just a combat preference: cancel any march,
                // attack advance, or regroup route so the line actually stays where commanded.
                s.attackTarget = 0;
                s.moveOrderActive = false;
                if (s.regrouping) s.pace = s.regroupPace;
                s.regrouping = false;
                s.goal = null;
                clearMarchState(p, s);
                s.engaged = false;
                s.engagedTarget = 0;
                s.yielding = false;
                if (s.centroid != null) s.anchor = s.centroid;
                s.settled = false;
            }
            return;
        }
        if (o.kind() == 4) {                       // halt: stop fighting, regroup where we stand
            for (Squad s : squads) {
                s.attackTarget = 0; s.engaged = false; s.engagedTarget = 0; s.yielding = false; s.moveOrderActive = false;
                if (s.regrouping) s.pace = s.regroupPace;
                s.regrouping = false; s.goal = null;
                clearMarchState(p, s);
                s.anchor = s.centroid != null ? s.centroid : s.anchor; s.settled = false;
            }
            return;
        }
        if (o.kind() == 7) {                       // shield push: every ready shield-bearer shoves his foe
            for (Squad s : squads) s.shoveUntil = p.level().getGameTime() + ShieldPush.ORDER_WINDOW;
            return;
        }
        if (o.kind() == 6) {                       // movement order: walk / run / charge (formation field = ordinal)
            if (o.formation() < 0 || o.formation() >= Pace.values().length) return;
            Pace pace = Pace.of(o.formation());
            for (Squad s : squads) {
                s.pace = pace;
                // Regrouping temporarily forces RUN, but a pace order issued during that retreat
                // must still be the pace restored once the formation has reassembled.
                if (s.regrouping) s.regroupPace = pace;
                if (pace != Pace.WALK) s.hold = false;        // a held line cannot run or charge
                if (pace == Pace.CHARGE && s.centroid != null) {
                    Squad foe = s.attackTarget != 0 ? SquadManager.get(s.attackTarget)
                            : SquadManager.nearestEnemySquad(s, CHARGE_SEEK_RADIUS);
                    if (foe != null && foe.team != s.team) {
                        // Charge supersedes a previous move/reform order and commits the squad to its target.
                        s.attackTarget = foe.id;
                        s.moveOrderActive = false;
                        s.regrouping = false;
                        s.goal = null;
                        clearMarchState(p, s);
                        s.goalYaw = Float.NaN;
                        s.engaged = false;
                        s.engagedTarget = 0;
                        s.yielding = false;
                    }
                }
            }
            return;
        }
        if (o.kind() != 0) return;                 // move

        double[] vals = {o.sx(), o.sy(), o.sz(), o.ex(), o.ey(), o.ez()};
        for (double d : vals) if (!Double.isFinite(d)) return;
        Vec3 start = new Vec3(o.sx(), o.sy(), o.sz());
        Vec3 end = new Vec3(o.ex(), o.ey(), o.ez());
        if (start.distanceToSqr(p.position()) > MAX_ORDER_DIST_SQ) return;
        if (end.distanceToSqr(p.position()) > MAX_ORDER_DIST_SQ) return;

        List<Integer> counts = new ArrayList<>();
        for (Squad s : squads) counts.add(s.members.size());
        List<OrderLayout.Slot> layout = OrderLayout.compute(counts, start, end,
                squads.get(0).anchor, squads.get(0).yaw);
        for (int k = 0; k < squads.size(); k++) {
            Squad s = squads.get(k);
            s.attackTarget = 0;
            s.moveOrderActive = true;
            s.hold = false;
            if (s.regrouping) s.pace = s.regroupPace;
            s.regrouping = false;
            s.settled = false;
            s.engaged = false; s.engagedTarget = 0; s.yielding = false;
            clearMarchState(p, s);
            Vec3 target = layout.get(k).anchor();
            Vec3 from = s.centroid != null ? s.centroid : s.anchor;
            double dist = Math.sqrt(target.subtract(from).horizontalDistanceSqr());
            if (dist <= REFORM_DISTANCE) {
                // Short order: the new formation exists at once and every man walks straight to his own place,
                // keeping the way he is facing until he gets there. No wheeling of the whole grid.
                s.anchor = target;
                s.yaw = layout.get(k).yaw();
                s.goal = null;
                s.goalYaw = Float.NaN;
                invalidateSlotAssignments(p, s);
            } else {
                s.goal = target;                           // long order: the anchor marches at the squad's pace
                s.goalYaw = layout.get(k).yaw();
            }
            int nextWidth = layout.get(k).width();
            if (nextWidth > 0) {
                if (nextWidth != s.effectiveWidth()) invalidateSlotAssignments(p, s);
                s.width = nextWidth;
            }
        }
    }
}
