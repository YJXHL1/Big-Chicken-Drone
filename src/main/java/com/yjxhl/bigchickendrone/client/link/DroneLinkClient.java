/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.link;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.ModNetwork;
import com.yjxhl.bigchickendrone.client.camera.DroneCamera;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Client half of the O4 gameplay relay. Vanilla normally rebuilds its chunk cache around the
 * player. While the drone camera is active, follow the drone instead, and put the player cache
 * back on exit. Reflection has both official and SRG fallbacks so a failed lookup never crashes
 * the game; short-range drone flight continues to use ordinary vanilla tracking.
 */
@Mod.EventBusSubscriber(modid = BigChickenDroneMod.MODID, value = Dist.CLIENT)
public final class DroneLinkClient {
    /** Near drones stay entirely on vanilla tracking; relay only beyond its useful range. */
    private static final double RELAY_START_DISTANCE = 192;
    private static final double RELAY_STOP_DISTANCE = 128;
    private static final double HANDOFF_DISTANCE = 128;
    private static int handoffWaitTicks;
    private static boolean relaying;
    private static boolean reflectionReady;
    private static UUID linkedDrone;
    private static Field storage;
    private static Field chunkRadius;
    private static Field viewCenterX;
    private static Field viewCenterZ;
    private static Field serverRenderDistance;
    private static Field viewArea;
    private static Field entityStorage;
    private static Field tickingEntities;
    private static Method addEntity;
    private static Method repositionCamera;
    private static Method unsetRemoved;
    private static AbstractDroneEntity pendingDrone;
    private static int originalRadius;
    private static int originalServerDistance;
    private static int lastCenterX = Integer.MIN_VALUE;
    private static int lastCenterZ = Integer.MIN_VALUE;
    private static int ticks;

    private DroneLinkClient() { }

