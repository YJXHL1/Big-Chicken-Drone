/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.resources.ResourceLocation;

/**
 * Turns the drone video feed black and white when the simulated radio link is lost.
 * Uses a small post-effect JSON that runs vanilla's color_convolve program with Saturation 0,
 * so the world render is desaturated while the HUD stays readable on top.
 */
public final class LinkScreenEffect {
    private static final ResourceLocation NO_SIGNAL =
            ResourceLocation.fromNamespaceAndPath(BigChickenDroneMod.MODID, "shaders/post/no_signal.json");
    private static PostChain ourChain;
    private static boolean loadFailed;

    private LinkScreenEffect() { }

    public static void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.gameRenderer == null) return;
        AbstractDroneEntity drone = DroneCamera.getDrone();
        boolean want = DroneCamera.isActive() && drone != null && drone.isVideoLinkLost();
        GameRenderer renderer = minecraft.gameRenderer;
        if (want) {
            if (loadFailed) return;
            if (ourChain == null || renderer.currentEffect() != ourChain) {
                renderer.loadEffect(NO_SIGNAL);
                PostChain loaded = renderer.currentEffect();
                ourChain = loaded;
                if (loaded == null) loadFailed = true;
            }
        } else {
            loadFailed = false;
            if (ourChain != null) {
                if (renderer.currentEffect() == ourChain) renderer.shutdownEffect();
                ourChain = null;
            }
        }
    }

    /** Called when the drone camera stops or fails. */
    public static void disable() {
        loadFailed = false;
        if (ourChain == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameRenderer != null && minecraft.gameRenderer.currentEffect() == ourChain) {
            minecraft.gameRenderer.shutdownEffect();
        }
        ourChain = null;
    }

    public static boolean isApplied() { return ourChain != null; }
}
