/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.ui;

import com.yjxhl.bigchickendrone.client.camera.CaptureFramebuffer;
import com.yjxhl.bigchickendrone.client.camera.DroneCamera;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/**
 * AR return-to-home overlay: a 3D flight path ribbon from the drone to the landing point, a
 * landing-point marker, the recent flight trail, and (during descent) a ground projection
 * crosshair showing where the aircraft is pointing. Labels are projected into the HUD.
 */
public final class ArOverlay {
    private static final int PATH_COLOR = 0xCC4FE3FF;
    private static final int TRAIL_COLOR = 0x805FD0FF;
    private static final int OK_COLOR = 0xE06DE0C3;
    private static final int WARN_COLOR = 0xE0FFC85A;
    private static final int BAD_COLOR = 0xE0FF6262;

    private static final Matrix4f LAST_POSE = new Matrix4f();
    private static boolean hasPose;
    private static double camX, camY, camZ;
    private static final List<Vec3> trail = new ArrayList<>();
    private static int trailTicks;
    private static int groundY = Integer.MIN_VALUE;

    private ArOverlay() { }

    private static void reset() {
        trail.clear();
        trailTicks = 0;
        groundY = Integer.MIN_VALUE;
    }

    /** Runs in the world render stage AFTER_WEATHER (poseStack = projection * camera rotation). */
    public static void renderWorld(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        AbstractDroneEntity drone = DroneCamera.getDrone();
        if (minecraft.level == null || !DroneCamera.isActive() || drone == null) {
            reset();
            return;
        }
        if (CaptureFramebuffer.isCapturing()) return; // never bake the AR OSD into captured frames

        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        Matrix4f matrix = new Matrix4f(event.getPoseStack().last().pose());
        LAST_POSE.set(matrix);
        hasPose = true;
        camX = cam.x;
        camY = cam.y;
        camZ = cam.z;

        AbstractDroneEntity.RthPhase phase = drone.getRthPhase();
        if (phase == AbstractDroneEntity.RthPhase.NONE) {
            reset();
            return;
        }
        if (drone.isReturningHome()) {
            if (++trailTicks % 6 == 0) {
                trail.add(drone.position());
                if (trail.size() > 80) trail.remove(0);
            }
        } else {
            trailTicks = 0;
        }

        BlockPos home = drone.getHomePos() != null ? drone.getHomePos() : drone.blockPosition();
        double hx = home.getX() + 0.5, hz = home.getZ() + 0.5;
        float surfaceY = drone.getRthSurfaceY();
        if (surfaceY <= 0f) surfaceY = home.getY();
        float altitude = drone.getRthAltitude();
        if (altitude <= 0f) altitude = (float) Math.max(drone.getY(), surfaceY + 12f);
        boolean descending = phase == AbstractDroneEntity.RthPhase.DESCEND
                || phase == AbstractDroneEntity.RthPhase.LANDING_HOLD;
        groundY = descending ? groundBelow(minecraft.level, drone.getX(), drone.getY(), drone.getZ()) : Integer.MIN_VALUE;

        Vec3 look = new Vec3(camera.getLookVector());
        Tesselator tessellator = Tesselator.getInstance();
        BufferBuilder buffer = tessellator.getBuilder();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        // Recent flight trail
        for (int i = 1; i < trail.size(); i++) {
            Vec3 a = trail.get(i - 1), b = trail.get(i);
            if (a.distanceToSqr(b) > 64.0) continue; // teleport / new session gap
            int alpha = (int) (0x30 + 0x50 * (i / (float) trail.size()));
            lineSegment(buffer, matrix, cam, look, a.add(0, 0.05, 0), b.add(0, 0.05, 0), 0.035f, (TRAIL_COLOR & 0x00FFFFFF) | (alpha << 24));
        }

        // Planned RTH path: drone -> ascent point -> cruise point above home -> landing point
        Vec3 p0 = drone.position().add(0, 0.06, 0);
        Vec3 p1 = new Vec3(drone.getX(), altitude, drone.getZ());
        Vec3 p2 = new Vec3(hx, altitude, hz);
        Vec3 p3 = new Vec3(hx, surfaceY + 0.08, hz);
        if (phase == AbstractDroneEntity.RthPhase.ASCEND) {
            lineSegment(buffer, matrix, cam, look, p0, p1, 0.075f, PATH_COLOR);
            lineSegment(buffer, matrix, cam, look, p1, p2, 0.06f, (PATH_COLOR & 0x00FFFFFF) | 0x66000000);
            lineSegment(buffer, matrix, cam, look, p2, p3, 0.06f, (PATH_COLOR & 0x00FFFFFF) | 0x66000000);
        } else if (phase == AbstractDroneEntity.RthPhase.CRUISE) {
            lineSegment(buffer, matrix, cam, look, p1, p2, 0.075f, PATH_COLOR);
            lineSegment(buffer, matrix, cam, look, p2, p3, 0.06f, (PATH_COLOR & 0x00FFFFFF) | 0x88000000);
        } else {
            lineSegment(buffer, matrix, cam, look, p0, p3, 0.075f, PATH_COLOR);
        }

        int markerColor = phase == AbstractDroneEntity.RthPhase.LANDED
                ? OK_COLOR : switch (drone.getLandingProtection()) {
            case WATER, UNEVEN -> WARN_COLOR;
            default -> OK_COLOR;
        };
        ring(buffer, matrix, cam, look, hx, surfaceY + 0.08, hz, 1.15, markerColor, 0.06f);
        ring(buffer, matrix, cam, look, hx, surfaceY + 0.08, hz, 0.45, markerColor, 0.05f);
        lineSegment(buffer, matrix, cam, look, new Vec3(hx - 1.5, surfaceY + 0.08, hz), new Vec3(hx + 1.5, surfaceY + 0.08, hz), 0.045f, markerColor);
        lineSegment(buffer, matrix, cam, look, new Vec3(hx, surfaceY + 0.08, hz - 1.5), new Vec3(hx, surfaceY + 0.08, hz + 1.5), 0.045f, markerColor);

        // Ground projection below the aircraft while descending / waiting for a landing decision
        if (descending && groundY != Integer.MIN_VALUE) {
            double gy = groundY + 0.06;
            double dx = drone.getX(), dz = drone.getZ();
            ring(buffer, matrix, cam, look, dx, gy, dz, 0.55, PATH_COLOR, 0.045f);
            lineSegment(buffer, matrix, cam, look, new Vec3(dx - 0.95, gy, dz), new Vec3(dx + 0.95, gy, dz), 0.035f, PATH_COLOR);
            lineSegment(buffer, matrix, cam, look, new Vec3(dx, gy, dz - 0.95), new Vec3(dx, gy, dz + 0.95), 0.035f, PATH_COLOR);
            // dashed vertical drop line from the aircraft to its ground projection
            double top = drone.getY() - 0.15;
            int dashes = 10;
            for (int i = 0; i < dashes; i += 2) {
                double a = gy + (top - gy) * (i / (double) dashes);
                double b = gy + (top - gy) * ((i + 1) / (double) dashes);
                lineSegment(buffer, matrix, cam, look, new Vec3(dx, a, dz), new Vec3(dx, b, dz), 0.025f, (PATH_COLOR & 0x00FFFFFF) | 0x99000000);
            }
        }

        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
    }

