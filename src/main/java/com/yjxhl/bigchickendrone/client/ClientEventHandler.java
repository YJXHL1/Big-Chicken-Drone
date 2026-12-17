/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.ModEntities;
import com.yjxhl.bigchickendrone.client.model.DroneModel;
import com.yjxhl.bigchickendrone.client.model.BlenderDroneRenderer;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = BigChickenDroneMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientEventHandler {
    public static final KeyMapping RETURN_HOME = new KeyMapping("key.bigchickendrone.return_home",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, "key.categories.bigchickendrone");
    public static final KeyMapping FLIGHT_MODE = new KeyMapping("key.bigchickendrone.flight_mode",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.categories.bigchickendrone");
    public static final KeyMapping HOVER = new KeyMapping("key.bigchickendrone.hover",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, "key.categories.bigchickendrone");
    public static final KeyMapping CAMERA_VIEW = new KeyMapping("key.bigchickendrone.camera_view",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, "key.categories.bigchickendrone");
    public static final KeyMapping PHOTO = new KeyMapping("key.bigchickendrone.photo",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F, "key.categories.bigchickendrone");
    public static final KeyMapping RECORD = new KeyMapping("key.bigchickendrone.record",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_C, "key.categories.bigchickendrone");
    public static final KeyMapping CAMERA_SETTINGS = new KeyMapping("key.bigchickendrone.camera_settings",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, "key.categories.bigchickendrone");
    public static final KeyMapping LENS = new KeyMapping("key.bigchickendrone.lens",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, "key.categories.bigchickendrone");
    public static final KeyMapping RADAR = new KeyMapping("key.bigchickendrone.radar",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_TAB, "key.categories.bigchickendrone");
    public static final KeyMapping CONTROLLER = new KeyMapping("key.bigchickendrone.controller",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_N, "key.categories.bigchickendrone");
    public static final KeyMapping INTELLIGENT = new KeyMapping("key.bigchickendrone.intelligent",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_X, "key.categories.bigchickendrone");

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.MINI_DRONE.get(), BlenderDroneRenderer::new);
        event.registerEntityRenderer(ModEntities.AIR_DRONE.get(), BlenderDroneRenderer::new);
        event.registerEntityRenderer(ModEntities.MAVIC_DRONE.get(), BlenderDroneRenderer::new);
    }

    @SubscribeEvent
    public static void registerLayers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(DroneModel.LAYER_LOCATION, DroneModel::createBodyLayer);
    }

    @SubscribeEvent
    public static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(RETURN_HOME);
        event.register(FLIGHT_MODE);
        event.register(HOVER);
        event.register(CAMERA_VIEW);
        event.register(PHOTO);
        event.register(RECORD);
        event.register(CAMERA_SETTINGS);
        event.register(LENS);
        event.register(RADAR);
        event.register(CONTROLLER);
        event.register(INTELLIGENT);
    }
}
