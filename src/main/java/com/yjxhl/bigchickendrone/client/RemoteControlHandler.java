/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.ModNetwork;
import com.yjxhl.bigchickendrone.client.camera.CameraSettingsScreen;
import com.yjxhl.bigchickendrone.client.camera.DroneCamera;
import com.yjxhl.bigchickendrone.client.camera.LinkScreenEffect;
import com.yjxhl.bigchickendrone.client.camera.MediaCapture;
import com.yjxhl.bigchickendrone.client.ui.FlightDisplay;
import com.yjxhl.bigchickendrone.client.ui.IntelligentFlightScreen;
import com.yjxhl.bigchickendrone.client.ui.RemoteControlScreen;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = BigChickenDroneMod.MODID, value = Dist.CLIENT)
public final class RemoteControlHandler {
    @Nullable private static UUID controlledDrone;
    private static int lastMask = -1;
    private static float lastYaw;
    private static int heartbeat;

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        Player player = minecraft.player;
        if (player == null || minecraft.level == null) {
            controlledDrone = null;
            lastMask = -1;
            return;
        }
        ItemStack stack = DroneRemoteControl.findHeldRemote(player);
        UUID droneId = DroneRemoteControl.getPairedDroneId(stack);
        boolean active = droneId != null && minecraft.screen == null;
        DroneCamera.tick();
        LinkScreenEffect.tick();
        int mask = 0;
        if (active) {
            while (ClientEventHandler.CAMERA_VIEW.consumeClick()) DroneCamera.toggle();
            while (ClientEventHandler.RADAR.consumeClick()) FlightDisplay.toggleRadar();
            while (ClientEventHandler.CONTROLLER.consumeClick()) minecraft.setScreen(new RemoteControlScreen());
            while (ClientEventHandler.CAMERA_SETTINGS.consumeClick()) minecraft.setScreen(new CameraSettingsScreen());
            while (ClientEventHandler.INTELLIGENT.consumeClick()) minecraft.setScreen(new IntelligentFlightScreen());
            while (ClientEventHandler.FLIGHT_MODE.consumeClick()) {
                ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(droneId, ModNetwork.ActionPacket.Action.CYCLE_MODE));
            }
            while (ClientEventHandler.RETURN_HOME.consumeClick()) {
                ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(droneId, ModNetwork.ActionPacket.Action.RETURN_HOME));
            }
            while (ClientEventHandler.HOVER.consumeClick()) {
                ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(droneId, ModNetwork.ActionPacket.Action.HOVER));
            }
        }
        // Movement sticks and heading only drive the drone while its camera view (FPV) is active.
        // Outside FPV the drone stays in whatever hover / intelligent / RTH state it is in.
        boolean flying = active && DroneCamera.isActive();
        if (flying) {
            while (ClientEventHandler.PHOTO.consumeClick()) MediaCapture.takePhoto();
            while (ClientEventHandler.RECORD.consumeClick()) MediaCapture.toggleRecording();
            while (ClientEventHandler.LENS.consumeClick()) DroneCamera.nextLens();
            if (minecraft.options.keyUp.isDown()) mask |= 1;
            if (minecraft.options.keyDown.isDown()) mask |= 2;
            if (minecraft.options.keyLeft.isDown()) mask |= 4;
            if (minecraft.options.keyRight.isDown()) mask |= 8;
            if (minecraft.options.keyJump.isDown()) mask |= 16;
            if (minecraft.options.keyShift.isDown()) mask |= 32;
            float controlYaw = DroneCamera.commandYaw();
            if (!droneId.equals(controlledDrone) || mask != lastMask
                    || Math.abs(controlYaw - lastYaw) > 2 || ++heartbeat >= 20) {
                ModNetwork.CHANNEL.sendToServer(new ModNetwork.ControlPacket(droneId, mask, controlYaw));
                heartbeat = 0;
            }
            lastYaw = controlYaw;
            lastMask = mask;
            controlledDrone = droneId;
        } else if (controlledDrone != null && minecraft.screen != null && DroneCamera.isActive()) {
            // A menu is open while the FPV camera is still running: release the sticks but keep the
            // control heartbeat alive so the drone hovers in place (no 60-tick stale timeout) and an
            // active RTH or intelligent-flight task is not cancelled merely by opening a screen.
            if (lastMask != 0 || ++heartbeat >= 20) {
                ModNetwork.CHANNEL.sendToServer(new ModNetwork.ControlPacket(controlledDrone, 0, DroneCamera.commandYaw()));
                heartbeat = 0;
                lastMask = 0;
            }
        } else if (controlledDrone != null) {
            // Leaving FPV: release the sticks once and hover in place.
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.ControlPacket(controlledDrone, 0, player.getYRot()));
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(controlledDrone, ModNetwork.ActionPacket.Action.HOVER));
            controlledDrone = null;
            lastMask = -1;
            heartbeat = 0;
        }
        MediaCapture.clientTick(event);
    }

    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST)
    public static void captureWorld(net.minecraftforge.client.event.RenderLevelStageEvent event) {
        if (event.getStage() == net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            MediaCapture.captureFrame();
        }
    }

    @SubscribeEvent
    public static void renderHud(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.options.hideGui) return;
        ItemStack remote = DroneRemoteControl.findHeldRemote(minecraft.player);
        UUID droneId = DroneRemoteControl.getPairedDroneId(remote);
        if (droneId == null) return;
        AbstractDroneEntity drone = findDrone(droneId);
        if (drone == null) return;
        FlightDisplay.render(event.getGuiGraphics(), drone, DroneCamera.isActive());
    }

    @Nullable
    private static AbstractDroneEntity findDrone(UUID id) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (entity.getUUID().equals(id) && entity instanceof AbstractDroneEntity drone) return drone;
        }
        return null;
    }
}
