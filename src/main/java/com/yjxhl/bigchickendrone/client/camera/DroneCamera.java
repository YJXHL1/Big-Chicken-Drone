/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import com.yjxhl.bigchickendrone.ModNetwork;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.entity.GimbalLimits;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.ViewportEvent;

import javax.annotation.Nullable;

/** A client-side camera view; no spectator teleportation or server-side player movement. */
public final class DroneCamera {
    @Nullable private static AbstractDroneEntity drone;
    @Nullable private static java.util.UUID droneId;
    @Nullable private static net.minecraft.client.player.Input inactivePlayerInput;
    private static boolean active;
    private static boolean failed;
    /** Aircraft heading command; sent to the server as control yaw. */
    private static float commandYaw;
    /** Camera yaw always equals the aircraft heading; the gimbal only controls pitch. */
    private static float cameraYaw;
    private static float cameraPitch;
    private static float lockedBodyYaw, lockedBodyPitch;
    private static boolean bodyLocked;
    /** Own mouse sampling, independent of vanilla's accumulated delta which turnPlayer clears. */
    private static boolean mousePrimed;
    private static double lastMouseX, lastMouseY;
    /** Ticks allowed for the O4 relay to replace a far-away vanilla entity. */
    private static int relayGrace;
    /** Gimbal pitch the FPV feed tilts to while the drone falls without power. */
    public static final float FALL_LOOK_PITCH = -68f;

    public static boolean isActive() { return active && getDrone() != null; }
    public static boolean isOperating() { return active; }
    @Nullable public static AbstractDroneEntity getDrone() {
        AbstractDroneEntity found = findDrone();
        // The link client retains one live entity across vanilla's far-chunk removal gap.
        return found == null && active
                ? com.yjxhl.bigchickendrone.client.link.DroneLinkClient.relayedDrone(droneId) : found;
    }
    @Nullable public static java.util.UUID getDroneId() { return droneId; }
    public static float yaw() { return cameraYaw; }
    public static float pitch() { return cameraPitch; }
    /** Kept for diagnostics: the gimbal has no yaw offset any more. */
    public static float gimbalYawOffset() { return 0f; }
    public static float commandYaw() { return commandYaw; }
    /** Do not reuse a manually relayed entity after its chunk/entity packets have ended. */
    public static void forgetRelayedEntity(java.util.UUID id) {
        if (drone == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.level.getEntity(drone.getId()) != drone) drone = null;
    }
    /** End a long-range session before close-range vanilla tracking resumes. */
    public static void suspendForVanillaHandoff() {
        if (active) stop();
    }
    public static GimbalLimits limits() {
        AbstractDroneEntity current = findDrone();
        return GimbalLimits.forSeries(current == null ? AbstractDroneEntity.DroneSeries.KESTREL_AIR : current.getSeries());
    }
    public static float focalLength(AbstractDroneEntity drone) {
        CameraSpecs specs = CameraSpecs.forSeries(drone.getSeries());
        return specs.focalLengths()[Math.min(CameraSettings.lensIndex, specs.focalLengths().length - 1)];
    }

