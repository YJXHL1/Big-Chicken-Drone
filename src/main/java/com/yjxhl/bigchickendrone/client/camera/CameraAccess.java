/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import net.minecraft.client.Camera;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Runtime-compatible access to Camera's protected transforms.
 * Never use ObfuscationReflectionHelper for SRG names: it expects MCP parameter
 * names and remaps them again. Production uses SRG, development uses official.
 */
final class CameraAccess {
    private static final Method SET_POSITION = method(
            new String[]{"m_90584_", "setPosition"}, double.class, double.class, double.class);
    private static final Method SET_ROTATION = method(
            new String[]{"m_90572_", "setRotation"}, float.class, float.class);
    private static final Field MOUSE_DX = field("f_91516_", "accumulatedDX");
    private static final Field MOUSE_DY = field("f_91517_", "accumulatedDY");

    private static Method method(String[] names, Class<?>... arguments) {
        ReflectiveOperationException last = null;
        for (String name : names) {
            try {
                Method method = Camera.class.getDeclaredMethod(name, arguments);
                method.setAccessible(true);
                return method;
            } catch (ReflectiveOperationException | RuntimeException exception) {
                if (exception instanceof ReflectiveOperationException reflective) last = reflective;
            }
        }
        throw new ExceptionInInitializerError(last == null
                ? new NoSuchMethodException("Camera transform not found") : last);
    }

    private static Field field(String srgName, String officialName) {
        try {
            Field field = net.minecraft.client.MouseHandler.class.getDeclaredField(srgName);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            try {
                Field field = net.minecraft.client.MouseHandler.class.getDeclaredField(officialName);
                field.setAccessible(true);
                return field;
            } catch (ReflectiveOperationException failure) {
                throw new ExceptionInInitializerError(failure);
            }
        }
    }

    /** Consume vanilla's accumulated mouse delta before LocalPlayer.turn can use it. */
    static float consumeGimbalYaw(double sensitivity) throws ReflectiveOperationException {
        return (float) (MOUSE_DX.getDouble(net.minecraft.client.Minecraft.getInstance().mouseHandler) * sensitivity);
    }

    static float consumeGimbalPitch(double sensitivity) throws ReflectiveOperationException {
        return (float) (MOUSE_DY.getDouble(net.minecraft.client.Minecraft.getInstance().mouseHandler) * sensitivity);
    }

    static void clearMouseDelta() throws ReflectiveOperationException {
        Object mouse = net.minecraft.client.Minecraft.getInstance().mouseHandler;
        MOUSE_DX.setDouble(mouse, 0);
        MOUSE_DY.setDouble(mouse, 0);
    }

    static void position(Camera camera, double x, double y, double z) throws ReflectiveOperationException {
        SET_POSITION.invoke(camera, x, y, z);
    }

    static void rotation(Camera camera, float yaw, float pitch) throws ReflectiveOperationException {
        SET_ROTATION.invoke(camera, yaw, pitch);
    }

    private CameraAccess() { }
}
