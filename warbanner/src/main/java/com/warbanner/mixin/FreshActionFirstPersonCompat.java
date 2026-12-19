package com.warbanner.mixin;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Bridges Fresh Action's private runtime types without making Fresh Action a
 * hard compile-time dependency. Its Env and VarStore are discovered once from
 * the live render call.
 */
final class FreshActionFirstPersonCompat {
    private static Class<?> envType;
    private static Field entityField;
    private static Field contextField;
    private static Method varId;
    private static Method setNum;
    private static int firstPersonId = -1;
    private static boolean unavailable;

    private FreshActionFirstPersonCompat() {}

    private static synchronized boolean initialize(Object env) {
        if (envType != null) return true;
        if (unavailable || env == null) return false;
        try {
            Class<?> type = env.getClass();
            Field entity = type.getField("entity");
            Field context = type.getField("context");
            Class<?> storeType = context.getType();
            Method id = storeType.getMethod("id", String.class);
            Method setter = storeType.getMethod("setNum", int.class, double.class);
            int key = (Integer) id.invoke(null, "is_first_person");

            envType = type;
            entityField = entity;
            contextField = context;
            varId = id;
            setNum = setter;
            firstPersonId = key;
            return true;
        } catch (ReflectiveOperationException | LinkageError ex) {
            unavailable = true;
            return false;
        }
    }

    private static Object entity(Object env) {
        if (!initialize(env)) return null;
        try {
            return entityField.get(env);
        } catch (IllegalAccessException ex) {
            return null;
        }
    }

    static boolean isLocalFirstPerson(Object env) {
        Object rendered = entity(env);
        Minecraft mc = Minecraft.getInstance();
        return rendered != null
                && rendered == mc.player
                && rendered == mc.getCameraEntity()
                && mc.options.getCameraType() == CameraType.FIRST_PERSON;
    }

    static void setFirstPersonContext(Object env) {
        if (!initialize(env)) return;
        try {
            Object context = contextField.get(env);
            double value = isLocalFirstPerson(env) ? 1.0D : 0.0D;
            setNum.invoke(context, firstPersonId, value);
        } catch (ReflectiveOperationException ignored) {
            // Keep Fresh Action's own render path operational if its internals change.
        }
    }

    static boolean isStandingStill(Object env) {
        if (!isLocalFirstPerson(env)) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        Vec3 velocity = mc.player.getDeltaMovement();
        return velocity.horizontalDistanceSqr() <= 0.0001D;
    }
}
