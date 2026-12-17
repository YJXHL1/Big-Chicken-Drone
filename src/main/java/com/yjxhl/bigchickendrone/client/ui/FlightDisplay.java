/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.ui;

import com.yjxhl.bigchickendrone.client.camera.CameraSettings;
import com.yjxhl.bigchickendrone.client.camera.CameraSpecs;
import com.yjxhl.bigchickendrone.client.camera.DroneCamera;
import com.yjxhl.bigchickendrone.client.camera.MediaCapture;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.entity.RadioLink;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

import java.util.Locale;
import java.util.Random;
import java.util.UUID;

/** The live, DJI-inspired flight interface. All telemetry comes from the server-synced entity. */
public final class FlightDisplay {
    private static boolean radarExpanded;
    private static float lastX, lastY, lastZ;
    private static long lastSample;
    private static float horizontalSpeed, verticalSpeed;
    private static int lastDrone;

    public static boolean radarExpanded() { return radarExpanded; }
    public static void toggleRadar() { radarExpanded = !radarExpanded; }

    public static AbstractDroneEntity findDrone(UUID id) {
        if (id == null || Minecraft.getInstance().level == null) return null;
        for (Entity entity : Minecraft.getInstance().level.entitiesForRendering()) {
            if (entity.getUUID().equals(id) && entity instanceof AbstractDroneEntity drone) return drone;
        }
        return null;
    }

