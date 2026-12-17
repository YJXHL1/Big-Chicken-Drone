package com.example.examplemod.client;

import com.example.examplemod.ExampleMod;
import com.example.examplemod.ModNetwork;
import com.example.examplemod.entity.AbstractDroneEntity;
import com.example.examplemod.item.DroneRemoteControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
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

@Mod.EventBusSubscriber(modid = ExampleMod.MODID, value = Dist.CLIENT)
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
        com.example.examplemod.client.camera.DroneCamera.tick();
        int mask = 0;
        float controlYaw = com.example.examplemod.client.camera.DroneCamera.isActive()
                ? com.example.examplemod.client.camera.DroneCamera.commandYaw() : player.getYRot();
        if (active) {
            while (ClientEventHandler.CAMERA_VIEW.consumeClick()) com.example.examplemod.client.camera.DroneCamera.toggle();
            while (ClientEventHandler.RADAR.consumeClick()) com.example.examplemod.client.ui.FlightDisplay.toggleRadar();
            while (ClientEventHandler.CONTROLLER.consumeClick()) minecraft.setScreen(new com.example.examplemod.client.ui.RemoteControlScreen());
            while (ClientEventHandler.CAMERA_SETTINGS.consumeClick()) minecraft.setScreen(new com.example.examplemod.client.camera.CameraSettingsScreen());
            if (com.example.examplemod.client.camera.DroneCamera.isActive()) {
                while (ClientEventHandler.PHOTO.consumeClick()) com.example.examplemod.client.camera.MediaCapture.takePhoto();
                while (ClientEventHandler.RECORD.consumeClick()) com.example.examplemod.client.camera.MediaCapture.toggleRecording();
                while (ClientEventHandler.LENS.consumeClick()) com.example.examplemod.client.camera.DroneCamera.nextLens();

            }
            if (minecraft.options.keyUp.isDown()) mask |= 1;
            if (minecraft.options.keyDown.isDown()) mask |= 2;
            if (minecraft.options.keyLeft.isDown()) mask |= 4;
            if (minecraft.options.keyRight.isDown()) mask |= 8;
            if (minecraft.options.keyJump.isDown()) mask |= 16;
            if (minecraft.options.keyShift.isDown()) mask |= 32;
            while (ClientEventHandler.RETURN_HOME.consumeClick()) {
                ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(droneId, ModNetwork.ActionPacket.Action.RETURN_HOME));
            }
            while (ClientEventHandler.ABILITY.consumeClick()) {
                ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(droneId, ModNetwork.ActionPacket.Action.ABILITY));
            }
            while (ClientEventHandler.HOVER.consumeClick()) {
                ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(droneId, ModNetwork.ActionPacket.Action.HOVER));
            }
        }

        if (active && (!droneId.equals(controlledDrone) || mask != lastMask
                || Math.abs(controlYaw - lastYaw) > 2 || ++heartbeat >= 20)) {
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.ControlPacket(droneId, mask, controlYaw));
            heartbeat = 0;
        } else if (!active && controlledDrone != null) {
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.ControlPacket(controlledDrone, 0, player.getYRot()));
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.ActionPacket(controlledDrone, ModNetwork.ActionPacket.Action.HOVER));
        }
        controlledDrone = active ? droneId : null;
        lastMask = active ? mask : -1;
        lastYaw = com.example.examplemod.client.camera.DroneCamera.isActive()
                ? com.example.examplemod.client.camera.DroneCamera.commandYaw() : player.getYRot();
        com.example.examplemod.client.camera.MediaCapture.clientTick(event);
    }

    @SubscribeEvent
    public static void captureWorld(net.minecraftforge.client.event.RenderLevelStageEvent event) {
        if (event.getStage() == net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            com.example.examplemod.client.camera.MediaCapture.captureFrame();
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
        com.example.examplemod.client.ui.FlightDisplay.render(event.getGuiGraphics(), drone,
                com.example.examplemod.client.camera.DroneCamera.isActive());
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
