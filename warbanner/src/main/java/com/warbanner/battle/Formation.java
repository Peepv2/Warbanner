package com.warbanner.battle;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Pure slot math. Anchor = front-centre of the formation; yaw in Minecraft degrees. */
public enum Formation {
    LINE(10, 1.4), COLUMN(3, 1.4), WEDGE(0, 1.4);

    public static final double SPACING = 1.4;

    private final int width;      // default frontage; 0 = wedge (rows grow 1,2,3...)
    private final double spacing;

    Formation(int width, double spacing) { this.width = width; this.spacing = spacing; }

    public int defaultWidth() { return width; }
    public Formation next() { return values()[(ordinal() + 1) % values().length]; }

    public static Formation parse(String s) {
        for (Formation f : values()) if (f.name().equals(s.toUpperCase(Locale.ROOT))) return f;
        return LINE;
    }

    public List<Vec3> slots(int n, Vec3 anchor, float yawDeg) { return slots(n, anchor, yawDeg, 0); }

    /** widthOverride > 0 sets soldiers per rank (frontage); depth = ceil(n / width). Ignored for wedge. */
    public List<Vec3> slots(int n, Vec3 anchor, float yawDeg, int widthOverride) {
        int w = (this != WEDGE && widthOverride > 0) ? widthOverride : width;
        double yaw = yawDeg * Mth.DEG_TO_RAD;
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);   // forward
        double lx = Math.cos(yaw), lz = Math.sin(yaw);    // lateral
        List<Vec3> out = new ArrayList<>(n);
        int placed = 0, row = 0;
        while (placed < n) {
            int rowSize = w == 0 ? row + 1 : w;
            rowSize = Math.min(rowSize, n - placed);
            for (int i = 0; i < rowSize; i++) {
                double lat = (i - (rowSize - 1) / 2.0) * spacing;
                double back = row * spacing;
                out.add(new Vec3(anchor.x + lx * lat - fx * back, anchor.y, anchor.z + lz * lat - fz * back));
            }
            placed += rowSize;
            row++;
        }
        return out;
    }
}
