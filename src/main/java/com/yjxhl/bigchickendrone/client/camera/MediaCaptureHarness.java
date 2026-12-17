/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.ModItems;
import com.yjxhl.bigchickendrone.ModNetwork;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.entity.DroneChunkLoader;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Development-only end-to-end camera harness, activated with -DbcdMediaTest=true. */
@Mod.EventBusSubscriber(modid=BigChickenDroneMod.MODID,value=Dist.CLIENT)
public final class MediaCaptureHarness {
    private static int ticks;
    private static java.util.UUID linkTestDroneId;
    private static boolean uiVerified;
    private static boolean screenVerified;
    private static boolean playerLockVerified;
    private static boolean linkArrived;
    private static int linkArrivalTick = -1;
    private static int linkStartTick = -1;
    private static int modelShowcaseStage;
    private static final net.minecraft.world.phys.Vec3 SHOWCASE_POS =
            new net.minecraft.world.phys.Vec3(0, 93.2, -5);
    private static int showcaseTicks;
    private static boolean showcaseScreenshotPending;
    private static int screenshotStageTick = -1;
    private static long screenshotStartedNanos;
    private static boolean screenshotWritten;
    private static boolean captureOnNextFrame;
    private static net.minecraft.world.phys.Vec3 lockedPlayerPos;
    private static net.minecraft.world.phys.Vec3 lockedDronePos;
    private static net.minecraft.world.phys.Vec3 lockedPlayerLook;
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !Boolean.getBoolean("bcdMediaTest")) return;
        Minecraft minecraft=Minecraft.getInstance();
        if (Boolean.getBoolean("bcdLinkTest")) {
            runLinkTest(minecraft);
            return;
        }
        if (minecraft.player==null || minecraft.level==null) return;
        ticks++;
        if (ticks==80) {
            var server=minecraft.getSingleplayerServer();
            if(server!=null) server.execute(()->{
                var level=server.overworld();
                var player=server.getPlayerList().getPlayer(minecraft.player.getUUID());
                System.out.println("BCD_UI_SETUP server=true player=" + (player != null));
                if(player!=null){
                    for (int x = -14; x <= 14; x++) for (int y = 72; y <= 105; y++) for (int z = -14; z <= 14; z++) {
                        level.setBlock(new net.minecraft.core.BlockPos(x,y,z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                    }
                    for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) {
                        level.setBlock(new net.minecraft.core.BlockPos(x,89,z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                    }
                    player.teleportTo(0, 90, 0);
                    var drone=new com.yjxhl.bigchickendrone.entity.MavicSeriesDrone(com.yjxhl.bigchickendrone.ModEntities.MAVIC_DRONE.get(),level);
                    drone.setPos(0,90,0);level.addFreshEntity(drone);
                    System.out.println("BCD_UI_SPAWN " + drone.getUUID() + " at " + drone.position());
                    var stack=new net.minecraft.world.item.ItemStack(ModItems.DRONE_REMOTE_CONTROL.get());
                    stack.getOrCreateTag().putUUID("PairedDroneUUID",drone.getUUID());
                    player.getInventory().setItem(player.getInventory().selected,stack);
                    player.getInventory().setChanged();
                    player.containerMenu.broadcastChanges();
                }
            });
        }
        if (ticks==120) {
            CameraSettings.gimbalPitch = -35;
            int count=0;
            for(Entity entity:minecraft.level.entitiesForRendering()) if(entity instanceof AbstractDroneEntity drone) {
                count++;
                if(count>1) continue;
                System.out.println("BCD_TEST_DRONE "+drone.getUUID()+" "+drone.position());
                var remote=minecraft.player.getMainHandItem();
                if(!(remote.getItem() instanceof DroneRemoteControl)) continue;
                remote.getOrCreateTag().putUUID("PairedDroneUUID",drone.getUUID());
                System.out.println("BCD_TEST_PAIRED "+drone.getUUID());
                DroneCamera.toggle();
            }
            System.out.println("BCD_TEST_DRONES="+count+" held="+DroneRemoteControl.findHeldRemote(minecraft.player)+" paired="+DroneRemoteControl.getPairedDroneId(DroneRemoteControl.findHeldRemote(minecraft.player)));
        }
        if (ticks==140) {
            System.out.println("BCD_UI_CLIENT player=" + minecraft.player.position() + " dimension=" + minecraft.level.dimension()
                    + " entities=" + minecraft.level.entitiesForRendering().spliterator().estimateSize());
            minecraft.level.entitiesForRendering().forEach(entity -> {
                if (entity instanceof AbstractDroneEntity) System.out.println("BCD_UI_CLIENT_DRONE " + entity.getUUID() + " " + entity.position());
            });
            if (DroneCamera.isActive() && DroneCamera.getDrone()!=null) {
                lockedPlayerPos=minecraft.player.position();
                lockedPlayerLook=new net.minecraft.world.phys.Vec3(minecraft.player.getYRot(),minecraft.player.getXRot(),0);
                lockedDronePos=DroneCamera.getDrone().position();
                minecraft.options.keyUp.setDown(true);
                minecraft.options.keyJump.setDown(true);
                minecraft.player.setYRot(minecraft.player.getYRot()+35);
                minecraft.player.setXRot(-20);
                System.out.println("BCD_PLAYER_LOCK_INPUT_STARTED player="+lockedPlayerPos+" drone="+lockedDronePos);
            }
        }
        if (ticks==220) {
            minecraft.options.keyUp.setDown(false);
            minecraft.options.keyJump.setDown(false);
            AbstractDroneEntity drone=DroneCamera.getDrone();
            boolean positionLocked=lockedPlayerPos!=null && minecraft.player.position().distanceTo(lockedPlayerPos)<.001;
            boolean rotationLocked=lockedPlayerLook!=null
                    && Math.abs(minecraft.player.getYRot()-lockedPlayerLook.x)<.001
                    && Math.abs(minecraft.player.getXRot()-lockedPlayerLook.y)<.001;
            boolean droneMoved=drone!=null && lockedDronePos!=null && drone.position().distanceTo(lockedDronePos)>2;
            System.out.println("BCD_PLAYER_LOCK_RESULT position="+positionLocked+" rotation="+rotationLocked
                    +" droneMoved="+droneMoved+" player="+minecraft.player.position()
                    +" drone="+(drone==null?"none":drone.position())+" input="+minecraft.player.input.getMoveVector());
            var server=minecraft.getSingleplayerServer();
            if(server!=null) server.execute(()->{
                var serverPlayer=server.getPlayerList().getPlayer(minecraft.player.getUUID());
                System.out.println("BCD_PLAYER_LOCK_SERVER player="+(serverPlayer==null?"none":serverPlayer.position()));
            });
            playerLockVerified=positionLocked && rotationLocked && droneMoved;
        }
        if(ticks==180) {
            if (Boolean.getBoolean("bcdMediaCapture")) {
                CameraSettings.captureQuality = CameraSettings.CaptureQuality.QHD_2K;
                MediaCapture.takePhoto();
            }
        }
        if (ticks==240 && Boolean.getBoolean("bcdMediaCapture")) MediaCapture.toggleRecording();
        if (ticks==480 && playerLockVerified) {
            lockedPlayerPos=minecraft.player.position();
        }
        if (ticks==500 && playerLockVerified) {
            minecraft.options.keyUp.setDown(true);
        }
        if(ticks==360 && Boolean.getBoolean("bcdMediaCapture")) MediaCapture.toggleRecording();
        if (ticks>=560 && playerLockVerified && uiVerified && screenVerified && !MediaCapture.isRecording()
                && !MediaCapture.isEncoding() && Boolean.getBoolean("bcdModelShowcase")) {
            runModelShowcase(minecraft);
            return;
        }
        if (ticks%20==0) System.out.println("BCD_MEDIA_HARNESS tick="+ticks+" active="+DroneCamera.isActive()+" recording="+MediaCapture.isRecording());

        if (ticks>=400 && ticks % 20 == 0 && !uiVerified) {
            System.out.println("BCD_UI_DIAGNOSTIC active=" + DroneCamera.isActive() + " cameraDrone=" + DroneCamera.getDrone()
                    + " screen=" + minecraft.screen + " radar=" + (DroneCamera.getDrone() == null ? "none"
                    : com.yjxhl.bigchickendrone.client.ui.DroneRadar.snapshot(DroneCamera.getDrone()).sectors()[0]));
        }
        if (ticks>=400 && DroneCamera.isActive() && !uiVerified) {
            for (Entity entity : minecraft.level.entitiesForRendering()) {
                if (entity instanceof AbstractDroneEntity drone) {
                    var radar = com.yjxhl.bigchickendrone.client.ui.DroneRadar.snapshot(drone);
                    System.out.println("BCD_UI_OK camera=true range=" + radar.range() + " sectors=" + radar.sectors().length
                            + " up=" + radar.up() + " down=" + radar.down());
                    uiVerified = true;
                    System.out.println("BCD_HUD_SCREENSHOT");
                    net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "bcd_flight_hud.png",
                            minecraft.getMainRenderTarget(), message -> System.out.println("BCD_HUD_SCREENSHOT_DONE"));
                    break;
                }
            }
        }
        if (ticks==480 && uiVerified) {
            DroneCamera.stop();
            if (playerLockVerified) lockedPlayerPos=minecraft.player.position();
            else {
                com.yjxhl.bigchickendrone.client.ui.DroneRadar.reset();
                minecraft.setScreen(new com.yjxhl.bigchickendrone.client.ui.RemoteControlScreen());
            }
        }
        if (ticks==520 && playerLockVerified) {
            boolean restored=lockedPlayerPos!=null && minecraft.player.position().distanceTo(lockedPlayerPos)>.1;
            System.out.println("BCD_PLAYER_LOCK_RESTORED="+restored+" position="+minecraft.player.position());
            minecraft.options.keyUp.setDown(false);
            if(!restored) { System.out.println("BCD_PLAYER_LOCK_FAILED restore=false"); minecraft.stop(); }
        }
        if (ticks==520) {
            DroneCamera.stop();
            com.yjxhl.bigchickendrone.client.ui.DroneRadar.reset();
            minecraft.setScreen(new com.yjxhl.bigchickendrone.client.ui.RemoteControlScreen());
        }
        if (ticks==540 && minecraft.screen instanceof com.yjxhl.bigchickendrone.client.ui.RemoteControlScreen) {
            AbstractDroneEntity visibleDrone = null;
            for (Entity entity : minecraft.level.entitiesForRendering()) {
                if (entity instanceof AbstractDroneEntity drone) { visibleDrone = drone; break; }
            }
            if (visibleDrone == null) {
                System.out.println("BCD_REMOTE_SCREEN_FAILED paired drone missing after camera exit");
                minecraft.stop();
                return;
            }
            System.out.println("BCD_REMOTE_SCREEN_OK drone=" + visibleDrone.getUUID());
            net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "bcd_remote_screen.png",
                    minecraft.getMainRenderTarget(), message -> System.out.println("BCD_REMOTE_SCREENSHOT_DONE"));
            screenVerified = true;
            minecraft.setScreen(null);
            DroneCamera.toggle();
        }
        if (ticks>=560 && playerLockVerified && uiVerified && screenVerified && !MediaCapture.isRecording()
                && !MediaCapture.isEncoding() && Boolean.getBoolean("bcdModelShowcase")) {
            runModelShowcase(minecraft);
            return;
        }
        if (ticks==560 && playerLockVerified && uiVerified && screenVerified && !MediaCapture.isRecording() && !MediaCapture.isEncoding()) {
            System.out.println("BCD_UI_TEST_END");
            minecraft.stop();
        }
        if(ticks==900) System.out.println("BCD_TEST_WAIT encoding="+MediaCapture.isEncoding());
        if(ticks>=900 && playerLockVerified && uiVerified && screenVerified && !MediaCapture.isEncoding()) {
            try (var files=java.nio.file.Files.walk(minecraft.gameDirectory.toPath().resolve("drone_media"))) {
                if(files.anyMatch(p->p.getFileName().toString().equals("flight.mp4"))) {
                    System.out.println("BCD_TEST_END video ready");
                    minecraft.stop();
                }
            } catch(java.io.IOException ignored) { }
        }
        if(ticks>=2400) {
            System.out.println("BCD_TEST_TIMEOUT encoding="+MediaCapture.isEncoding());
            minecraft.stop();
        }
    }

    /** Development-only end-to-end O4 and gimbal mouse regression check. */
    private static void runLinkTest(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level == null) return;
        ticks++;
        if (ticks == 80) {
            var server = minecraft.getSingleplayerServer();
            if (server != null) server.execute(() -> {
                var level = server.overworld();
                var player = server.getPlayerList().getPlayer(minecraft.player.getUUID());
                if (player == null) return;
                for (int x = -14; x <= 14; x++) for (int y = 72; y <= 105; y++) for (int z = -14; z <= 14; z++) {
                    level.setBlock(new net.minecraft.core.BlockPos(x, y, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                }
                for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) {
                    level.setBlock(new net.minecraft.core.BlockPos(x, 89, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                }
                player.teleportTo(0, 90, 0);
                player.setNoGravity(true);
                player.setDeltaMovement(0, 0, 0);
                // A visible, unmistakable destination in front of the camera at -Z.
                for (int x = 638; x <= 662; x++) for (int z = -30; z <= 20; z++) {
                    level.setBlock(new net.minecraft.core.BlockPos(x, 64, z),
                            net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                }
                for (int y = 65; y <= 94; y++) {
                    level.setBlock(new net.minecraft.core.BlockPos(650, y, -18),
                            net.minecraft.world.level.block.Blocks.RED_WOOL.defaultBlockState(), 3);
                }
                level.setBlock(new net.minecraft.core.BlockPos(650, 65, 5),
                        net.minecraft.world.level.block.Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                var drone = new com.yjxhl.bigchickendrone.entity.MavicSeriesDrone(com.yjxhl.bigchickendrone.ModEntities.MAVIC_DRONE.get(), level);
                drone.setPos(0, 93, 0);
                level.addFreshEntity(drone);
                var stack = new net.minecraft.world.item.ItemStack(ModItems.DRONE_REMOTE_CONTROL.get());
                stack.getOrCreateTag().putUUID("PairedDroneUUID", drone.getUUID());
                player.getInventory().setItem(player.getInventory().selected, stack);
                player.getInventory().setChanged();
                player.containerMenu.broadcastChanges();
                linkTestDroneId = drone.getUUID();
                System.out.println("BCD_O4_SETUP drone=" + drone.getUUID() + " range=" + drone.getControlRange());
            });
        }
        if (linkStartTick < 0 && linkTestDroneId != null && ticks > 90
                && DroneRemoteControl.getPairedDroneId(DroneRemoteControl.findHeldRemote(minecraft.player)) != null) {
            for (Entity entity : minecraft.level.entitiesForRendering()) {
                if (entity instanceof AbstractDroneEntity drone && drone.getUUID().equals(linkTestDroneId)) {
                    CameraSettings.gimbalPitch = -35;
                    DroneCamera.toggle();
                    linkStartTick = ticks;
            System.out.println("BCD_LINK_READY tick=" + ticks + " paired=" + linkTestDroneId
                    + " player=" + minecraft.player.position());
                    break;
                }
            }
        }
        if (linkStartTick >= 0 && ticks == linkStartTick + 20 && DroneCamera.getDrone() != null) {
            var drone = DroneCamera.getDrone();
            float beforeYaw = DroneCamera.yaw();
            float beforePitch = DroneCamera.pitch();
            DroneCamera.applyLook(20, 200, false, drone);
            System.out.println("BCD_MOUSE_GIMBAL yawMoved=" + (DroneCamera.yaw() != beforeYaw)
                    + " pitchClamped=" + (DroneCamera.pitch() == DroneCamera.limits().minPitch())
                    + " yawOffset=" + DroneCamera.gimbalYawOffset() + " pitch=" + DroneCamera.pitch());
            DroneCamera.applyLook(0, -1000, false, drone);
            System.out.println("BCD_GIMBAL_LIMIT min=" + DroneCamera.limits().minPitch()
                    + " max=" + DroneCamera.limits().maxPitch() + " actual=" + DroneCamera.pitch());
            CameraSettings.gimbalPitch = -35;
            DroneCamera.pitch(-35.0f - DroneCamera.pitch());
            // The gimbal yaw test deliberately reached its structural limit; put the
            // aircraft heading back to -Z so the destination marker is in view.
            DroneCamera.applyLook(-DroneCamera.gimbalYawOffset(), 0, false, drone);
            ModNetwork.CHANNEL.sendToServer(new ModNetwork.ControlPacket(
                    drone.getUUID(), 0, DroneCamera.commandYaw()));
            System.out.println("BCD_GIMBAL_READY yaw=" + DroneCamera.yaw()
                    + " pitch=" + DroneCamera.pitch() + " commandYaw=" + DroneCamera.commandYaw());
        }
        if (ticks % 100 == 0) System.out.println("BCD_LINK_TICK " + ticks);
        if (!linkArrived && linkStartTick >= 0 && ticks >= linkStartTick + 60
                && ticks <= linkStartTick + 260) {
            var server = minecraft.getSingleplayerServer();
            final double x = Math.min(650.0, (ticks - linkStartTick - 40) * 3.25);
            if (server != null) server.execute(() -> {
                var player = server.getPlayerList().getPlayer(minecraft.player.getUUID());
                var level = server.overworld();
                for (Entity entity : level.getAllEntities()) {
                    if (entity instanceof AbstractDroneEntity drone && drone.getUUID().equals(linkTestDroneId)) {
                        for (Entity old : level.getAllEntities()) if (old instanceof AbstractDroneEntity other
                                && !other.getUUID().equals(linkTestDroneId)) other.discard();
                        drone.teleportTo(x, 100, 0);
                        System.out.println("BCD_O4_MOVE serverDistance=" + Math.sqrt(drone.horizontalDistanceToSqr(player))
                                + " ticketRadius=" + drone.chunkTicketRadius());
                    }
                }
            });
        }
        if (ticks >= 140 && ticks % 20 == 0 && !linkArrived) {
            var server = minecraft.getSingleplayerServer();
            if (server != null) server.execute(() -> {
                var player = server.getPlayerList().getPlayer(minecraft.player.getUUID());
                for (Entity entity : server.overworld().getAllEntities()) {
                    if (entity instanceof AbstractDroneEntity d && d.getUUID().equals(linkTestDroneId)) {
                        System.out.println("BCD_O4_SERVER pos=" + d.position() + " removed=" + d.isRemoved()
                                + " controlled=" + d.isUnderControl() + " pilot=" + (player == null ? "none" : player.position())
                                + " ticket=" + DroneChunkLoader.ticketDebug(server.overworld(), d.chunkPosition().toLong()));
                    }
                }
            });
            System.out.println("BCD_O4_CLIENT active=" + DroneCamera.isActive() + " drone=" + DroneCamera.getDrone()
                    + " entity=" + minecraft.getCameraEntity() + " player=" + minecraft.player.position()
                    + " render=" + DroneRenderOrigin.diagnostics());
        }
        if (!linkArrived && DroneCamera.getDrone() != null && DroneCamera.getDrone().getX() >= 645
                && minecraft.getCameraEntity() == DroneCamera.getDrone()
                && minecraft.level.getChunkSource().getChunk(DroneCamera.getDrone().chunkPosition().x,
                DroneCamera.getDrone().chunkPosition().z, false) != null) {
            linkArrived = true;
            linkArrivalTick = ticks;
            System.out.println("BCD_LINK_ARRIVED tick=" + ticks + " player=" + minecraft.player.position());
        }
        if (linkArrived && ticks - linkArrivalTick >= 60 && ticks - linkArrivalTick <= 140 && ticks % 20 == 0) {
            var drone = DroneCamera.getDrone();
            boolean chunkPresent = drone != null && minecraft.level.getChunkSource()
                    .getChunk(drone.chunkPosition().x, drone.chunkPosition().z, false) != null;
            System.out.println("BCD_LINK_RESULT active=" + DroneCamera.isActive() + " drone=" + (drone == null ? "missing" : drone.position())
                    + " range=" + (drone == null ? 0 : drone.getLinkRange())
                    + " chunkPresent=" + chunkPresent
                    + " camera=" + minecraft.gameRenderer.getMainCamera().getPosition()
                    + " pitch=" + minecraft.gameRenderer.getMainCamera().getXRot()
                    + " " + DroneRenderOrigin.diagnostics()
                    + " playerRestored=" + (minecraft.player.getX() < 1));
            if (drone != null && drone.getX() > 600 && chunkPresent
                    && minecraft.gameRenderer.getMainCamera().getXRot() > 10
                    && minecraft.player.getX() < 1) {
                net.minecraft.client.Screenshot.grab(minecraft.gameDirectory, "bcd_link_far.png",
                        minecraft.getMainRenderTarget(), message -> System.out.println("BCD_LINK_SCREENSHOT_DONE"));
            }
        }
        if (linkArrived && ticks - linkArrivalTick == 160) {
            DroneCamera.stop();
            System.out.println("BCD_LINK_RESTORED cameraActive=" + DroneCamera.isActive());
        }
        if ((linkArrived && ticks - linkArrivalTick == 190) || ticks >= 1200) {
            System.out.println("BCD_LINK_TEST_END arrived=" + linkArrived);
            minecraft.stop();
        }
    }

    /** Captured after a full GUI frame; the PNG write completes before the harness can exit. */
    @SubscribeEvent
    public static void captureShowcase(net.minecraftforge.client.event.RenderGuiEvent.Post event) {
        if (!captureOnNextFrame || !Boolean.getBoolean("bcdModelShowcase")) return;
        captureOnNextFrame = false;
        try {
            Minecraft minecraft = Minecraft.getInstance();
            var target = minecraft.getMainRenderTarget();
            try (NativeImage image = net.minecraft.client.Screenshot.takeScreenshot(target)) {
                java.nio.file.Path directory = minecraft.gameDirectory.toPath().resolve("screenshots");
                java.nio.file.Files.createDirectories(directory);
                image.writeToFile(directory.resolve("bcd_models_showcase.png"));
            }
            screenshotWritten = true;
            System.out.println("BCD_MODEL_SCREENSHOT_DONE completed GUI-frame readback");
        } catch (java.io.IOException | RuntimeException exception) {
            System.out.println("BCD_MODEL_SCREENSHOT_FAILED " + exception);
            Minecraft.getInstance().stop();
        }
    }

    private static void runModelShowcase(Minecraft minecraft) {
        if (modelShowcaseStage == 0) {
            DroneCamera.stop();
            var server=minecraft.getSingleplayerServer();
            if (server == null) return;
            server.execute(()->{
                var level=server.overworld();
                var serverPlayer=server.getPlayerList().getPlayer(minecraft.player.getUUID());
                var mini=new com.yjxhl.bigchickendrone.entity.MiniSeriesDrone(
                        com.yjxhl.bigchickendrone.ModEntities.MINI_DRONE.get(),level);
                mini.setPos(-1.55,93.1,-5);
                mini.setYRot(180);
                var air=new com.yjxhl.bigchickendrone.entity.AirSeriesDrone(
                        com.yjxhl.bigchickendrone.ModEntities.AIR_DRONE.get(),level);
                air.setPos(0,93.1,-5);
                air.setYRot(180);
                for (Entity entity:level.getAllEntities()) if (entity instanceof AbstractDroneEntity drone) {
                    drone.discard();
                }
                var mavic=new com.yjxhl.bigchickendrone.entity.MavicSeriesDrone(
                        com.yjxhl.bigchickendrone.ModEntities.MAVIC_DRONE.get(),level);
                mavic.setPos(1.55,93.1,-5);
                mavic.setYRot(180);
                level.addFreshEntity(mavic);
                if (serverPlayer!=null) {
                    // Put the paired remote away while inspecting the models, so vanilla
                    // does not keep forwarding W input or drawing the controller HUD.
                    serverPlayer.getInventory().setItem(serverPlayer.getInventory().selected,
                            net.minecraft.world.item.ItemStack.EMPTY);
                    serverPlayer.getInventory().setChanged();
                    serverPlayer.containerMenu.broadcastChanges();
                    serverPlayer.setNoGravity(true);
                    serverPlayer.setDeltaMovement(0,0,0);
                    serverPlayer.connection.teleport(0,94.1,-10,0,12);
                    serverPlayer.setYRot(0);
                    serverPlayer.setXRot(12);
                }
                minecraft.player.getInventory().setItem(minecraft.player.getInventory().selected,
                        net.minecraft.world.item.ItemStack.EMPTY);
                minecraft.player.setNoGravity(true);
                minecraft.player.setDeltaMovement(0,0,0);
                minecraft.player.teleportTo(0,94.1,-10);
                minecraft.player.setYRot(0);
                minecraft.player.setXRot(12);
                minecraft.player.setYHeadRot(0);
                minecraft.player.yBodyRot=0;
                level.addFreshEntity(mini);
                level.addFreshEntity(air);
            });
            modelShowcaseStage=1;
            return;
        }
        AbstractDroneEntity mavic=null;
        int count=0;
        for (Entity entity:minecraft.level.entitiesForRendering()) {
            if (!(entity instanceof AbstractDroneEntity drone) || !drone.position().closerThan(SHOWCASE_POS,12)) continue;
            count++;
            if (drone.getSeries()==AbstractDroneEntity.DroneSeries.EAGLE_MAVIC) mavic=drone;
        }
        if (modelShowcaseStage==1 && count>=3 && mavic!=null) {
            var server=minecraft.getSingleplayerServer();
            if (server!=null) server.execute(()->{
                var serverPlayer=server.getPlayerList().getPlayer(minecraft.player.getUUID());
                if (serverPlayer!=null) {
                    serverPlayer.connection.teleport(0,94.1,-10,0,12);
                    serverPlayer.setNoGravity(true);
                    serverPlayer.setYRot(0);
                    serverPlayer.setXRot(12);
                }
            });
            minecraft.player.teleportTo(0,94.1,-10);
            minecraft.player.setNoGravity(true);
            minecraft.player.setYRot(0);
            minecraft.player.setXRot(12);
            minecraft.player.setYHeadRot(0);
            minecraft.player.yBodyRot=0;
            modelShowcaseStage=2;
            return;
        }
        if (ticks % 100 == 0) System.out.println("BCD_MODEL_STAGE stage=" + modelShowcaseStage
                + " count=" + count + " showcaseTicks=" + showcaseTicks + " request=" + captureOnNextFrame
                + " saved=" + screenshotWritten);
        if (modelShowcaseStage==2 && count>=3) {
            showcaseTicks++;
            if (showcaseTicks<25) return;
            if (!showcaseScreenshotPending) {
                showcaseScreenshotPending=true;
                screenshotStageTick = showcaseTicks;
                screenshotStartedNanos = System.nanoTime();
                screenshotWritten = false;
                System.out.println("BCD_MODEL_CAMERA player="+minecraft.player.position()+" yaw="+minecraft.player.getYRot()
                        +" camera="+minecraft.gameRenderer.getMainCamera().getPosition());
                return;
            }
            // Capture at the end of a completed frame. Calling Screenshot.grab during the
            // input tick can save the previous frame or an incomplete asynchronous image.
            if (screenshotStageTick >= 0) {
                captureOnNextFrame = true;
                screenshotStageTick = -1;
                System.out.println("BCD_MODEL_CAPTURE_REQUEST tick=" + ticks + " showcaseTick=" + showcaseTicks);
                return;
            }
            if (!screenshotWritten) {
                if (System.nanoTime() - screenshotStartedNanos > 60_000_000_000L) {
                    System.out.println("BCD_MODEL_SCREENSHOT_FAILED frame callback timeout");
                    minecraft.stop();
                }
                return;
            }
            for (String name:new String[]{"mini","air","mavic"}) {
                var mesh=com.yjxhl.bigchickendrone.client.model.ObjMesh.get(name);
                System.out.println("BCD_MODEL_OK series="+name+" rotors="+mesh.propellers().size());
            }
            modelShowcaseStage=3;
            return;
        }
        if (modelShowcaseStage==3 && count>=3) {
            System.out.println("BCD_MODEL_SHOWCASE_END count="+count);
            minecraft.stop();
        }
    }
}
