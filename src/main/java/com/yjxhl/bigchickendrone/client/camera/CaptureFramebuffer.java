/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;

import java.lang.reflect.Field;

/**
 * Renders the drone view into a dedicated off-screen target before any HUD is drawn.
 *
 * <p>Important: the main render target is never resized to the capture resolution. Changing the
 * main framebuffer while the window stays at its real size makes the game's viewport, GUI scale
 * and final blit disagree, which locks / crops the camera view as soon as recording starts.
 * The capture pass always renders into its own target at the requested resolution instead.</p>
 */
public final class CaptureFramebuffer {
    /** Private LevelRenderer post-processing state that would otherwise rebind the main target. */
    private static final String[][] POST_FIELDS = {
            {"transparencyChain", "f_109418_"},
            {"translucentTarget", "f_109413_"},
            {"itemEntityTarget", "f_109414_"},
            {"particlesTarget", "f_109415_"},
            {"weatherTarget", "f_109416_"},
            {"cloudsTarget", "f_109417_"},
            {"entityEffect", "f_109412_"},
            {"entityTarget", "f_109411_"}
    };
    private static RenderTarget target;
    private static int requestedWidth;
    private static int requestedHeight;
    private static boolean ready;
    private static boolean capturing;
    private static Field[] postFields;
    private static boolean postFieldsResolved;

    /** True while the extra high-resolution capture pass is rendering (AR / HUD extras are skipped). */
    public static boolean isCapturing() { return capturing; }

    public static boolean isReady() { return ready && target != null; }

    public static void resize(int width, int height) {
        if (requestedWidth != width || requestedHeight != height) {
            requestedWidth = width;
            requestedHeight = height;
            ready = false;
        }
    }

    public static boolean capture(AbstractDroneEntity drone, Camera camera, float partialTick, org.joml.Matrix4f projection) {
        if (requestedWidth <= 0 || requestedHeight <= 0 || !RenderSystem.isOnRenderThread() || capturing) return false;
        if (!MediaCapture.shouldRenderCapturePass()) return false;
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.getMainRenderTarget();
        int width = requestedWidth, height = requestedHeight;
        RenderTarget capture = get(width, height);
        capture.clear(Minecraft.ON_OSX);
        capture.bindWrite(true);
        DroneRenderOrigin.begin(camera);
        DroneCamera.prepareFrustum(camera, projection);
        com.mojang.blaze3d.vertex.PoseStack worldPose = new com.mojang.blaze3d.vertex.PoseStack();
        worldPose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(camera.getXRot()));
        worldPose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(camera.getYRot() + 180));
        minecraft.gameRenderer.setRenderHand(false);
        capturing = true;
        Object[] detached = detachPostEffects(minecraft.levelRenderer);
        try {
            minecraft.levelRenderer.renderLevel(worldPose, partialTick, System.nanoTime(), false, camera,
                    minecraft.gameRenderer, minecraft.gameRenderer.lightTexture(), projection);
        } finally {
            restorePostEffects(minecraft.levelRenderer, detached);
            capturing = false;
            DroneRenderOrigin.restore();
            capture.unbindWrite();
            main.bindWrite(true);
            minecraft.gameRenderer.setRenderHand(true);
        }
        ready = true;
        return true;
    }

    public static RenderTarget get(int width, int height) {
        if (!RenderSystem.isOnRenderThread()) throw new IllegalStateException("Capture target requires render thread");
        if (target == null || target.width != width || target.height != height) {
            if (target != null) target.destroyBuffers();
            target = new TextureTarget(width, height, true, Minecraft.ON_OSX);
            target.setClearColor(0, 0, 0, 1);
            ready = false;
        }
        return target;
    }

    public static RenderTarget current() { return ready ? target : null; }

    /** Drops the off-screen target and its GPU buffers; never touches the window's main target. */
    public static void release() {
        requestedWidth = requestedHeight = 0;
        ready = false;
        RenderTarget old = target;
        target = null;
        if (old != null) {
            if (RenderSystem.isOnRenderThread()) old.destroyBuffers();
            else RenderSystem.recordRenderCall(old::destroyBuffers);
        }
    }

    /**
     * Temporarily detaches LevelRenderer's post-processing chains and their intermediate targets.
     * With them null, renderLevel() draws solid, cutout, entities, translucent, particles, clouds
     * and weather straight into the currently bound capture target, instead of rebinding and
     * overwriting the main framebuffer (which would also corrupt the live camera view).
     */
    private static Object[] detachPostEffects(LevelRenderer renderer) {
        Field[] fields = postEffectFields();
        if (fields == null) return null;
        Object[] saved = new Object[fields.length];
        int copied = 0;
        try {
            for (int i = 0; i < fields.length; i++) {
                saved[i] = fields[i].get(renderer);
                fields[i].set(renderer, null);
                copied = i + 1;
            }
            return saved;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            BigChickenDroneMod.LOGGER.warn("Capture pass could not detach post effects; using fallback", exception);
            for (int i = copied - 1; i >= 0; i--) {
                try { fields[i].set(renderer, saved[i]); } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
            return null;
        }
    }

    private static void restorePostEffects(LevelRenderer renderer, Object[] saved) {
        Field[] fields = postFields;
        if (fields == null || saved == null) return;
        for (int i = 0; i < fields.length; i++) {
            try { fields[i].set(renderer, saved[i]); }
            catch (ReflectiveOperationException | RuntimeException exception) {
                BigChickenDroneMod.LOGGER.warn("Capture pass could not restore a post-effect field", exception);
            }
        }
    }

    private static Field[] postEffectFields() {
        if (postFieldsResolved) return postFields;
        postFieldsResolved = true;
        try {
            Field[] fields = new Field[POST_FIELDS.length];
            for (int i = 0; i < POST_FIELDS.length; i++) {
                Field field = declaredField(LevelRenderer.class, POST_FIELDS[i][0], POST_FIELDS[i][1]);
                field.setAccessible(true);
                fields[i] = field;
            }
            postFields = fields;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            postFields = null;
            BigChickenDroneMod.LOGGER.warn("Capture post-effect fields unavailable; recording uses best effort", exception);
        }
        return postFields;
    }

    private static Field declaredField(Class<?> owner, String official, String srg) throws NoSuchFieldException {
        try {
            return owner.getDeclaredField(official);
        } catch (NoSuchFieldException ignored) {
            return owner.getDeclaredField(srg);
        }
    }

    private CaptureFramebuffer() {}
}
