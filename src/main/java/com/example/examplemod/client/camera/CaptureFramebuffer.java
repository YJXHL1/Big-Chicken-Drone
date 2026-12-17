package com.example.examplemod.client.camera;

import com.example.examplemod.entity.AbstractDroneEntity;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;

/** Renders the drone view into a dedicated target before any HUD is drawn. */
public final class CaptureFramebuffer {
    private static RenderTarget target;
    private static int requestedWidth;
    private static int requestedHeight;
    private static boolean ready;
    private static boolean capturing;

    /** True while the extra high-resolution capture pass is rendering (AR overlays are skipped). */
    public static boolean isCapturing() { return capturing; }

    public static void resize(int width, int height) {
        requestedWidth = width;
        requestedHeight = height;
        ready = false;
        if (target != null) target.clear(Minecraft.ON_OSX);
    }

    public static boolean capture(AbstractDroneEntity drone, Camera camera, float partialTick, org.joml.Matrix4f projection) {
        if (requestedWidth <= 0 || !RenderSystem.isOnRenderThread()) return false;
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.getMainRenderTarget();
        int width = requestedWidth, height = requestedHeight;
        if (main.width != width || main.height != height) {
            main.resize(width, height, Minecraft.ON_OSX);
            minecraft.gameRenderer.resize(width, height);
            ready = false;
            return false;
        }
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
        try {
            minecraft.levelRenderer.renderLevel(worldPose, partialTick, System.nanoTime(), false, camera,
                    minecraft.gameRenderer, minecraft.gameRenderer.lightTexture(), projection);
        } finally {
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
        }
        return target;
    }

    public static RenderTarget current() { return ready ? target : null; }

    public static void release() {
        requestedWidth = requestedHeight = 0;
        ready = false;
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.getMainRenderTarget();
        int width = minecraft.getWindow().getWidth(), height = minecraft.getWindow().getHeight();
        if (main.width != width || main.height != height) {
            main.resize(width, height, Minecraft.ON_OSX);
            minecraft.gameRenderer.resize(width, height);
        }
    }

    private CaptureFramebuffer() {}
}