    /** Projected labels for the AR layer, drawn with the HUD. */
    public static void renderHud(GuiGraphics graphics, Font font, AbstractDroneEntity drone) {
        if (!hasPose || drone == null) return;
        AbstractDroneEntity.RthPhase phase = drone.getRthPhase();
        if (phase == AbstractDroneEntity.RthPhase.NONE) return;
        BlockPos home = drone.getHomePos() != null ? drone.getHomePos() : drone.blockPosition();
        double hx = home.getX() + 0.5, hz = home.getZ() + 0.5;
        float surfaceY = drone.getRthSurfaceY();
        if (surfaceY <= 0f) surfaceY = home.getY();
        float altitude = drone.getRthAltitude();
        AbstractDroneEntity.LandingProtection protection = drone.getLandingProtection();

        int markerColor = protection == AbstractDroneEntity.LandingProtection.NONE ? RadarPainter.GREEN
                : protection == AbstractDroneEntity.LandingProtection.WATER ? RadarPainter.RED : RadarPainter.YELLOW;
        double distance = Math.sqrt(drone.distanceToSqr(hx, surfaceY, hz));
        float[] landing = project(hx, surfaceY + 0.9, hz);
        if (landing != null) {
            label(graphics, font, landing[0], landing[1], "H  " + Component.translatable("hud.bigchickendrone.ar_landing",
                    String.format(java.util.Locale.ROOT, "%.0f", distance)).getString(), markerColor);
        }
        if (phase == AbstractDroneEntity.RthPhase.CRUISE || phase == AbstractDroneEntity.RthPhase.ASCEND) {
            float[] top = project(hx, altitude + 1.2, hz);
            if (top != null) {
                label(graphics, font, top[0], top[1], Component.translatable("hud.bigchickendrone.ar_altitude",
                        Math.round(altitude)).getString(), RadarPainter.WHITE);
            }
        }
        if (groundY != Integer.MIN_VALUE && (phase == AbstractDroneEntity.RthPhase.DESCEND
                || phase == AbstractDroneEntity.RthPhase.LANDING_HOLD)) {
            double agl = Math.max(0, drone.getY() - groundY);
            float[] ground = project(drone.getX(), groundY + 0.25, drone.getZ());
            if (ground != null) {
                label(graphics, font, ground[0], ground[1] + 10,
                        Component.translatable("hud.bigchickendrone.ar_ground", String.format(java.util.Locale.ROOT, "%.1f", agl)).getString(),
                        RadarPainter.GREEN);
            }
        }
        if (phase == AbstractDroneEntity.RthPhase.LANDED) {
            float[] self = project(drone.getX(), drone.getY() + 1.0, drone.getZ());
            if (self != null) label(graphics, font, self[0], self[1], Component.translatable("hud.bigchickendrone.mode_landed").getString(), RadarPainter.GREEN);
        }
    }

