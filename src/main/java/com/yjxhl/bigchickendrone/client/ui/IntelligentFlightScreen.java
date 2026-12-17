/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.ui;

import com.yjxhl.bigchickendrone.ModNetwork;
import com.yjxhl.bigchickendrone.client.camera.DroneCamera;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.entity.FlightAutomation;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.UUID;

/** DJI-style intelligent flight menu: ActiveTrack, POI orbit, waypoints, QuickShots and cruise control. */
public final class IntelligentFlightScreen extends Screen {
    @Nullable private UUID droneId;
    @Nullable private AbstractDroneEntity drone;

    public IntelligentFlightScreen() { super(Component.translatable("screen.bigchickendrone.intelligent")); }

    private record Entry(String key, int command) { }

    @Override
    protected void init() {
        refreshDrone();
        int colWidth = 88, gap = 4, total = colWidth * 4 + gap * 3;
        int startX = width / 2 - total / 2;
        int startY = Math.max(64, height / 2 - 78);
        Entry[] entries = {
                new Entry("auto.bigchickendrone.track_follow", ModNetwork.CMD_TRACK_FOLLOW),
                new Entry("auto.bigchickendrone.track_orbit", ModNetwork.CMD_TRACK_ORBIT),
                new Entry("auto.bigchickendrone.track_zoom_in", ModNetwork.CMD_TRACK_ZOOM_IN),
                new Entry("auto.bigchickendrone.track_zoom_out", ModNetwork.CMD_TRACK_ZOOM_OUT),
                new Entry("auto.bigchickendrone.poi_orbit", ModNetwork.CMD_POI_ORBIT),
                new Entry("screen.bigchickendrone.waypoint_add", ModNetwork.CMD_WAYPOINT_ADD),
                new Entry("screen.bigchickendrone.waypoint_start", ModNetwork.CMD_WAYPOINT_START),
                new Entry("screen.bigchickendrone.waypoint_clear", ModNetwork.CMD_WAYPOINT_CLEAR),
                new Entry("auto.bigchickendrone.quick_dronie", ModNetwork.CMD_QUICK_DRONIE),
                new Entry("auto.bigchickendrone.quick_pullback", ModNetwork.CMD_QUICK_PULLBACK),
                new Entry("auto.bigchickendrone.quick_orbit", ModNetwork.CMD_QUICK_ORBIT),
                new Entry("auto.bigchickendrone.quick_helix", ModNetwork.CMD_QUICK_HELIX),
                new Entry("screen.bigchickendrone.cruise_toggle", ModNetwork.CMD_CRUISE_TOGGLE),
                new Entry("screen.bigchickendrone.stop_auto", ModNetwork.CMD_STOP_AUTO),
        };
        for (int i = 0; i < entries.length; i++) {
            Entry entry = entries[i];
            int col = i % 4, row = i / 4;
            addRenderableWidget(Button.builder(Component.translatable(entry.key()), button -> press(entry.command()))
                    .bounds(startX + col * (colWidth + gap), startY + row * 24, colWidth, 20).build());
        }
        addRenderableWidget(Button.builder(Component.translatable("hud.bigchickendrone.return"),
                button -> { press(ModNetwork.CMD_STOP_AUTO); sendAction(ModNetwork.ActionPacket.Action.RETURN_HOME); })
                .bounds(startX, startY + 4 * 24 + 4, 132, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose())
                .bounds(startX + total - 132, startY + 4 * 24 + 4, 132, 20).build());
    }

    private void sendAction(ModNetwork.ActionPacket.Action action) {
        if (droneId != null) ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(droneId, action));
    }

    private void press(int command) {
        if (droneId == null) return;
        if (command == ModNetwork.CMD_POI_ORBIT) {
            Vec3 center = playerAimPoint();
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.CommandPacket(droneId, command, center.x, center.y, center.z));
            return;
        }
        ModNetwork.CHANNEL.sendToServer(new ModNetwork.CommandPacket(droneId, command));
    }

    /** POI centre = block the pilot is looking at (or the pilot's position when looking at nothing). */
    private Vec3 playerAimPoint() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return Vec3.ZERO;
        HitResult hit = minecraft.player.pick(96.0, 0.0f, false);
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            return blockHit.getLocation();
        }
        return minecraft.player.position().add(0, 1.0, 0);
    }

    private void refreshDrone() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) return;
        ItemStack stack = DroneRemoteControl.findHeldRemote(minecraft.player);
        droneId = DroneRemoteControl.getPairedDroneId(stack);
        drone = DroneCamera.isOperating() && DroneCamera.getDroneId() != null && DroneCamera.getDroneId().equals(droneId)
                ? DroneCamera.getDrone() : null;
        if (drone != null || droneId == null) return;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (entity.getUUID().equals(droneId) && entity instanceof AbstractDroneEntity found) {
                drone = found;
                return;
            }
        }
    }

    @Override
    public void tick() {
        super.tick();
        refreshDrone();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, 22, 0xFFFFFFFF);
        graphics.drawCenteredString(font, Component.translatable("screen.bigchickendrone.intelligent_hint"), width / 2, 38, 0xFFA9BCC5);
        int startY = Math.max(64, height / 2 - 78);
        if (drone != null) {
            AbstractDroneEntity.AutoMode auto = drone.getAutoMode();
            Component state = auto == AbstractDroneEntity.AutoMode.NONE
                    ? Component.translatable("screen.bigchickendrone.intelligent_idle")
                    : Component.translatable("hud.bigchickendrone.auto_active", Component.translatable(auto.translationKey()));
            graphics.drawCenteredString(font, state, width / 2, startY + 4 * 24 + 32, 0xFF5FD0FF);
            graphics.drawCenteredString(font, Component.translatable("screen.bigchickendrone.waypoint_count",
                    drone.getWaypointCount(), FlightAutomation.MAX_WAYPOINTS), width / 2, startY + 4 * 24 + 44, 0xFFA9BCC5);
            if (drone.isReturningHome()) {
                graphics.drawCenteredString(font, Component.translatable("message.bigchickendrone.rth_busy"), width / 2, startY + 4 * 24 + 56, 0xFFFFC85A);
            }
        } else {
            graphics.drawCenteredString(font, Component.translatable("message.bigchickendrone.camera_unavailable"), width / 2, startY + 4 * 24 + 32, 0xFFFFC85A);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public boolean isPauseScreen() { return false; }
}
