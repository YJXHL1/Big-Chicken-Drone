/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.ui;

import com.yjxhl.bigchickendrone.ModNetwork;
import com.yjxhl.bigchickendrone.client.camera.CameraSettingsScreen;
import com.yjxhl.bigchickendrone.client.camera.DroneCamera;
import com.yjxhl.bigchickendrone.client.camera.MediaCapture;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** A non-pausing remote screen with live flight controls and situational radar. */
public final class RemoteControlScreen extends Screen {
    private record ButtonPlacement(Button button, int x, int y, int width) { }

    private final List<ButtonPlacement> buttons = new ArrayList<>();
    private AbstractDroneEntity drone;
    private UUID droneId;
    private int centerX;
    private int centerY;

    public RemoteControlScreen() { super(Component.translatable("screen.bigchickendrone.remote")); }

    @Override protected void init() {
        buttons.clear();
        centerX = width / 2;
        centerY = Math.max(103, (height - 240) / 2 + 103);
        refreshDrone();
        int left = centerX - 175;
        int top = centerY - 103;
        addButton(left + 175, top + 172, 75, "screen.bigchickendrone.camera_open", button -> {
            if (!DroneCamera.isActive()) DroneCamera.toggle();
            onClose();
        });
        addButton(left + 255, top + 172, 75, "screen.bigchickendrone.radar_expand", button -> FlightDisplay.toggleRadar());
        addButton(left + 175, top + 196, 75, "screen.bigchickendrone.photo", button -> {
            if (!DroneCamera.isActive()) DroneCamera.toggle();
            if (DroneCamera.isActive()) MediaCapture.takePhoto();
            onClose();
        });
        addButton(left + 255, top + 196, 75, "screen.bigchickendrone.record", button -> {
            if (!DroneCamera.isActive()) DroneCamera.toggle();
            if (DroneCamera.isActive()) MediaCapture.toggleRecording();
            onClose();
        });
        addButton(left + 12, top + 225, 102, "hud.bigchickendrone.return", button -> action(ModNetwork.ActionPacket.Action.RETURN_HOME));
        addButton(left + 119, top + 225, 102, "hud.bigchickendrone.hover", button -> action(ModNetwork.ActionPacket.Action.HOVER));
        addButton(left + 226, top + 225, 102, "camera.bigchickendrone.settings", button -> Minecraft.getInstance().setScreen(new CameraSettingsScreen()));
    }

    private void addButton(int x, int y, int width, String key, Button.OnPress action) {
        Button button = Button.builder(Component.translatable(key), action).bounds(x, y, width, 20).build();
        buttons.add(new ButtonPlacement(button, x, y, width));
        addRenderableWidget(button);
    }

    private double layoutScale() {
        return Math.min(1.0, Math.min((width - 20) / 366.0, (height - 20) / 265.0));
    }

    private double layoutOriginX(double scale) { return (width - 366 * scale) / 2 + 8 * scale; }
    private double layoutOriginY(double scale) { return (height - 265 * scale) / 2 + 8 * scale; }

    /** Buttons use screen-space hit boxes, so a scaled panel never breaks clicking. */
    private void positionButtons() {
        double scale = layoutScale();
        double originX = layoutOriginX(scale);
        double originY = layoutOriginY(scale);
        int left = centerX - 175;
        int top = centerY - 103;
        for (ButtonPlacement placement : buttons) {
            placement.button().setX((int) Math.round(originX + (placement.x() - left) * scale));
            placement.button().setY((int) Math.round(originY + (placement.y() - top) * scale));
            placement.button().setWidth(Math.max(1, (int) Math.round(placement.width() * scale)));
        }
    }

    private void refreshDrone() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) return;
        ItemStack stack = DroneRemoteControl.findHeldRemote(minecraft.player);
        droneId = DroneRemoteControl.getPairedDroneId(stack);
        drone = DroneCamera.isOperating() && DroneCamera.getDroneId() != null
                && DroneCamera.getDroneId().equals(droneId) ? DroneCamera.getDrone() : null;
        if (drone != null || droneId == null) return;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (entity.getUUID().equals(droneId) && entity instanceof AbstractDroneEntity found) {
                drone = found;
                return;
            }
        }
    }

    private void action(ModNetwork.ActionPacket.Action action) {
        if (droneId != null) ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(droneId, action));
        onClose();
    }

    @Override public void tick() {
        super.tick();
        if (Minecraft.getInstance().level != null && Minecraft.getInstance().player != null) refreshDrone();
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        int left = centerX - 175;
        int top = centerY - 103;
        double scale = layoutScale();
        double originX = layoutOriginX(scale);
        double originY = layoutOriginY(scale);
        graphics.pose().pushPose();
        graphics.pose().translate(originX - left * scale, originY - top * scale, 0);
        graphics.pose().scale((float) scale, (float) scale, 1);
        renderPanel(graphics, left, top);
        graphics.pose().popPose();
        positionButtons();
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderPanel(GuiGraphics graphics, int left, int top) {
        graphics.fill(left - 8, top - 8, left + 358, top + 255, 0xFF343B41);
        graphics.fill(left - 3, top - 3, left + 353, top + 250, 0xFF151B20);
        graphics.fill(left, top, left + 350, top + 247, 0xFF0C1115);
        graphics.drawCenteredString(font, title, centerX, top + 10, RadarPainter.WHITE);
        graphics.drawCenteredString(font, Component.translatable("screen.bigchickendrone.remote_hint"), centerX, top + 25, RadarPainter.MUTED);
        graphics.fill(left + 10, top + 38, left + 340, top + 162, 0xFF141B20);
        if (drone != null) {
            DroneRadar.Snapshot radar = DroneRadar.snapshot(drone);
            RadarPainter.draw(graphics, radar, left + 87, top + 101, 50);
            graphics.drawString(font, Component.translatable(drone.getType().getDescriptionId()), left + 160, top + 48, RadarPainter.WHITE, false);
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.telemetry_battery_damage",
                    drone.getBatteryLevel(), FlightDisplay.formatDuration(drone.getPredictedFlightSeconds()),
                    drone.getDamageLevel()), left + 160, top + 63, FlightDisplay.batteryColor(drone), false);
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.apas." + drone.getAvoidanceState()), left + 160, top + 78, RadarPainter.warningColor(radar), false);
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.radar_range", Math.round(radar.range())), left + 160, top + 93, RadarPainter.MUTED, false);
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.vertical", radar.up(), radar.down()), left + 160, top + 108, RadarPainter.WHITE, false);
            graphics.drawString(font, Component.translatable("hud.bigchickendrone.nearest", radar.hasObstacle()
                    ? String.format(Locale.ROOT, "%.1f m", radar.nearestDistance())
                    : Component.translatable("hud.bigchickendrone.clear").getString()), left + 160, top + 124, RadarPainter.warningColor(radar), false);
            graphics.drawCenteredString(font, Component.translatable("hud.bigchickendrone.radar_legend"), left + 87, top + 157, RadarPainter.MUTED);
        } else {
            graphics.drawCenteredString(font, Component.translatable("message.bigchickendrone.camera_unavailable"), centerX, top + 94, RadarPainter.YELLOW);
        }
    }

    @Override public boolean isPauseScreen() { return false; }
}
