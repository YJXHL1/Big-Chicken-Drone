/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** In-game capture settings. */
public final class CameraSettingsScreen extends Screen {
    public CameraSettingsScreen() { super(Component.translatable("screen.bigchickendrone.camera")); }
    @Override protected void init() {
        int x = width / 2 - 120;
        int y = 65;
        addRenderableWidget(CycleButton.builder((CameraSettings.PhotoMode mode) -> Component.translatable("camera.bigchickendrone.photo." + mode.name().toLowerCase()))
                .withValues(CameraSettings.PhotoMode.values()).withInitialValue(CameraSettings.photoMode)
                .create(x,y,240,20,Component.translatable("camera.bigchickendrone.photo"), (button,value) -> CameraSettings.photoMode=value));
        addRenderableWidget(CycleButton.builder((CameraSettings.VideoMode mode) -> Component.literal(mode == CameraSettings.VideoMode.H265_10BIT ? "H.265 10-bit" : "H.264 8-bit"))
                .withValues(CameraSettings.VideoMode.values()).withInitialValue(CameraSettings.videoMode)
                .create(x,y+25,240,20,Component.translatable("camera.bigchickendrone.video"), (button,value) -> CameraSettings.videoMode=value));
        addRenderableWidget(CycleButton.builder((CameraSettings.CaptureQuality mode) -> Component.literal(mode.label))
                .withValues(CameraSettings.CaptureQuality.values()).withInitialValue(CameraSettings.captureQuality)
                .create(x,y+50,240,20,Component.translatable("camera.bigchickendrone.quality"), (button,value) -> CameraSettings.captureQuality=value));
        addRenderableWidget(CycleButton.builder((CameraSettings.FpsMode mode) -> Component.literal(mode == CameraSettings.FpsMode.AUTO ? "Auto" : mode.name().substring(4)+" fps"))
                .withValues(CameraSettings.FpsMode.values()).withInitialValue(CameraSettings.fpsMode)
                .create(x,y+75,240,20,Component.translatable("camera.bigchickendrone.fps"), (button,value) -> CameraSettings.fpsMode=value));
        addRenderableWidget(CycleButton.onOffBuilder(CameraSettings.retainFrames)
                .create(x,y+100,240,20,Component.translatable("camera.bigchickendrone.frames"), (button,value) -> CameraSettings.retainFrames=value));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), button -> onClose()).bounds(x,y+130,116,20).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.bigchickendrone.drone_settings"),
                button -> net.minecraft.client.Minecraft.getInstance().setScreen(new com.yjxhl.bigchickendrone.client.ui.DroneSettingsScreen()))
                .bounds(x+124,y+130,116,20).build());
    }
    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.drawCenteredString(font,title,width/2,30,0xFFFFFFFF);
        graphics.drawCenteredString(font,Component.translatable("screen.bigchickendrone.camera_hint"),width/2,48,0xFFA9BCC5);
        if (DroneCamera.getDrone() != null) {
            var limits = DroneCamera.limits();
            graphics.drawCenteredString(font, Component.translatable("screen.bigchickendrone.gimbal_range",
                    Math.round(limits.minPitch()), Math.round(limits.maxPitch())),
                    width / 2, height - 48, 0xFFA9BCC5);
            graphics.drawCenteredString(font, Component.translatable("screen.bigchickendrone.gimbal_note"),
                    width / 2, height - 34, 0xFFA9BCC5);
        }
        super.render(graphics,mouseX,mouseY,partialTick);
    }
    @Override public boolean isPauseScreen() { return false; }
}