    public static void render(GuiGraphics graphics, AbstractDroneEntity drone, boolean full) {
        if (drone == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        DroneRadar.Snapshot radar = DroneRadar.snapshot(drone);
        updateMotion(drone);
        int alert = RadarPainter.warningColor(radar);
        if (drone.getBatteryLevel() <= 15 || drone.getDamageLevel() >= 80 || drone.isFalling() || drone.isCrashed()) alert = RadarPainter.RED;
        if (full && minecraft.screen instanceof RemoteControlScreen) return;

        boolean linkLost = drone.isVideoLinkLost();
        if (full && linkLost) drawNoVideoOverlay(graphics, font, drone, width, height);

        // The top-right radio + battery column is 172 px wide. Everything else on the top band
        // must stay to the left of it so narrow / ultra-wide phone screens never overlap.
        boolean rightPanels = HudLayout.hasRightPanels(width);
        int topBandRight = HudLayout.topBandRight(width, rightPanels);

        // ---- top-left status strip: flight mode / APAS / battery ----
        Component mode = modeLabel(drone);
        int apasState = drone.getAvoidanceState();
        Component apasText = drone.getApasMode() == AbstractDroneEntity.ApasMode.OFF
                ? Component.translatable("hud.bigchickendrone.apas.off")
                : Component.translatable("hud.bigchickendrone.apas." + apasState);
        int batteryColor = batteryColor(drone);
        Component batteryStrip = Component.translatable("hud.bigchickendrone.battery_strip",
                drone.getBatteryLevel(), formatDuration(drone.getPredictedFlightSeconds()));
        int modeX = 14;
        int apasX = modeX + font.width(mode) + 8;
        int contentRight = apasX + font.width(apasText);
        // Only show the strip battery when it fits before the right column; the battery card
        // still shows percentage, endurance and tier.
        boolean showStripBattery = HudLayout.showStripBattery(contentRight, font.width(batteryStrip), topBandRight);
        int stripRight = HudLayout.stripRight(contentRight, font.width(batteryStrip), showStripBattery, topBandRight);
        graphics.fill(5, 5, stripRight, 25, RadarPainter.PANEL);
        graphics.fill(6, 6, 9, 24, alert);
        text(graphics, font, mode, modeX, 11, RadarPainter.WHITE);
        text(graphics, font, apasText, apasX, 11,
                drone.getApasMode() == AbstractDroneEntity.ApasMode.OFF ? RadarPainter.MUTED : alert);
        if (showStripBattery) {
            text(graphics, font, batteryStrip, stripRight - 6 - font.width(batteryStrip), 11, batteryColor);
        }

        // ---- top-right radio link + DJI-style battery forecast (FPV) ----
        if (rightPanels) {
            drawLinkPanel(graphics, font, drone, width);
            drawBatteryPanel(graphics, font, drone, width);
        }

        // ---- radar (bottom-left) ----
        int radius = height <= 300 ? 34 : full && radarExpanded ? 65 : full ? 48 : 40;
        int radarX = 15 + radius;
        int radarY = full ? height - radius - 24 : height - 15 - radius;
        if (full && radarExpanded && height > 300) radarY = 30 + radius;
        RadarPainter.draw(graphics, radar, radarX, radarY, radius);
        String nearest = radar.hasObstacle() ? String.format(Locale.ROOT, "%.1f m", radar.nearestDistance())
                : Component.translatable("hud.bigchickendrone.clear").getString();
        if (height <= 300) {
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.radar_range", Math.round(radar.range())),
                    radarX - radius, radarY + radius - 17, RadarPainter.WHITE, false);
            graphics.drawString(font, Component.literal(nearest), radarX - radius, radarY + radius - 6, alert, false);
        } else {
            centered(graphics, font, Component.translatable("hud.bigchickendrone.radar_range", Math.round(radar.range())),
                    radarX, radarY + radius + 10, RadarPainter.WHITE);
            centered(graphics, font, Component.literal(nearest), radarX, radarY + radius + 21, alert);
        }

        if (full) {
            int rightBound = HudLayout.freeRightBound(width, rightPanels);
            boolean radarAtTop = radarExpanded && height > HudLayout.COMPACT_MAX_HEIGHT;
            int leftKeep = radarAtTop ? 6 : radarX + radius + 8;
            HudLayout.Telemetry telemetry = HudLayout.bottomTelemetry(width, height, leftKeep);
            HudLayout.Rect cameraCard = HudLayout.cameraCard(width, height, telemetry.panel());
            renderTelemetry(graphics, font, drone, radar, width, telemetry, rightBound);
            renderCameraControls(graphics, font, drone, width, height, cameraCard);
            if (width >= 640) centered(graphics, font, Component.translatable("hud.bigchickendrone.compass", Math.round(DroneCamera.yaw())),
                    width / 2, 12, RadarPainter.WHITE);
            graphics.fill(width / 2 - 1, 23, width / 2 + 2, 29, width >= 640 ? RadarPainter.WHITE : 0);
            if (!linkLost) ArOverlay.renderHud(graphics, font, drone);
            if (linkLost) drawNoVideoMessage(graphics, font, drone, width, height);
        } else {
            int x = radarX + radius + 12;
            int y = radarY - radius + 4;
            text(graphics, font, Component.translatable("hud.bigchickendrone.telemetry_battery_damage",
                    drone.getBatteryLevel(), formatDuration(drone.getPredictedFlightSeconds()), drone.getDamageLevel()), x, y, batteryColor(drone));
            text(graphics, font, Component.translatable("hud.bigchickendrone.vertical", radar.up(), radar.down()), x, y + 13, RadarPainter.MUTED);
            text(graphics, font, Component.translatable("hud.bigchickendrone.speed", horizontalSpeed, verticalSpeed), x, y + 26, RadarPainter.WHITE);
            int linkColor = linkLost ? RadarPainter.RED : drone.isLinkWeak() ? RadarPainter.YELLOW : RadarPainter.GREEN;
            text(graphics, font, Component.translatable("hud.bigchickendrone.link_compact", bandLabel(drone.getLinkBand()), drone.getLinkSignal()), x, y + 39, linkColor);
            text(graphics, font, Component.translatable("hud.bigchickendrone.open_controller"), x, y + 54, RadarPainter.GREEN);
            text(graphics, font, Component.translatable("hud.bigchickendrone.radar_key"), x, y + 65, RadarPainter.MUTED);
        }
    }

    /** Formats seconds the way DJI shows predicted endurance, e.g. 32'00\". */
    public static String formatDuration(int seconds) {
        int safe = Math.max(0, seconds);
        return String.format(Locale.ROOT, "%d'%02d\"", safe / 60, safe % 60);
    }

    public static int batteryColor(AbstractDroneEntity drone) {
        return switch (drone.getBatteryTier()) {
            case GREEN -> RadarPainter.GREEN;
            case YELLOW -> RadarPainter.YELLOW;
            case RED -> RadarPainter.RED;
        };
    }