    public static void toggle() {
        if (active) { stop(); return; }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) return;
        ItemStack remote = DroneRemoteControl.findHeldRemote(player);
        java.util.UUID id = DroneRemoteControl.getPairedDroneId(remote);
        if (id == null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.bigchickendrone.not_paired"), true);
            return;
        }
        droneId = id;
        drone = findDrone();
        if (drone == null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.bigchickendrone.camera_unavailable"), true);
            droneId = null;
            return;
        }
        GimbalLimits limits = GimbalLimits.forSeries(drone.getSeries());
        commandYaw = drone.getYRot();
        cameraYaw = commandYaw;
        cameraPitch = limits.clampPitch(CameraSettings.gimbalPitch);
        CameraSettings.gimbalPitch = cameraPitch;
        mousePrimed = false;
        relayGrace = 0;
        active = true;
        failed = false;
        if (!(player.input instanceof LockedPlayerInput)) {
            inactivePlayerInput = player.input;
            player.input = new LockedPlayerInput(inactivePlayerInput);
        }
        lockPlayerBody();
        minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
    }

    public static void stop() {
        LinkScreenEffect.disable();
        DroneRenderOrigin.restore();
        releasePlayerInput();
        restoreCameraEntity();
        active = false;
        bodyLocked = false;
        drone = null;
        droneId = null;
        com.yjxhl.bigchickendrone.client.link.DroneLinkClient.clearRetained();
        CaptureFramebuffer.release();
    }

    /** Only the local render camera follows the drone; the player's body and input stay put. */
    private static void restoreCameraEntity() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) minecraft.setCameraEntity(minecraft.player);
    }

    private static void failSafely(Throwable throwable) {
        LinkScreenEffect.disable();
        DroneRenderOrigin.restore();
        com.yjxhl.bigchickendrone.BigChickenDroneMod.LOGGER.error("Drone camera disabled after a compatibility error", throwable);
        releasePlayerInput();
        restoreCameraEntity();
        active = false;
        failed = true;
        bodyLocked = false;
        CaptureFramebuffer.release();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) minecraft.player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("message.bigchickendrone.camera_error"), false);
    }

    public static void tick() {
        DroneRenderOrigin.restore();
        if (!active) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || DroneRemoteControl.findHeldRemote(minecraft.player).isEmpty()) {
            stop();
            return;
        }
        drone = findDrone();
        if (drone == null) {
            Entity retained = minecraft.getCameraEntity();
            if (retained instanceof AbstractDroneEntity found && found.getUUID().equals(droneId)
                    && com.yjxhl.bigchickendrone.client.link.DroneLinkClient.retainHandoff(found)) drone = found;
        }
        if (drone == null && com.yjxhl.bigchickendrone.client.link.DroneLinkClient.relayedDrone(droneId) == null) {
            // A removed entity can still be listed for one section callback. Retain that
            // exact paired instance, not a newly guessed drone, until the relay takes over.
            for (Entity entity : minecraft.level.entitiesForRendering()) {
                if (entity instanceof AbstractDroneEntity found && found.getUUID().equals(droneId)
                        && com.yjxhl.bigchickendrone.client.link.DroneLinkClient.retainHandoff(found)) {
                    drone = found;
                    break;
                }
            }
        }
        if (drone == null) {
            // Vanilla removes its tracked entity immediately when a drone leaves its ordinary
            // range. The O4 spawn/chunk packets can arrive on the next network flush, so keep
            // the player's controls locked briefly instead of dropping the camera in that gap.
            if (++relayGrace <= 40) return;
            stop();
            return;
        }
        // The video feed follows the aircraft while it still has power: a fall or crash no longer
        // closes the FPV view. Only a dead battery ends the feed (real link loss shows the static
        // overlay from the synced link state instead).
        if (drone.getBatteryLevel() <= 0) { stop(); return; }
        relayGrace = 0;
        if (minecraft.getCameraEntity() != drone) minecraft.setCameraEntity(drone);
        lockPlayerBody();
        if (drone.isFalling()) {
            // Falling view: keep the feed live, ignore the mouse and pitch the gimbal down toward
            // the crash site while the aircraft drops without power.
            mousePrimed = false;
            try { CameraAccess.clearMouseDelta(); } catch (ReflectiveOperationException ignored) { }
            updateFallingCamera(drone);
            return;
        }
        if (drone.hasAutoCamera()) updateAutoCamera(drone);
        updateMouseLook(minecraft, drone);
    }

    /** Falling camera: the nose keeps its heading and the gimbal smoothly looks down at the ground. */
    private static void updateFallingCamera(AbstractDroneEntity drone) {
        float target = GimbalLimits.forSeries(drone.getSeries()).clampPitch(FALL_LOOK_PITCH);
        cameraYaw = commandYaw;
        cameraPitch += (target - cameraPitch) * 0.25f;
        CameraSettings.gimbalPitch = cameraPitch;
    }

    /** RTH and intelligent modes drive yaw / gimbal automatically (smoothed toward synced values). */
    private static void updateAutoCamera(AbstractDroneEntity drone) {
        float targetYaw = drone.getYRot();
        float yawDelta = net.minecraft.util.Mth.wrapDegrees(targetYaw - commandYaw);
        // Follow the aircraft heading closely so the FPV always looks along the actual travel path.
        commandYaw += yawDelta * 0.35f;
        cameraYaw = commandYaw;
        float autoPitch = drone.getAutoPitch();
        if (autoPitch != AbstractDroneEntity.AUTO_PITCH_MANUAL) {
            float clamped = GimbalLimits.forSeries(drone.getSeries()).clampPitch(autoPitch);
            cameraPitch += (clamped - cameraPitch) * 0.28f;
            CameraSettings.gimbalPitch = cameraPitch;
        }
    }

    /**
     * Sample the cursor position once per client tick. Vanilla's MouseHandler clears its own
     * accumulated delta inside turnPlayer() (called both from mouse events and after client
     * ticks), so reading it from the render stage was one frame late or empty. Using xpos/ypos
     * gives every movement exactly once, before the frame renders.
     */
    private static void updateMouseLook(Minecraft minecraft, AbstractDroneEntity drone) {
        if (drone.hasAutoCamera()) {
            mousePrimed = false;
            try { CameraAccess.clearMouseDelta(); } catch (ReflectiveOperationException ignored) { }
            return;
        }
        if (minecraft.screen != null || !minecraft.mouseHandler.isMouseGrabbed() || !minecraft.isWindowActive()) {
            mousePrimed = false;
            try { CameraAccess.clearMouseDelta(); } catch (ReflectiveOperationException ignored) { }
            return;
        }
        double x = minecraft.mouseHandler.xpos();
        double y = minecraft.mouseHandler.ypos();
        if (!mousePrimed) {
            lastMouseX = x;
            lastMouseY = y;
            mousePrimed = true;
            return;
        }
        double dx = x - lastMouseX;
        double dy = y - lastMouseY;
        lastMouseX = x;
        lastMouseY = y;
        try { CameraAccess.clearMouseDelta(); } catch (ReflectiveOperationException ignored) { }
        if (dx == 0 && dy == 0) return;
        double sensitivity = minecraft.options.sensitivity().get() * .6 + .2;
        double factor = sensitivity * sensitivity * sensitivity * 8 * .15;
        applyLook((float) (dx * factor), (float) (dy * factor), minecraft.options.invertYMouse().get(), drone);
    }

    /**
     * Apply one mouse step. Horizontal movement turns the aircraft directly (no sideways gimbal
     * pan / lateral motion); the gimbal only controls pitch.
     */
    public static void applyLook(float yawDelta, float pitchDelta, boolean invertY, AbstractDroneEntity drone) {
        GimbalLimits limits = GimbalLimits.forSeries(drone.getSeries());
        GimbalLimits.LookResult look = GimbalLimits.applyLook(commandYaw, cameraPitch, yawDelta, pitchDelta, invertY, limits);
        commandYaw = look.yaw();
        cameraYaw = commandYaw;
        cameraPitch = look.pitch();
        CameraSettings.gimbalPitch = cameraPitch;
    }

    private static void releasePlayerInput() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && inactivePlayerInput != null) {
            CameraEvents.clearMovement(player.input);
            player.input = inactivePlayerInput;
            CameraEvents.clearMovement(player.input);
        }
        inactivePlayerInput = null;
    }

    private static final class LockedPlayerInput extends net.minecraft.client.player.Input {
        private final net.minecraft.client.player.Input original;

        private LockedPlayerInput(net.minecraft.client.player.Input original) {
            this.original = original;
        }

        @Override public void tick(boolean slowDown, float movementMultiplier) {
            original.tick(slowDown, movementMultiplier);
            CameraEvents.clearMovement(this);
        }
    }

    /** Preserve the body's orientation; it is never used as the drone camera's orientation. */
    public static void lockPlayerBody() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !active) return;
        if (!bodyLocked) {
            lockedBodyYaw = player.getYRot();
            lockedBodyPitch = player.getXRot();
            bodyLocked = true;
        }
        player.setYRot(lockedBodyYaw);
        player.setXRot(lockedBodyPitch);
        player.yRotO = lockedBodyYaw;
        player.xRotO = lockedBodyPitch;
        player.yHeadRot = lockedBodyYaw;
        player.yBodyRot = lockedBodyYaw;
        // LocalPlayer copies input into LivingEntity's acceleration after the input event.
        // Clear both, otherwise one already-sampled tick can still move the player.
        player.xxa = 0;
        player.zza = 0;
        player.setJumping(false);
    }

    public static void setupCamera(ViewportEvent.ComputeCameraAngles event) {
        if (!isActive()) return;
        try {
            Camera camera = event.getCamera();
            AbstractDroneEntity current = findDrone();
            if (current == null) return;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.screen != null) CameraAccess.clearMouseDelta();
            cameraYaw = commandYaw;
            lockPlayerBody();
            event.setYaw(cameraYaw);
            event.setPitch(-cameraPitch);
            // ComputeCameraAngles supplies fields, not Camera's internal direction quaternion.
            camera.setup(Minecraft.getInstance().level, current, false, false, (float) event.getPartialTick());
            CameraAccess.position(camera, current.getX(), current.getY() - .22, current.getZ() + .18);
            CameraAccess.rotation(camera, cameraYaw, -cameraPitch);
        } catch (Throwable throwable) {
            failSafely(throwable);
        }
    }

    /** Rebuild vanilla culling at the drone instead of retaining the player's frustum. */
    public static void prepareFrustum(net.minecraft.client.Camera camera, org.joml.Matrix4f projection) {
        if (!isActive() || camera == null) return;
        Minecraft minecraft = Minecraft.getInstance();
        AbstractDroneEntity current = findDrone();
        if (current == null) return;
        com.mojang.blaze3d.vertex.PoseStack pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(camera.getXRot()));
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(camera.getYRot() + 180));
        CameraSpecs specs = CameraSpecs.forSeries(current.getSeries());
        int lens = Math.min(CameraSettings.lensIndex, specs.fovs().length - 1);
        float fov = specs.fovs()[lens] / CameraSettings.zoom;
        minecraft.levelRenderer.prepareCullFrustum(pose, camera.getPosition(), minecraft.gameRenderer.getProjectionMatrix(Math.max(fov, minecraft.options.fov().get())));
    }

    public static void adjustFov(ViewportEvent.ComputeFov event) {
        AbstractDroneEntity current = findDrone();
        if (!isActive() || current == null) return;
        CameraSpecs specs = CameraSpecs.forSeries(current.getSeries());
        int lens = Math.min(CameraSettings.lensIndex, specs.fovs().length - 1);
        event.setFOV(specs.fovs()[lens] / CameraSettings.zoom);
    }

    public static void nextLens() {
        AbstractDroneEntity current = findDrone();
        if (current == null) return;
        CameraSpecs specs = CameraSpecs.forSeries(current.getSeries());
        CameraSettings.lensIndex = (CameraSettings.lensIndex + 1) % specs.fovs().length;
        CameraSettings.zoom = 1;
    }

    public static void zoom(double delta) {
        CameraSettings.zoom = net.minecraft.util.Mth.clamp(CameraSettings.zoom + (float) delta * .08f, 1, 4);
    }

    public static void pitch(float delta) {
        cameraPitch = limits().clampPitch(cameraPitch + delta);
        CameraSettings.gimbalPitch = cameraPitch;
    }

    @Nullable private static AbstractDroneEntity findDrone() {
        if (droneId == null) return null;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) return null;
        for (Entity entity : minecraft.level.entitiesForRendering()) {
            if (entity.getUUID().equals(droneId) && entity instanceof AbstractDroneEntity found) return found;
        }
        return null;
    }
}
