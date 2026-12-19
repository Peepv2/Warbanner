package com.warbanner.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** Every command key is a normal rebindable KeyMapping (Options > Controls > War Banner). */
public class RtsKeys {
    public static final KeyMapping TOGGLE =
            new KeyMapping("key.warbanner.rts", GLFW.GLFW_KEY_R, "key.categories.warbanner");
    public static final KeyMapping COMBAT_MODE =
            new KeyMapping("key.warbanner.combat_mode", GLFW.GLFW_KEY_J, "key.categories.warbanner");

    public static final KeyMapping LINE = key("formation_line", GLFW.GLFW_KEY_F);
    public static final KeyMapping COLUMN = key("formation_column", GLFW.GLFW_KEY_G);
    public static final KeyMapping WEDGE = key("formation_wedge", GLFW.GLFW_KEY_H);
    public static final KeyMapping NARROW = key("width_narrow", GLFW.GLFW_KEY_LEFT_BRACKET);
    public static final KeyMapping WIDEN = key("width_widen", GLFW.GLFW_KEY_RIGHT_BRACKET);
    public static final KeyMapping HALT = key("halt", GLFW.GLFW_KEY_C);
    public static final KeyMapping HOLD = key("hold", GLFW.GLFW_KEY_V);
    public static final KeyMapping WALK = key("pace_walk", GLFW.GLFW_KEY_B);
    public static final KeyMapping RUN = key("pace_run", GLFW.GLFW_KEY_N);
    public static final KeyMapping CHARGE = key("pace_charge", GLFW.GLFW_KEY_T);
    public static final KeyMapping MINIMAP = key("minimap", GLFW.GLFW_KEY_M);
    public static final KeyMapping ROTATE_LEFT = key("rotate_left", GLFW.GLFW_KEY_Z);
    public static final KeyMapping ROTATE_RIGHT = key("rotate_right", GLFW.GLFW_KEY_X);

    /** SELECT.get(i) selects the (i+1)th squad card. */
    public static final List<KeyMapping> SELECT = List.of(
            key("select_1", GLFW.GLFW_KEY_1), key("select_2", GLFW.GLFW_KEY_2), key("select_3", GLFW.GLFW_KEY_3),
            key("select_4", GLFW.GLFW_KEY_4), key("select_5", GLFW.GLFW_KEY_5), key("select_6", GLFW.GLFW_KEY_6),
            key("select_7", GLFW.GLFW_KEY_7), key("select_8", GLFW.GLFW_KEY_8), key("select_9", GLFW.GLFW_KEY_9));

    public static final List<KeyMapping> ALL;
    static {
        List<KeyMapping> l = new ArrayList<>(List.of(TOGGLE, COMBAT_MODE, LINE, COLUMN, WEDGE, NARROW, WIDEN, HALT, HOLD, WALK, RUN, CHARGE, MINIMAP,
                ROTATE_LEFT, ROTATE_RIGHT));
        l.addAll(SELECT);
        ALL = List.copyOf(l);
    }

    private static KeyMapping key(String id, int code) {
        return new KeyMapping("key.warbanner." + id, KeyConflictContext.GUI, InputConstants.Type.KEYSYM,
                code, "key.categories.warbanner");
    }
}