    /**
     * DJI-style battery widget: ring with current percentage plus the predicted remaining endurance,
     * coloured green (ample), yellow (only enough to return home) or red (only enough to land).
     */
    private static void drawBatteryPanel(GuiGraphics graphics, Font font, AbstractDroneEntity drone, int width) {
        if (width < 360) return;
        int panelWidth = 172, panelHeight = 42;
        int x = width - panelWidth - 6, y = 42;
        int tierColor = batteryColor(drone);
        graphics.fill(x, y, x + panelWidth, y + panelHeight, RadarPainter.PANEL);
        int cx = x + 24, cy = y + panelHeight / 2;
        drawRing(graphics, cx, cy, 12f, tierColor);
        graphics.drawCenteredString(font, String.valueOf(drone.getBatteryLevel()), cx, cy - 4, RadarPainter.WHITE);
        String time = formatDuration(drone.getPredictedFlightSeconds());
        graphics.pose().pushPose();
        graphics.pose().translate(x + 44, y + 6, 0);
        graphics.pose().scale(1.5f, 1.5f, 1f);
        graphics.drawString(font, time, 0, 0, tierColor, false);
        graphics.pose().popPose();
        graphics.drawString(font, Component.translatable(drone.getBatteryTier().translationKey()), x + 44, y + 25, tierColor, false);
    }

    private static void drawRing(GuiGraphics graphics, float cx, float cy, float radius, int color) {
        int segments = 40;
        float prevX = cx + radius, prevY = cy;
        for (int i = 1; i <= segments; i++) {
            double angle = Math.PI * 2 * i / segments;
            float px = cx + (float) Math.cos(angle) * radius;
            float py = cy + (float) Math.sin(angle) * radius;
            RadarPainter.thickLine(graphics, prevX, prevY, px, py, color, 2.0f);
            prevX = px;
            prevY = py;
        }
    }

    private static Component modeLabel(AbstractDroneEntity drone) {
        if (drone.isFalling()) return Component.translatable("hud.bigchickendrone.mode_falling");
        if (drone.isCrashed()) return Component.translatable("hud.bigchickendrone.mode_crashed");
        AbstractDroneEntity.RthPhase phase = drone.getRthPhase();
        if (phase == AbstractDroneEntity.RthPhase.LANDED) return Component.translatable("hud.bigchickendrone.mode_landed");
        if (drone.isReturningHome()) {
            return Component.translatable(drone.getRthReason() == AbstractDroneEntity.RthReason.LANDING
                    ? "hud.bigchickendrone.mode_landing" : "hud.bigchickendrone.mode_rth");
        }
        AbstractDroneEntity.AutoMode auto = drone.getAutoMode();
        if (auto != AbstractDroneEntity.AutoMode.NONE) return Component.translatable(auto.translationKey());
        return Component.translatable(drone.getFlightMode().translationKey());
    }

    private static String bandLabel(int band) {
        return Component.translatable(band == RadioLink.BAND_24 ? "hud.bigchickendrone.band_24" : "hud.bigchickendrone.band_58").getString();
    }

    private static void drawLinkPanel(GuiGraphics graphics, Font font, AbstractDroneEntity drone, int width) {
        if (width < 360) return;
        int panelWidth = 172;
        int x = width - panelWidth - 6, y = 6;
        int color = drone.isVideoLinkLost() ? RadarPainter.RED : drone.isLinkWeak() ? RadarPainter.YELLOW : RadarPainter.GREEN;
        graphics.fill(x, y, x + panelWidth, y + 32, RadarPainter.PANEL);
        int litBars = drone.isVideoLinkLost() ? 0 : Math.max(1, (int) Math.ceil(drone.getLinkSignal() / 25.0));
        for (int i = 0; i < 4; i++) {
            int barHeight = 3 + i * 2;
            int bx = x + 8 + i * 5;
            int by = y + 22 - barHeight;
            graphics.fill(bx, by, bx + 3, y + 22, i < litBars ? color : 0xFF3A464D);
            if (i >= litBars) graphics.fill(bx, by, bx + 3, y + 22, 0x00000000);
        }
        Component line1 = Component.translatable("hud.bigchickendrone.link_line", bandLabel(drone.getLinkBand()), drone.getLinkSignal());
        text(graphics, font, line1, x + 32, y + 5, color);
        int flags = drone.getLinkFlags();
        Component line2;
        int color2;
        if ((flags & RadioLink.FLAG_HOPPING) != 0) {
            line2 = Component.translatable("hud.bigchickendrone.antijam");
            color2 = RadarPainter.PILOT;
        } else if ((flags & RadioLink.FLAG_SWITCHING) != 0) {
            line2 = Component.translatable("hud.bigchickendrone.band_switch");
            color2 = RadarPainter.YELLOW;
        } else {
            line2 = Component.translatable("hud.bigchickendrone.interference", drone.getLinkInterference());
            color2 = drone.getLinkInterference() >= 45 ? RadarPainter.YELLOW : RadarPainter.MUTED;
        }
        text(graphics, font, line2, x + 32, y + 18, color2);
    }

