/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

/** Lightweight DJI-style radar drawing with no image or mod dependencies. */
final class RadarPainter {
    static final int WHITE = 0xFFE8EEF2;
    static final int MUTED = 0xFF87969E;
    static final int GREEN = 0xFF6DE0C3;
    static final int YELLOW = 0xFFFFC85A;
    static final int RED = 0xFFFF6262;
    static final int PILOT = 0xFF5FD0FF;
    static final int PANEL = 0xD91C2227;

    static void draw(GuiGraphics graphics, DroneRadar.Snapshot radar, int centerX, int centerY, int radius) {
        graphics.fill(centerX - radius - 7, centerY - radius - 7,
                centerX + radius + 7, centerY + radius + 7, 0xD9101519);
        for (int ring = 1; ring <= 3; ring++) {
            circle(graphics, centerX, centerY, radius * ring / 3f, 0x80576164);
        }
        line(graphics, centerX - radius, centerY, centerX + radius, centerY, 0x484F5C64);
        line(graphics, centerX, centerY - radius, centerX, centerY + radius, 0x484F5C64);

        for (int i = 0; i < DroneRadar.SECTORS; i++) {
            float distance = radar.nearest(i);
            if (distance >= radar.range()) continue;
            double angle = i * Math.PI * 2 / DroneRadar.SECTORS;
            float end = (float) (radius * Math.min(distance, radar.range()) / radar.range());
            float x = centerX + (float) Math.sin(angle) * end;
            float y = centerY - (float) Math.cos(angle) * end;
            int color = distance <= 2 ? RED : distance <= Math.min(5, radar.range() * .35f) ? YELLOW : GREEN;
            line(graphics, centerX, centerY, x, y, (color & 0xFFFFFF) | 0x70000000);
            circle(graphics, Math.round(x), Math.round(y), 2.5f, color);
        }

        for (DroneRadar.Contact contact : radar.contacts()) {
            float x = centerX + contact.right() / radar.range() * radius;
            float y = centerY - contact.forward() / radar.range() * radius;
            int color = contact.player() ? 0xFF70BFFF : 0xFFFFB866;
            graphics.fill(Math.round(x) - 1, Math.round(y) - 1, Math.round(x) + 2, Math.round(y) + 2, color);
        }

        drawPilot(graphics, radar, centerX, centerY, radius);

        // Forward is always up, matching a head-up DJI radar.
        graphics.fill(centerX - 1, centerY - 7, centerX + 2, centerY + 5, WHITE);
        graphics.fill(centerX - 6, centerY - 2, centerX + 7, centerY + 1, WHITE);
        graphics.fill(centerX - 6, centerY - 2, centerX - 3, centerY + 4, WHITE);
        graphics.fill(centerX + 4, centerY - 2, centerX + 7, centerY + 4, WHITE);
        graphics.fill(centerX - 1, centerY - radius - 5, centerX + 2, centerY - radius + 1, WHITE);
    }

    /** Pilot marker inside the radar, or an arrow on the rim pointing toward the out-of-range pilot. */
    private static void drawPilot(GuiGraphics graphics, DroneRadar.Snapshot radar, int centerX, int centerY, int radius) {
        if (!radar.hasPilot()) return;
        if (radar.pilotInRange()) {
            float x = centerX + radar.pilotRight() / radar.range() * radius;
            float y = centerY - radar.pilotForward() / radar.range() * radius;
            circle(graphics, x, y, 4.2f, 0xCC000000);
            circle(graphics, x, y, 3.1f, PILOT);
            graphics.fill(Math.round(x) - 1, Math.round(y) - 1, Math.round(x) + 2, Math.round(y) + 2, WHITE);
            return;
        }
        // Out of range: clamp to the rim and draw an outward arrow in the pilot's direction.
        double angle = Math.atan2(radar.pilotRight(), radar.pilotForward());
        float dx = (float) Math.sin(angle), dy = (float) -Math.cos(angle);
        float px = -dy, py = dx;
        float tipX = centerX + dx * (radius + 1), tipY = centerY + dy * (radius + 1);
        float baseX = centerX + dx * (radius - 8), baseY = centerY + dy * (radius - 8);
        float leftX = baseX + px * 4.5f, leftY = baseY + py * 4.5f;
        float rightX = baseX - px * 4.5f, rightY = baseY - py * 4.5f;
        thickLine(graphics, tipX, tipY, leftX, leftY, PILOT, 1.8f);
        thickLine(graphics, tipX, tipY, rightX, rightY, PILOT, 1.8f);
        thickLine(graphics, leftX, leftY, rightX, rightY, PILOT, 1.6f);
        graphics.fill(Math.round(baseX) - 1, Math.round(baseY) - 1, Math.round(baseX) + 2, Math.round(baseY) + 2, WHITE);
    }

    static int warningColor(DroneRadar.Snapshot snapshot) {
        return snapshot.critical() ? RED : snapshot.warning() ? YELLOW : GREEN;
    }

    static void line(GuiGraphics graphics, float x1, float y1, float x2, float y2, int color) {
        thickLine(graphics, x1, y1, x2, y2, color, 1.0f);
    }

    static void thickLine(GuiGraphics graphics, float x1, float y1, float x2, float y2, int color, float width) {
        float dx = x2 - x1, dy = y2 - y1;
        float length = (float) Math.sqrt(dx * dx + dy * dy);
        if (length < .001) return;
        float px = -dy / length * .5f * width, py = dx / length * .5f * width;
        Matrix4f matrix = graphics.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder buffer = Tesselator.getInstance().getBuilder();
        buffer.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        vertex(buffer, matrix, x1 + px, y1 + py, color);
        vertex(buffer, matrix, x2 + px, y2 + py, color);
        vertex(buffer, matrix, x2 - px, y2 - py, color);
        vertex(buffer, matrix, x1 - px, y1 - py, color);
        BufferUploader.drawWithShader(buffer.end());
        RenderSystem.disableBlend();
    }

    static void circle(GuiGraphics graphics, float centerX, float centerY, float radius, int color) {
        int segments = radius < 5 ? 8 : 48;
        float previousX = centerX + radius, previousY = centerY;
        for (int i = 1; i <= segments; i++) {
            double angle = Math.PI * 2 * i / segments;
            float x = centerX + (float) Math.cos(angle) * radius;
            float y = centerY + (float) Math.sin(angle) * radius;
            line(graphics, previousX, previousY, x, y, color);
            previousX = x;
            previousY = y;
        }
    }

    private static void vertex(BufferBuilder buffer, Matrix4f matrix, float x, float y, int color) {
        buffer.vertex(matrix, x, y, 0).color((color >> 16) & 255, (color >> 8) & 255, color & 255,
                (color >>> 24)).endVertex();
    }

    private RadarPainter() { }
}
