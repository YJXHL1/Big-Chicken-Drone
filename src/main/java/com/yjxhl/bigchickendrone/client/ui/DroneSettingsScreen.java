/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.ui;

import com.yjxhl.bigchickendrone.ModNetwork;
import com.yjxhl.bigchickendrone.client.camera.DroneCamera;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.UUID;

/** In-game flight safety settings: APAS mode (off / brake / bypass) and flight mode (Cine / Normal / Sport). */
public final class DroneSettingsScreen extends Screen {
    @Nullable private UUID droneId;
    @Nullable private AbstractDroneEntity drone;

    public DroneSettingsScreen() { super(Component.translatable("screen.bigchickendrone.drone_settings")); }

    @Override
    protected void init() {
        refreshDrone();
        int x = width / 2 - 120;
        int y = 70;
        AbstractDroneEntity.ApasMode initialApas = drone != null ? drone.getApasMode() : AbstractDroneEntity.ApasMode.BYPASS;
        addRenderableWidget(CycleButton.builder((AbstractDroneEntity.ApasMode mode) -> Component.translatable(mode.translationKey()))
                .withValues(AbstractDroneEntity.ApasMode.OFF, AbstractDroneEntity.ApasMode.BRAKE, AbstractDroneEntity.ApasMode.BYPASS)
                .withInitialValue(initialApas)
                .create(x, y, 240, 20, Component.translatable("screen.bigchickendrone.apas_mode"), (button, value) -> send(ModNetwork.CMD_SET_APAS, value.ordinal())));

        AbstractDroneEntity.FlightMode initialFlight = drone != null ? drone.getFlightMode() : AbstractDroneEntity.FlightMode.NORMAL;
        addRenderableWidget(CycleButton.builder((AbstractDroneEntity.FlightMode mode) -> Component.translatable(mode.translationKey()))
                .withValues(AbstractDroneEntity.FlightMode.values())
                .withInitialValue(initialFlight)
                .create(x, y + 28, 240, 20, Component.translatable("screen.bigchickendrone.flight_mode"), (button, value) -> send(ModNetwork.CMD_SET_FLIGHT_MODE, value.ordinal())));

        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose()).bounds(x, y + 66, 240, 20).build());
    }

    private void send(int command, int value) {
        if (droneId == null) return;
        ModNetwork.CHANNEL.sendToServer(new ModNetwork.CommandPacket(droneId, command, value, 0, 0));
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
        if (drone == null) refreshDrone();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, 24, 0xFFFFFFFF);
        graphics.drawCenteredString(font, Component.translatable("screen.bigchickendrone.drone_settings_hint"), width / 2, 42, 0xFFA9BCC5);
        int y = 118;
        for (String key : new String[]{"apas.bigchickendrone.off.desc", "apas.bigchickendrone.brake.desc", "apas.bigchickendrone.bypass.desc"}) {
            graphics.drawCenteredString(font, Component.translatable(key), width / 2, y, 0xFF87969E);
            y += 12;
        }
        y += 8;
        for (String key : new String[]{"flightmode.bigchickendrone.cine.desc", "flightmode.bigchickendrone.normal.desc", "flightmode.bigchickendrone.sport.desc"}) {
            graphics.drawCenteredString(font, Component.translatable(key), width / 2, y, 0xFF87969E);
            y += 12;
        }
        if (drone != null) {
            int linkColor = drone.isVideoLinkLost() ? 0xFFFF6262 : drone.isLinkWeak() ? 0xFFFFC85A : 0xFF6DE0C3;
            String band = Component.translatable(drone.getLinkBand() == 0 ? "hud.bigchickendrone.band_24" : "hud.bigchickendrone.band_58").getString();
            graphics.drawCenteredString(font, Component.translatable("screen.bigchickendrone.live_link",
                    band, drone.getLinkSignal(), drone.getLinkInterference()), width / 2, y + 12, linkColor);
        } else {
            graphics.drawCenteredString(font, Component.translatable("message.bigchickendrone.camera_unavailable"), width / 2, y + 12, 0xFFFFC85A);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override public boolean isPauseScreen() { return false; }
}
