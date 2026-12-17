/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;

/**
 * Vanilla 1.20.1 positions its terrain render queue from Minecraft.player rather
 * than the Camera entity. For a drone frame only, change the local player's raw
 * coordinate fields so vanilla builds that queue at the aircraft. This never
 * calls teleport/setPos, updates an entity section, or sends a movement packet.
 * The original fields are restored immediately after the world is rendered.
 */
final class DroneRenderOrigin {
    private static Field position;
    private static Field renderChunksInFrustum;
    private static boolean available;
    private static boolean initialized;
    private static boolean active;
    private static Vec3 savedPosition;
    private static double savedXo;
    private static double savedYo;
    private static double savedZo;
    private static double savedXOld;
    private static double savedYOld;
    private static double savedZOld;

    private DroneRenderOrigin() { }

    static void begin(net.minecraft.client.Camera camera) {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (!DroneCamera.isOperating() || player == null || !prepare()) return;
        restore();
        try {
            savedPosition = player.position();
            savedXo = player.xo;
            savedYo = player.yo;
            savedZo = player.zo;
            savedXOld = player.xOld;
            savedYOld = player.yOld;
            savedZOld = player.zOld;
            Vec3 view = camera.getPosition();
            // No setPos()/teleportTo(): deliberately bypass entity section migration.
            position.set(player, view);
            player.xo = view.x;
            player.yo = view.y;
            player.zo = view.z;
            player.xOld = view.x;
            player.yOld = view.y;
            player.zOld = view.z;
            active = true;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            restoreQuietly();
            available = false;
            if (Boolean.getBoolean("bcdLinkTest")) {
                com.yjxhl.bigchickendrone.BigChickenDroneMod.LOGGER.error("BCD_RENDER_ORIGIN_FAILED", exception);
            }
        }
    }

    /**
     * The position shift is only needed while vanilla's terrain setup reads the local player
     * position (setupRender). Entity rendering happens after the solid-block stage, so the
     * player's real position is restored there: the pilot stays at the real spot and is rendered
     * normally instead of appearing as a giant body at the camera.
     */
    static void restoreForEntities() {
        restore();
    }

    /** Called after AFTER_LEVEL, and defensively at the start of every client tick. */
    static void restore() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!active || player == null) {
            active = false;
            return;
        }
        try {
            position.set(player, savedPosition);
            player.xo = savedXo;
            player.yo = savedYo;
            player.zo = savedZo;
            player.xOld = savedXOld;
            player.yOld = savedYOld;
            player.zOld = savedZOld;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            available = false;
        } finally {
            active = false;
            savedPosition = null;
        }
    }

    /** Development-only evidence that vanilla actually selected the remote render chunks. */
    static String diagnostics() {
        Minecraft minecraft = Minecraft.getInstance();
        if (!active || minecraft.player == null || !initialized) return "origin=inactive available=" + available;
        try {
            Object visible = renderChunksInFrustum.get(minecraft.levelRenderer);
            int count = ((java.util.Collection<?>) visible).size();
            return "origin=" + minecraft.player.position() + " visibleChunks=" + count;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return "origin=diagnostic-error";
        }
    }

    private static boolean prepare() {
        if (initialized) return available;
        initialized = true;
        try {
            position = field(Entity.class, "position", "f_19825_");
            renderChunksInFrustum = field(net.minecraft.client.renderer.LevelRenderer.class,
                    "renderChunksInFrustum", "f_194297_");
            available = true;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            available = false;
        }
        return available;
    }

    private static Field field(Class<?> owner, String official, String srg) throws NoSuchFieldException {
        try {
            Field result = owner.getDeclaredField(official);
            result.setAccessible(true);
            return result;
        } catch (NoSuchFieldException ignored) {
            Field result = owner.getDeclaredField(srg);
            result.setAccessible(true);
            return result;
        }
    }

    private static void restoreQuietly() {
        try { restore(); } catch (RuntimeException ignored) { active = false; }
    }
}