    /** Black-and-white "no video" state overlay: grayscale static noise; the world itself is desaturated by a post effect. */
    private static void drawNoVideoOverlay(GuiGraphics graphics, Font font, AbstractDroneEntity drone, int width, int height) {
        graphics.fill(0, 0, width, height, 0x30000000);
        Random random = new Random(System.nanoTime() / 1_000_000L);
        for (int i = 0; i < 44; i++) {
            int y = random.nextInt(height);
            int x = random.nextInt(width);
            int w = 24 + random.nextInt(120);
            int gray = 90 + random.nextInt(130);
            int color = (0x55 << 24) | (gray << 16) | (gray << 8) | gray;
            graphics.fill(x, y, Math.min(width, x + w), y + 1, color);
        }
        for (int y = 0; y < height; y += 6) {
            graphics.fill(0, y, width, y + 1, 0x18000000);
        }
    }

    private static void drawNoVideoMessage(GuiGraphics graphics, Font font, AbstractDroneEntity drone, int width, int height) {
        int boxW = 260;
        int left = width / 2 - boxW / 2, top = height <= HudLayout.COMPACT_MAX_HEIGHT
                ? 100 : Math.max(56, height / 2 - 40);
        graphics.fill(left, top, left + boxW, top + 48, 0xCC101519);
        centered(graphics, font, Component.translatable("hud.bigchickendrone.no_video_title"), width / 2, top + 8, RadarPainter.WHITE);
        String subKey = drone.isReturningHome() ? "hud.bigchickendrone.no_video_rth" : "hud.bigchickendrone.no_video_wait";
        centered(graphics, font, Component.translatable(subKey), width / 2, top + 22, RadarPainter.RED);
        centered(graphics, font, Component.translatable("hud.bigchickendrone.link_line",
                bandLabel(drone.getLinkBand()), drone.getLinkSignal()), width / 2, top + 34, RadarPainter.MUTED);
    }