    public static boolean retainHandoff(AbstractDroneEntity drone) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return false;
        boolean eligible = DroneCamera.isOperating()
                && drone.getUUID().equals(DroneCamera.getDroneId())
                && drone.horizontalDistanceToSqr(minecraft.player) >= HANDOFF_DISTANCE * HANDOFF_DISTANCE;
        if (!eligible) return false;
        if (!prepareReflection(minecraft)) return false;
        pendingDrone = drone;
        relaying = true;
        linkedDrone = drone.getUUID();
        ticks = 0;
        lastCenterX = lastCenterZ = Integer.MIN_VALUE;
        handoffWaitTicks = 10;
        try {
            originalRadius = chunkRadius.getInt(storage.get(minecraft.level.getChunkSource()));
            originalServerDistance = serverRenderDistance.getInt(minecraft.options);
            Object sections = entityStorage(minecraft);
            unsetRemoved.setAccessible(true);
            unsetRemoved.invoke(drone);
            if (sections instanceof net.minecraft.world.level.entity.TransientEntitySectionManager<?> manager
                    && manager.getEntityGetter().get(drone.getId()) == null) {
                addEntity.invoke(manager, drone);
                ((net.minecraft.world.level.entity.EntityTickList) tickingEntities.get(minecraft.level)).add(drone);
            }
            if (minecraft.level.getEntity(drone.getId()) == null) {
                minecraft.level.putNonPlayerEntity(drone.getId(), drone);
            }
            ModNetwork.CHANNEL.send(PacketDistributor.SERVER.noArg(), new ModNetwork.LinkPacket(linkedDrone, true));
            BigChickenDroneMod.LOGGER.info("BCD_LINK_HANDOFF retained drone={} at {}", linkedDrone, drone.position());
            return true;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            BigChickenDroneMod.LOGGER.warn("Unable to retain drone during vanilla/O4 handoff", exception);
            stop(minecraft);
            return false;
        }
    }

    public static void clearRetained() {
        if (!relaying) pendingDrone = null;
    }

    @javax.annotation.Nullable
    public static AbstractDroneEntity relayedDrone(UUID id) {
        return relaying && id != null && id.equals(linkedDrone) ? pendingDrone : null;
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        AbstractDroneEntity drone = DroneCamera.getDrone();
        if (relaying && minecraft.level != null) {
            // Minecraft removes non-player entities when their chunk is unloaded. A far relay
            // legitimately changes that chunk, so retain the entity across the packet gap and
            // reinsert it when the relayed drone chunk has arrived.
            for (var entity : minecraft.level.entitiesForRendering()) {
                if (entity instanceof AbstractDroneEntity found && found.getUUID().equals(linkedDrone)) {
                    pendingDrone = found;
                    break;
                }
            }
            if (pendingDrone != null) {
                var storageObject = entityStorage(minecraft);
                boolean present = false;
                var map = ((net.minecraft.world.level.entity.TransientEntitySectionManager<net.minecraft.world.entity.Entity>) storageObject).getEntityGetter();
                present = map != null && map.get(pendingDrone.getId()) != null;
                if (!present && minecraft.level.hasChunkAt(pendingDrone.blockPosition())) {
                    try {
                        // Minecraft sets removalReason=DISCARDED when unloading an entity's
                        // chunk. Clear that flag before reusing the still-live relayed entity;
                        // ClientLevel.addEntity rejects removed entities by design.
                        var unsetRemovedMethod = unsetRemoved;
                        unsetRemovedMethod.setAccessible(true);
                        unsetRemovedMethod.invoke(pendingDrone);
                        if (!present) {
                            addEntity.invoke(storageObject, pendingDrone);
                            var tickList = (net.minecraft.world.level.entity.EntityTickList) tickingEntities.get(minecraft.level);
                            tickList.add(pendingDrone);
                        }
                        if (minecraft.level.getEntity(pendingDrone.getId()) == null) {
                            minecraft.level.putNonPlayerEntity(pendingDrone.getId(), pendingDrone);
                        }
                        BigChickenDroneMod.LOGGER.info("BCD_LINK_ENTITY_REINSERT id={} pos={}", pendingDrone.getId(), pendingDrone.position());
                    } catch (ReflectiveOperationException | RuntimeException exception) {
                        BigChickenDroneMod.LOGGER.warn("Unable to retain relayed drone entity", exception);
                        pendingDrone = null;
                    }
                }
            }
            drone = pendingDrone;
        }
        if (!DroneCamera.isOperating() || minecraft.player == null || minecraft.level == null) {
            if (relaying) stop(minecraft);
            pendingDrone = null;
            return;
        }
        if (drone == null && pendingDrone != null && !relaying) {
            double pendingDistance = pendingDrone.horizontalDistanceToSqr(minecraft.player);
            if (pendingDistance >= HANDOFF_DISTANCE * HANDOFF_DISTANCE) {
                drone = pendingDrone;
                begin(minecraft, drone);
            }
        }
        if (drone == null) return; // DroneCamera owns the bounded relay grace period.
        if (handoffWaitTicks > 0) {
            handoffWaitTicks--;
            return;
        }
        double distanceSqr = drone.horizontalDistanceToSqr(minecraft.player);
        if (relaying && distanceSqr <= RELAY_STOP_DISTANCE * RELAY_STOP_DISTANCE) {
            // Close-range camera sessions do not need a custom entity stream. Let vanilla
            // reacquire it before allowing another toggle instead of fighting the spawn packet.
            DroneCamera.suspendForVanillaHandoff();
            stop(minecraft);
            return;
        }
        if (!relaying && distanceSqr < RELAY_START_DISTANCE * RELAY_START_DISTANCE) return;
        UUID id = drone.getUUID();
        if (!relaying || !id.equals(linkedDrone)) {
            if (relaying) stop(minecraft);
            begin(minecraft, drone);
        }
        if (!relaying) return;
        ticks++;
        // A short heartbeat is sufficient; the server validates distance and ownership each tick.
        if (ticks % 20 == 0) {
            ModNetwork.CHANNEL.send(PacketDistributor.SERVER.noArg(),
                    new ModNetwork.LinkPacket(id, true, drone.chunkPosition().x, drone.chunkPosition().z));
        }
        ChunkPos center = drone.chunkPosition();
        if (center.x != lastCenterX || center.z != lastCenterZ) {
            updateCenter(minecraft, center.x, center.z, drone);
            lastCenterX = center.x;
            lastCenterZ = center.z;
        }
    }

    private static void begin(Minecraft minecraft, AbstractDroneEntity drone) {
        if (!prepareReflection(minecraft)) {
            // Still allow vanilla close-range viewing if a future Minecraft version changes fields.
            BigChickenDroneMod.LOGGER.warn("O4 far-link render-cache takeover is unavailable; using vanilla tracking");
            return;
        }
        try {
            Object cacheStorage = storage.get(minecraft.level.getChunkSource());
            originalRadius = chunkRadius.getInt(cacheStorage);
            originalServerDistance = serverRenderDistance.getInt(minecraft.options);
            relaying = true;
            linkedDrone = drone.getUUID();
            ticks = 0;
            lastCenterX = Integer.MIN_VALUE;
            lastCenterZ = Integer.MIN_VALUE;
            ModNetwork.CHANNEL.send(PacketDistributor.SERVER.noArg(),
                    new ModNetwork.LinkPacket(linkedDrone, true));
            BigChickenDroneMod.LOGGER.info("BCD_LINK_CLIENT active drone={} range={}", linkedDrone, drone.getLinkRange());
        } catch (ReflectiveOperationException | RuntimeException exception) {
            BigChickenDroneMod.LOGGER.warn("Unable to start O4 far-link cache", exception);
            relaying = false;
            linkedDrone = null;
        }
    }

    private static boolean prepareReflection(Minecraft minecraft) {
        if (reflectionReady) return true;
        try {
            ClientChunkCache cache = minecraft.level.getChunkSource();
            storage = field(ClientChunkCache.class, "storage", "f_104410_");
            Object value = storage.get(cache);
            Class<?> storageClass = value.getClass();
            chunkRadius = field(storageClass, "chunkRadius", "f_104467_");
            viewCenterX = field(storageClass, "viewCenterX", "f_104469_");
            viewCenterZ = field(storageClass, "viewCenterZ", "f_104470_");
            serverRenderDistance = field(net.minecraft.client.Options.class,
                    "serverRenderDistance", "f_193765_");
            viewArea = field(net.minecraft.client.renderer.LevelRenderer.class,
                    "viewArea", "f_109469_");
            entityStorage = field(net.minecraft.client.multiplayer.ClientLevel.class,
                    "entityStorage", "f_171630_");
            Object sections = entityStorage.get(minecraft.level);
            tickingEntities = field(net.minecraft.client.multiplayer.ClientLevel.class,
                    "tickingEntities", "f_171630_");
            addEntity = method(sections.getClass(), "addEntity", "m_157653_",
                    net.minecraft.world.level.entity.EntityAccess.class);
            Class<?> viewAreaClass = Class.forName("net.minecraft.client.renderer.ViewArea");
            repositionCamera = method(viewAreaClass, "repositionCamera", "m_110850_", double.class, double.class);
            unsetRemoved = method(net.minecraft.world.entity.Entity.class, "unsetRemoved", "m_146912_");
            reflectionReady = true;
            return true;
        } catch (ReflectiveOperationException exception) {
            BigChickenDroneMod.LOGGER.warn("O4 link reflection initialization failed", exception);
            return false;
        }
    }

    private static void updateCenter(Minecraft minecraft, int chunkX, int chunkZ,
                                     AbstractDroneEntity drone) {
        try {
            ClientChunkCache cache = minecraft.level.getChunkSource();
            // The link range is not a render-distance requirement. Keep the player's original
            // view radius so the O4 feature does not create a 32-chunk GPU workload by itself.
            int wanted = originalRadius;
            cache.updateViewRadius(wanted);
            cache.updateViewCenter(chunkX, chunkZ);
            // Vanilla resets this from the server packet on login. Keep its effective render
            // distance unchanged; only the client cache centre is taken over temporarily.
            serverRenderDistance.setInt(minecraft.options, originalServerDistance);
            Object area = viewArea.get(minecraft.levelRenderer);
            if (area != null) {
                repositionCamera.invoke(area, chunkX * 16.0 + 8, chunkZ * 16.0 + 8);
            }
            minecraft.levelRenderer.needsUpdate();
            // Acknowledge only after the actual client cache centre is in place. The server
            // will then (re)send the current chunk neighbourhood on this same ordered channel.
            ModNetwork.CHANNEL.send(PacketDistributor.SERVER.noArg(),
                    new ModNetwork.LinkPacket(drone.getUUID(), true, chunkX, chunkZ));
            BigChickenDroneMod.LOGGER.info("BCD_LINK_VIEW center=[{}, {}] radius={}", chunkX, chunkZ, wanted);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            BigChickenDroneMod.LOGGER.warn("Unable to move O4 chunk/render cache", exception);
        }
    }

    private static Object entityStorage(Minecraft minecraft) {
        try { return entityStorage.get(minecraft.level); }
        catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
    }

    private static void stop(Minecraft minecraft) {
        UUID id = linkedDrone;
        pendingDrone = null;
        relaying = false;
        handoffWaitTicks = 0;
        linkedDrone = null;
        DroneCamera.forgetRelayedEntity(id);
        if (id != null) {
            ModNetwork.CHANNEL.send(PacketDistributor.SERVER.noArg(), new ModNetwork.LinkPacket(id, false));
        }
        if (minecraft.level == null || minecraft.player == null || !reflectionReady) return;
        try {
            minecraft.level.getChunkSource().updateViewRadius(originalRadius);
            minecraft.level.getChunkSource().updateViewCenter(minecraft.player.chunkPosition().x,
                    minecraft.player.chunkPosition().z);
            serverRenderDistance.setInt(minecraft.options, originalServerDistance);
            minecraft.levelRenderer.allChanged();
            BigChickenDroneMod.LOGGER.info("BCD_LINK_CLIENT restored player chunk cache");
        } catch (ReflectiveOperationException | RuntimeException exception) {
            BigChickenDroneMod.LOGGER.warn("Unable to restore player chunk cache", exception);
        }
    }

    private static Field field(Class<?> owner, String... names) throws NoSuchFieldException {
        for (String name : names) {
            try {
                Field field = owner.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(String.join("/", names));
    }

    private static Method method(Class<?> owner, String official, String srg, Class<?>... args)
            throws NoSuchMethodException {
        try {
            Method method = owner.getDeclaredMethod(official, args);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException ignored) {
            Method method = owner.getDeclaredMethod(srg, args);
            method.setAccessible(true);
            return method;
        }
    }
}
