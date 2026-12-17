/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid=BigChickenDroneMod.MODID,value=Dist.CLIENT)
public final class CameraEvents {
    @SubscribeEvent public static void cameraAngles(ViewportEvent.ComputeCameraAngles event) { DroneCamera.setupCamera(event); }
    @SubscribeEvent public static void lockPlayerInput(net.minecraftforge.client.event.MovementInputUpdateEvent event) {
        if (!DroneCamera.isOperating()) return;
        clearMovement(event.getInput());
        DroneCamera.lockPlayerBody();
    }
    static void clearMovement(net.minecraft.client.player.Input input) {
        input.up = false;
        input.down = false;
        input.left = false;
        input.right = false;
        input.forwardImpulse = 0;
        input.leftImpulse = 0;
        input.jumping = false;
        input.shiftKeyDown = false;
    }
    @SubscribeEvent public static void preventWorldInteraction(InputEvent.InteractionKeyMappingTriggered event) {
        if (DroneCamera.isActive() && Minecraft.getInstance().screen == null) {
            event.setSwingHand(false);
            event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void fov(ViewportEvent.ComputeFov event) { DroneCamera.adjustFov(event); }
    @SubscribeEvent public static void hideCrosshair(net.minecraftforge.client.event.RenderGuiOverlayEvent.Pre event) {
        if (DroneCamera.isActive() && (event.getOverlay() == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.CROSSHAIR.type()
                || event.getOverlay() == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.HOTBAR.type()
                || event.getOverlay() == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.PLAYER_HEALTH.type()
                || event.getOverlay() == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.FOOD_LEVEL.type()
                || event.getOverlay() == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.AIR_LEVEL.type()
                || event.getOverlay() == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.ARMOR_LEVEL.type()
                || event.getOverlay() == net.minecraftforge.client.gui.overlay.VanillaGuiOverlay.EXPERIENCE_BAR.type())) {
            event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void hideHand(net.minecraftforge.client.event.RenderHandEvent event) {
        if (DroneCamera.isActive()) event.setCanceled(true);
    }
    @SubscribeEvent public static void scroll(InputEvent.MouseScrollingEvent event) {
        if (DroneCamera.isActive() && Minecraft.getInstance().screen == null) {
            DroneCamera.zoom(event.getScrollDelta());
            event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void renderLevel(RenderLevelStageEvent event) {
        // AFTER_SKY is before vanilla setupRender(), which reads Minecraft.player
        // for its terrain queue. AFTER_LEVEL restores the raw player coordinates.
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            DroneRenderOrigin.begin(event.getCamera());
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SOLID_BLOCKS) {
            // Restore before entities so the pilot renders at the true position (not on the drone).
            DroneRenderOrigin.restoreForEntities();
            return;
        }
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_WEATHER) {
            com.yjxhl.bigchickendrone.client.ui.ArOverlay.renderWorld(event);
            return;
        }
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        DroneRenderOrigin.restore();
        AbstractDroneEntity drone = DroneCamera.getDrone();
        if (drone != null) CaptureFramebuffer.capture(drone,event.getCamera(),event.getPartialTick(),event.getProjectionMatrix());
    }
}