    private static float[] project(double wx, double wy, double wz) {
        Vector4f vector = new Vector4f((float) (wx - camX), (float) (wy - camY), (float) (wz - camZ), 1f);
        vector.mul(LAST_POSE);
        if (vector.w <= 0.05f) return null;
        float ndcX = vector.x / vector.w, ndcY = vector.y / vector.w;
        if (ndcX < -1.25f || ndcX > 1.25f || ndcY < -1.25f || ndcY > 1.25f) return null;
        Minecraft minecraft = Minecraft.getInstance();
        float width = minecraft.getWindow().getGuiScaledWidth();
        float height = minecraft.getWindow().getGuiScaledHeight();
        return new float[]{(ndcX * 0.5f + 0.5f) * width, (1f - (ndcY * 0.5f + 0.5f)) * height};
    }

    private static void label(GuiGraphics graphics, Font font, float x, float y, String text, int color) {
        int width = font.width(text);
        int left = Math.round(x - width / 2f);
        int top = Math.round(y - 4);
        graphics.fill(left - 3, top - 2, left + width + 3, top + 10, 0x99101519);
        graphics.drawString(font, text, left, top, color, false);
    }

    private static int groundBelow(Level level, double x, double y, double z) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(Mth.floor(x), 0, Mth.floor(z));
        int start = Mth.floor(y) - 1;
        int min = Math.max(level.getMinBuildHeight(), start - 96);
        for (int yy = start; yy >= min; yy--) {
            pos.setY(yy);
            var state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty()) return yy + 1;
            if (!state.getCollisionShape(level, pos).isEmpty() || state.blocksMotion()) return yy + 1;
        }
        return Integer.MIN_VALUE;
    }

    // ------------------------------------------------------------------ render helpers

    private static void ring(BufferBuilder buffer, Matrix4f matrix, Vec3 cam, Vec3 look,
                             double cx, double cy, double cz, double radius, int color, float width) {
        int segments = 36;
        for (int i = 0; i < segments; i++) {
            double a0 = Math.PI * 2 * i / segments, a1 = Math.PI * 2 * (i + 1) / segments;
            Vec3 p0 = new Vec3(cx + Math.cos(a0) * radius, cy, cz + Math.sin(a0) * radius);
            Vec3 p1 = new Vec3(cx + Math.cos(a1) * radius, cy, cz + Math.sin(a1) * radius);
            lineSegment(buffer, matrix, cam, look, p0, p1, width, color);
        }
    }

    private static void lineSegment(BufferBuilder buffer, Matrix4f matrix, Vec3 cam, Vec3 look,
                                    Vec3 a, Vec3 b, float width, int color) {
        Vec3 direction = b.subtract(a);
        if (direction.lengthSqr() < 1.0E-7) return;
        Vec3 perpendicular = direction.cross(look);
        if (perpendicular.lengthSqr() < 1.0E-7) return;
        perpendicular = perpendicular.normalize().scale(width);
        Vec3 a1 = a.add(perpendicular), a2 = a.subtract(perpendicular);
        Vec3 b1 = b.add(perpendicular), b2 = b.subtract(perpendicular);
        vertex(buffer, matrix, cam, a1, color);
        vertex(buffer, matrix, cam, a2, color);
        vertex(buffer, matrix, cam, b2, color);
        vertex(buffer, matrix, cam, b1, color);
    }

    private static void vertex(BufferBuilder buffer, Matrix4f matrix, Vec3 cam, Vec3 point, int color) {
        buffer.vertex(matrix, (float) (point.x - cam.x), (float) (point.y - cam.y), (float) (point.z - cam.z))
                .color((color >> 16) & 255, (color >> 8) & 255, color & 255, (color >>> 24))
                .endVertex();
    }
}
