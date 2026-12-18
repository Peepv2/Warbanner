package com.warbanner.battle;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Shared by server (execution) and client (ghost preview) so both always agree. Pure math. */
public final class OrderLayout {
    public static final double SQUAD_SPACING = 16.0;
    public static final double GAP = 4.0;

    /** width = soldiers per rank chosen by the drag (0 = keep the squad's current width). */
    public record Slot(Vec3 anchor, float yaw, int width) {}

    private OrderLayout() {}

    /** The line can be as long as the selected squads can fill in a single rank, no longer. */
    public static Vec3 clampEnd(List<Integer> counts, Vec3 start, Vec3 end) {
        double max = (counts.size() - 1) * GAP;
        for (int c : counts) max += Math.max(0, c - 1) * Formation.SPACING;
        max = Math.max(max, 2.0);
        double dx = end.x - start.x, dz = end.z - start.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len <= max || len < 1e-6) return end;
        double k = max / len;
        return new Vec3(start.x + dx * k, end.y, start.z + dz * k);
    }

    public static List<Slot> compute(List<Integer> counts, Vec3 start, Vec3 end0, Vec3 firstAnchor, float firstYaw) {
        int n = counts.size();
        Vec3 end = clampEnd(counts, start, end0);
        double dx = end.x - start.x, dz = end.z - start.z;
        double len = Math.sqrt(dx * dx + dz * dz);
        List<Slot> out = new ArrayList<>(n);
        if (len >= 2.0) {
            // left->right drag faces away from the camera side; segment length sets each squad's frontage
            double fx = dz / len, fz = -dx / len;
            float yaw = (float) (Mth.atan2(-fx, fz) * Mth.RAD_TO_DEG);
            double seg = len / n;
            for (int k = 0; k < n; k++) {
                double t = (k + 0.5) / n;
                int w = Mth.clamp((int) Math.floor(seg / Formation.SPACING) + 1, 1, Math.max(1, counts.get(k)));
                out.add(new Slot(new Vec3(start.x + dx * t, start.y, start.z + dz * t), yaw, w));
            }
        } else {
            double tx = start.x - firstAnchor.x, tz = start.z - firstAnchor.z;
            float yaw = firstYaw;
            if (tx * tx + tz * tz > 1.0) yaw = (float) (Mth.atan2(-tx, tz) * Mth.RAD_TO_DEG);
            double lx = Math.cos(yaw * Mth.DEG_TO_RAD), lz = Math.sin(yaw * Mth.DEG_TO_RAD);
            for (int k = 0; k < n; k++) {
                double off = (k - (n - 1) / 2.0) * SQUAD_SPACING;
                out.add(new Slot(new Vec3(start.x + lx * off, start.y, start.z + lz * off), yaw, 0));
            }
        }
        return out;
    }
}