    private static void renderTelemetry(GuiGraphics graphics, Font font, AbstractDroneEntity drone,
                                        DroneRadar.Snapshot radar, int width,
                                        HudLayout.Telemetry layout, int rightBound) {
        Minecraft minecraft = Minecraft.getInstance();
        double horizontal = minecraft.player == null ? 0 : Math.sqrt(drone.distanceToSqr(minecraft.player));
        // The parameter bar is always docked to the very bottom of the screen; HudLayout
        // squeezes it between the bottom-left radar and the bottom-right camera card.
        int y = layout.y();
        int firstX = layout.firstX();
        int spacing = layout.spacing();
        graphics.fill(layout.panel().left(), layout.panel().top(), layout.panel().right(), layout.panel().bottom(),
                RadarPainter.PANEL);
        if (!layout.twoRows()) {
            telemetry(graphics, font, "H", drone.getY(), "m", firstX, y);
            telemetry(graphics, font, "D", horizontal, "m", firstX + spacing, y);
            telemetry(graphics, font, "H.S", horizontalSpeed, "m/s", firstX + spacing * 2, y);
            telemetry(graphics, font, "V.S", verticalSpeed, "m/s", firstX + spacing * 3, y);
        } else {
            int rowGap = HudLayout.TELEMETRY_TWO_ROW_GAP;
            telemetry(graphics, font, "H", drone.getY(), "m", firstX, y);
            telemetry(graphics, font, "D", horizontal, "m", firstX + spacing, y);
            telemetry(graphics, font, "H.S", horizontalSpeed, "m/s", firstX, y + rowGap);
            telemetry(graphics, font, "V.S", verticalSpeed, "m/s", firstX + spacing, y + rowGap);
        }

        int color = RadarPainter.warningColor(radar);
        Component message;
        AbstractDroneEntity.RthPhase phase = drone.getRthPhase();
        AbstractDroneEntity.LandingProtection protection = drone.getLandingProtection();
        if (drone.isFalling()) {
            message = Component.translatable("hud.bigchickendrone.falling");
            color = RadarPainter.RED;
        } else if (drone.isCrashed()) {
            message = Component.translatable("hud.bigchickendrone.crashed");
            color = RadarPainter.RED;
        } else if (drone.isReturningHome() && protection != AbstractDroneEntity.LandingProtection.NONE) {
            if (drone.getRthReason() == AbstractDroneEntity.RthReason.LANDING) {
                message = Component.translatable("message.bigchickendrone.landing_obstructed");
                color = RadarPainter.RED;
            } else {
                message = Component.translatable(protection == AbstractDroneEntity.LandingProtection.WATER
                        ? "message.bigchickendrone.landing_hold_water" : "message.bigchickendrone.landing_hold_uneven");
                color = protection == AbstractDroneEntity.LandingProtection.WATER ? RadarPainter.RED : RadarPainter.YELLOW;
            }
        } else if (drone.isReturningHome() && drone.getRthReason() == AbstractDroneEntity.RthReason.LANDING) {
            message = Component.translatable("hud.bigchickendrone.mode_landing");
            color = RadarPainter.PILOT;
        } else if (drone.isReturningHome()) {
            message = Component.translatable("hud.bigchickendrone.rth_status",
                    Component.translatable(drone.getRthReason().translationKey()),
                    Component.translatable("hud.bigchickendrone.rthphase." + phase.name().toLowerCase(Locale.ROOT)));
            color = RadarPainter.PILOT;
        } else if (phase == AbstractDroneEntity.RthPhase.LANDED) {
            message = Component.translatable("hud.bigchickendrone.mode_landed");
            color = RadarPainter.GREEN;
        } else if (drone.getAutoMode() != AbstractDroneEntity.AutoMode.NONE) {
            AbstractDroneEntity.AutoMode auto = drone.getAutoMode();
            if (auto == AbstractDroneEntity.AutoMode.WAYPOINT_MISSION) {
                message = Component.translatable("hud.bigchickendrone.auto_waypoint_progress",
                        Math.min(drone.getAutoProgress(), drone.getWaypointCount()), drone.getWaypointCount());
            } else if (auto.isQuickShot() || auto == AbstractDroneEntity.AutoMode.CRUISE) {
                message = Component.translatable(auto.translationKey());
            } else {
                message = Component.translatable("hud.bigchickendrone.auto_active", Component.translatable(auto.translationKey()));
            }
            color = RadarPainter.PILOT;
        } else if (drone.getBatteryLevel() <= 15) {
            message = Component.translatable("hud.bigchickendrone.low_battery");
        } else if (drone.isVideoLinkLost()) {
            message = Component.translatable("hud.bigchickendrone.link_lost");
            color = RadarPainter.RED;
        } else if (radar.critical()) {
            message = Component.translatable("hud.bigchickendrone.obstacle_close",
                    String.format(Locale.ROOT, "%.1f", radar.nearestDistance()),
                    String.format(Locale.ROOT, "%.1f", radar.up()),
                    String.format(Locale.ROOT, "%.1f", radar.down()));
        } else if (radar.warning()) {
            message = Component.translatable("hud.bigchickendrone.obstacle_near",
                    String.format(Locale.ROOT, "%.1f", radar.nearestDistance()));
        } else if (drone.isLinkWeak()) {
            message = Component.translatable("hud.bigchickendrone.link_weak");
            color = RadarPainter.YELLOW;
        } else {
            message = Component.translatable("hud.bigchickendrone.sensors_normal");
        }
        // Warning / status banner: keep it clear of the top-right column by sliding it left
        // when needed instead of letting it run underneath the link panel.
        HudLayout.Rect banner = HudLayout.banner(width, rightBound);
        graphics.fill(banner.left(), banner.top(), banner.right(), banner.bottom(), RadarPainter.PANEL);
        centered(graphics, font, message, (banner.left() + banner.right()) / 2, 36, color);
    }

