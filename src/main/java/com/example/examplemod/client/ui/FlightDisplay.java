package com.example.examplemod.client.ui;

import com.example.examplemod.client.ClientEventHandler;
import com.example.examplemod.client.camera.CameraSettings;
import com.example.examplemod.client.camera.CameraSettingsScreen;
import com.example.examplemod.client.camera.CameraSpecs;
import com.example.examplemod.client.camera.DroneCamera;
import com.example.examplemod.client.camera.MediaCapture;
import com.example.examplemod.entity.AbstractDroneEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;

import java.util.Locale;
import java.util.UUID;

/** The live, DJI-inspired flight interface. All telemetry comes from the entity. */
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
        if (drone.getBatteryLevel() <= 15 || drone.getDamageLevel() >= 80) alert = RadarPainter.RED;
        if (full && minecraft.screen instanceof RemoteControlScreen) return;

        graphics.fill(5, 5, Math.min(width - 5, 263), 25, RadarPainter.PANEL);
        graphics.fill(6, 6, 9, 24, alert);
        text(graphics, font, Component.translatable(drone.isReturningHome() ? "hud.bigchickendrone.mode_rth"
                : drone.getDeltaMovement().horizontalDistanceSqr() > .001 ? "hud.bigchickendrone.mode_n" : "hud.bigchickendrone.mode_hover"), 14, 11, RadarPainter.WHITE);
        text(graphics, font, Component.translatable("hud.bigchickendrone.apas." + drone.getAvoidanceState()), 66, 11, alert);
        int batteryColor = drone.getBatteryLevel() <= 15 ? RadarPainter.RED : RadarPainter.WHITE;
        text(graphics, font, Component.translatable("hud.bigchickendrone.battery_short", drone.getBatteryLevel()), 194, 11, batteryColor);
        if (full && minecraft.player != null && width >= 500) {
            double range = drone.getLinkRange();
            double distance = Math.sqrt(drone.horizontalDistanceToSqr(minecraft.player));
            int signal = (int) Math.round(net.minecraft.util.Mth.clamp(1 - distance / Math.max(1, range), 0, 1) * 100);
            int linkColor = signal <= 15 ? RadarPainter.RED : signal <= 35 ? RadarPainter.YELLOW : RadarPainter.GREEN;
            text(graphics, font, Component.translatable("hud.bigchickendrone.link_signal", signal), 280, 11, linkColor);
            if (width >= 640) text(graphics, font, Component.translatable("hud.bigchickendrone.link_range", Math.round(range)), 350, 11, RadarPainter.MUTED);
        }
        graphics.fill(222, 12, 258, 18, 0xFF7D898E);
        graphics.fill(223, 13, 223 + Math.round(drone.getBatteryLevel() * .34f), 17, batteryColor);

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
            renderTelemetry(graphics, font, drone, radar, width, height);
            renderCameraControls(graphics, font, drone, width, height);
            if (width >= 640) centered(graphics, font, Component.translatable("hud.bigchickendrone.compass", Math.round(DroneCamera.yaw())),
                    width / 2, 12, RadarPainter.WHITE);
            graphics.fill(width / 2 - 1, 23, width / 2 + 2, 29, width >= 640 ? RadarPainter.WHITE : 0);
        } else {
            int x = radarX + radius + 12;
            int y = radarY - radius + 4;
            text(graphics, font, Component.translatable("hud.bigchickendrone.telemetry", drone.getBatteryLevel(), drone.getDamageLevel()), x, y, RadarPainter.WHITE);
            text(graphics, font, Component.translatable("hud.bigchickendrone.vertical", radar.up(), radar.down()), x, y + 13, RadarPainter.MUTED);
            text(graphics, font, Component.translatable("hud.bigchickendrone.speed", horizontalSpeed, verticalSpeed), x, y + 26, RadarPainter.WHITE);
            text(graphics, font, Component.translatable("hud.bigchickendrone.open_controller"), x, y + 42, RadarPainter.GREEN);
            text(graphics, font, Component.translatable("hud.bigchickendrone.radar_key"), x, y + 53, RadarPainter.MUTED);
        }
    }

    private static void renderTelemetry(GuiGraphics graphics, Font font, AbstractDroneEntity drone,
                                        DroneRadar.Snapshot radar, int width, int height) {
        Minecraft minecraft = Minecraft.getInstance();
        double horizontal = minecraft.player == null ? 0 : Math.sqrt(drone.distanceToSqr(minecraft.player));
        int y = height <= 300 ? 61 : height - 66;
        graphics.fill(width / 2 - 120, y - 9, width / 2 + 155, y + 34, RadarPainter.PANEL);
        telemetry(graphics, font, "H", drone.getY(), "m", width / 2 - 109, y);
        telemetry(graphics, font, "D", horizontal, "m", width / 2 - 38, y);
        telemetry(graphics, font, "H.S", horizontalSpeed, "m/s", width / 2 + 33, y);
        telemetry(graphics, font, "V.S", verticalSpeed, "m/s", width / 2 + 104, y);
        int color = RadarPainter.warningColor(radar);
        String message;
        if (drone.getBatteryLevel() <= 15) message = "hud.bigchickendrone.low_battery";
        else if (radar.critical()) message = "hud.bigchickendrone.obstacle_close";
        else if (radar.warning()) message = "hud.bigchickendrone.obstacle_near";
        else message = "hud.bigchickendrone.sensors_normal";
        graphics.fill(width / 2 - 120, 32, width / 2 + 120, 48, RadarPainter.PANEL);
        centered(graphics, font, Component.translatable(message, String.format(Locale.ROOT, "%.1f", radar.nearestDistance()),
                String.format(Locale.ROOT, "%.1f", radar.up()), String.format(Locale.ROOT, "%.1f", radar.down())), width / 2, 36, color);
    }

    private static void telemetry(GuiGraphics graphics, Font font, String label, double value, String unit, int x, int y) {
        graphics.drawString(font, label, x, y, RadarPainter.MUTED, false);
        graphics.drawString(font, String.format(Locale.ROOT, "%.1f", value), x, y + 12, RadarPainter.WHITE, false);
        graphics.drawString(font, unit, x, y + 24, RadarPainter.MUTED, false);
    }

    private static void renderCameraControls(GuiGraphics graphics, Font font, AbstractDroneEntity drone, int width, int height) {
        CameraSpecs specs = CameraSpecs.forSeries(drone.getSeries());
        int x = width - 158, y = height - 78;
        graphics.fill(x - 7, y - 8, width - 6, height - 8, RadarPainter.PANEL);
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
            graphics.drawString(font, "N / Tab", x, y + 61, RadarPainter.GREEN, false);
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