    private static void telemetry(GuiGraphics graphics, Font font, String label, double value, String unit, int x, int y) {
        graphics.drawString(font, label, x, y, RadarPainter.MUTED, false);
        graphics.drawString(font, String.format(Locale.ROOT, "%.1f", value), x, y + 12, RadarPainter.WHITE, false);
        graphics.drawString(font, unit, x, y + 24, RadarPainter.MUTED, false);
    }

    private static void renderCameraControls(GuiGraphics graphics, Font font, AbstractDroneEntity drone, int width, int height,
                                             HudLayout.Rect card) {
        CameraSpecs specs = CameraSpecs.forSeries(drone.getSeries());
        int x = card.left() + 7, y = card.bottom() - HudLayout.CAMERA_CARD_TEXT_OFFSET;
        graphics.fill(x - 7, y - 8, card.right(), card.bottom(), RadarPainter.PANEL);
        int mode = MediaCapture.isRecording() ? RadarPainter.RED : RadarPainter.WHITE;
        graphics.fill(x, y + 2, x + 14, y + 16, mode);
        graphics.fill(x + 3, y, x + 11, y + 2, mode);
        String capture = MediaCapture.isRecording() ? String.format(Locale.ROOT, "REC %d", MediaCapture.frameCount())
                : (CameraSettings.captureQuality == CameraSettings.CaptureQuality.NATIVE
                ? specs.resolutionName() : CameraSettings.captureQuality.label) + " " + CameraSettings.fps(specs);
        graphics.drawString(font, capture, x + 22, y + 4, mode, false);
        graphics.drawString(font, String.format(Locale.ROOT, "%.0f mm  %.1fx  %s", DroneCamera.focalLength(drone),
                CameraSettings.zoom, CameraSettings.captureQuality.label), x, y + 27, RadarPainter.WHITE, false);
        if (height <= 300) {
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.camera_help_compact_1"), x, y + 37, RadarPainter.MUTED, false);
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.camera_help_compact_2"), x, y + 49, RadarPainter.MUTED, false);
            graphics.drawString(font, "N / Tab / X", x, y + 61, RadarPainter.GREEN, false);
        } else {
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.camera_help"), x, y + 42, RadarPainter.MUTED, false);
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.controller_key"), x, y + 53, RadarPainter.GREEN, false);
        }
    }

    private static void updateMotion(AbstractDroneEntity drone) {
        long now = System.nanoTime();
        int hash = System.identityHashCode(drone);
        if (lastDrone != hash || lastSample == 0) {
            lastDrone = hash;
            lastSample = now;
            lastX = (float) drone.getX(); lastY = (float) drone.getY(); lastZ = (float) drone.getZ();
            return;
        }
        double seconds = (now - lastSample) / 1_000_000_000.0;
        if (seconds >= .25) {
            float targetHorizontal = (float) (Math.hypot(drone.getX() - lastX, drone.getZ() - lastZ) / seconds);
            float targetVertical = (float) ((drone.getY() - lastY) / seconds);
            horizontalSpeed += (targetHorizontal - horizontalSpeed) * .45f;
            verticalSpeed += (targetVertical - verticalSpeed) * .45f;
            lastX = (float) drone.getX(); lastY = (float) drone.getY(); lastZ = (float) drone.getZ();
            lastSample = now;
        }
    }

    private static void text(GuiGraphics graphics, Font font, Component component, int x, int y, int color) {
        graphics.drawString(font, component, x, y, color, false);
    }
    private static void centered(GuiGraphics graphics, Font font, Component component, int x, int y, int color) {
        graphics.drawCenteredString(font, component, x, y, color);
    }

    private FlightDisplay() { }
}
