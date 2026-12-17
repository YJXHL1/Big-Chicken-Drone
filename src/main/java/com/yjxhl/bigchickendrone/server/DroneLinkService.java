/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.server;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.entity.DroneChunkLoader;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkHooks;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * "O4 link" relay. Vanilla only tracks entities and streams chunks within
 * {@code min(clientTrackingRange, viewDistance) * 16} blocks (at most 512), which is shorter than the
 * DJI O4/O4+ scaled range (640 / 960 blocks). While a pilot is looking through the drone camera far
 * from the drone, this service streams the drone's own 7x7 chunk neighbourhood and, if vanilla is not
 * tracking the drone, sends the spawn / teleport / entity-data packets itself. Everything is removed
 * again as soon as the camera is closed, the link is lost or the player leaves.
 *
 * <p>This is a gameplay relay built on ordinary Minecraft packets; it is not a radio link.</p>
 */
@Mod.EventBusSubscriber(modid = BigChickenDroneMod.MODID)
public final class DroneLinkService {
    /** Radius of chunks streamed around the drone while its camera is in use (3 = 7x7). */
    public static final int STREAM_RADIUS = 3;
    private static final class Session {
        final UUID droneId;
        final ChunkPos initialChunk;
        AbstractDroneEntity trackedDrone;
        int entityId;
        boolean manualEntity;
        final Set<Long> sentChunks = new HashSet<>();
        long clientCenter = Long.MIN_VALUE;
        ChunkPos lastChunk;
        int ticks;

        Session(UUID droneId, int entityId, ChunkPos initialChunk, AbstractDroneEntity trackedDrone) {
            this.droneId = droneId;
            this.trackedDrone = trackedDrone;
            this.entityId = entityId;
            this.initialChunk = initialChunk;
            this.lastChunk = initialChunk;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private DroneLinkService() {
    }

    /** Called from the network thread handler when the client opens/closes the drone camera view. */
    public static void setViewing(ServerPlayer player, UUID droneId, boolean active) {
        if (!active) {
            Session session = SESSIONS.remove(player.getUUID());
            if (session != null) endSession(player, session, true);
            return;
        }
        Entity entity = player.serverLevel().getEntity(droneId);
        Session existing = SESSIONS.get(player.getUUID());
        // A heartbeat can arrive in the same tick as an entity-section hand-off. Reuse
        // the server-side session reference instead of rejecting the already paired link.
        if (!(entity instanceof AbstractDroneEntity) && existing != null
                && existing.droneId.equals(droneId) && existing.trackedDrone != null
                && !existing.trackedDrone.isRemoved()) entity = existing.trackedDrone;
        if (!(entity instanceof AbstractDroneEntity drone)) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || !session.droneId.equals(droneId)) {
            if (session != null) endSession(player, session, true);
            session = new Session(droneId, drone.getId(), drone.chunkPosition(), drone);
            SESSIONS.put(player.getUUID(), session);
        }
    }

    /** Network heartbeat after the server has already validated the pairing and range. */
    public static void setViewing(ServerPlayer player, AbstractDroneEntity drone, int centerX, int centerZ) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null || !session.droneId.equals(drone.getUUID())) {
            if (session != null) endSession(player, session, true);
            session = new Session(drone.getUUID(), drone.getId(), drone.chunkPosition(), drone);
            SESSIONS.put(player.getUUID(), session);
        }
        session.trackedDrone = drone;
        long center = ChunkPos.asLong(centerX, centerZ);
        if (session.clientCenter != center) {
            // The client cache was not necessarily ready for chunks queued by an earlier tick.
            // A changed acknowledgement invalidates those optimistic send markers.
            session.clientCenter = center;
            session.sentChunks.clear();
            stream(player, drone, session);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SESSIONS.isEmpty()) return;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        Iterator<Map.Entry<UUID, Session>> iterator = SESSIONS.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Session> entry = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Session session = entry.getValue();
            if (player == null) {
                iterator.remove();
                continue;
            }
            Entity entity = player.serverLevel().getEntity(session.droneId);
            if (!(entity instanceof AbstractDroneEntity) && session.trackedDrone != null
                    && !session.trackedDrone.isRemoved()) entity = session.trackedDrone;
            if (!(entity instanceof AbstractDroneEntity drone) || drone.isRemoved()
                    || drone.getBatteryLevel() <= 0 || !linked(player, drone)) {
                if (Boolean.getBoolean("bcdLinkTest")) {
                    BigChickenDroneMod.LOGGER.info("BCD_LINK_SERVER_END drone={} exists={} removed={} pos={} crashed={} linked={} detail={}",
                            session.droneId, entity != null, session.trackedDrone != null && session.trackedDrone.isRemoved(),
                            session.trackedDrone == null ? "none" : session.trackedDrone.position(),
                            entity instanceof AbstractDroneEntity d && d.isCrashed(),
                            entity instanceof AbstractDroneEntity d && linked(player, d),
                            session.trackedDrone == null ? "none" : DroneChunkLoader.ticketDebug(
                                    player.serverLevel(), session.trackedDrone.chunkPosition().toLong()));
                }
                iterator.remove();
                endSession(player, session, true);
                continue;
            }
            session.trackedDrone = drone;
            // Refresh the in-memory ticket even during a chunk hand-off. The entity may
            // briefly be absent from the regular entity tick list while its new chunk loads.
            DroneChunkLoader.update(player.serverLevel(), drone);
            if (Boolean.getBoolean("bcdLinkTest") && session.ticks % 20 == 0) {
                BigChickenDroneMod.LOGGER.info("BCD_LINK_TICKET pos={} tracked={} detail={}", drone.position(),
                        !drone.isRemoved(), DroneChunkLoader.ticketDebug(player.serverLevel(), drone.chunkPosition().toLong()));
            }
            stream(player, drone, session);
            if (session.ticks % 200 == 0) BigChickenDroneMod.LOGGER.debug("BCD_LINK_SERVER drone={} pos={} chunks={} manual={} vanilla={}",
                    session.droneId, drone.position(), session.sentChunks.size(), session.manualEntity,
                    vanillaTracking(player, player.serverLevel(), drone.getId()));
        }
    }

    private static boolean linked(ServerPlayer player, AbstractDroneEntity drone) {
        ItemStack remote = DroneRemoteControl.findHeldRemote(player);
        if (remote.isEmpty() || !drone.getUUID().equals(DroneRemoteControl.getPairedDroneId(remote))) return false;
        return drone.horizontalDistanceToSqr(player) <= drone.getControlRange() * drone.getControlRange();
    }

    private static void stream(ServerPlayer player, AbstractDroneEntity drone, Session session) {
        ServerLevel level = player.serverLevel();
        ServerChunkCache cache = level.getChunkSource();
        session.ticks++;
        // Always relay this one entity while the camera is active. Relying on the private
        // TrackedEntity seenBy set is fragile during chunk hand-off: vanilla can report tracking
        // for a stale entry while the actual client has already discarded that chunk/entity.
        if (session.clientCenter == Long.MIN_VALUE || !session.manualEntity) {
            // Send entity state even while the client is moving its cache centre, so the
            // retained entity can catch up and acknowledge the new chunk on the next tick.
            if (session.ticks % 2 == 0) {
                if (!session.manualEntity) {
                    player.connection.send(NetworkHooks.getEntitySpawningPacket(drone));
                    session.entityId = drone.getId();
                    session.manualEntity = true;
                } else {
                    player.connection.send(new ClientboundTeleportEntityPacket(drone));
                }
                if (session.ticks % 20 == 0) sendData(player, drone);
            }
            return;
        }
        if (session.ticks % 2 == 0) {
            player.connection.send(new ClientboundTeleportEntityPacket(drone));
            if (session.ticks % 20 == 0) sendData(player, drone);
        }
        ChunkPos center = new ChunkPos(session.clientCenter);
        // Resolve the destination synchronously. It is already held by the drone ticket;
        // this also covers teleports that happen before that entity's next regular tick.
        cache.getChunk(center.x, center.z, net.minecraft.world.level.chunk.ChunkStatus.FULL, true);
        // A large teleport or fast flight can cross several chunks between server ticks. Stream
        // the intermediate chunk band as well, otherwise the client removes the just-spawned
        // drone because its new chunk is not yet present in ClientChunkCache.
        int minX = center.x - STREAM_RADIUS, maxX = center.x + STREAM_RADIUS;
        int minZ = center.z - STREAM_RADIUS, maxZ = center.z + STREAM_RADIUS;
        session.lastChunk = center;
        for (int cx = minX; cx <= maxX; cx++) {
            for (int cz = minZ; cz <= maxZ; cz++) {
                long key = ChunkPos.asLong(cx, cz);
                if (session.sentChunks.contains(key)) continue;
                LevelChunk chunk = cache.getChunkNow(cx, cz);
                if (chunk == null) continue;
                player.connection.send(new ClientboundLevelChunkWithLightPacket(chunk, cache.getLightEngine(), null, null));
                session.sentChunks.add(key);
            }
        }
        // Forget chunks that fell out of the 7x7 window so a long flight does not accumulate stale data.
        session.sentChunks.removeIf(key -> {
            int dx = ChunkPos.getX(key) - center.x, dz = ChunkPos.getZ(key) - center.z;
            // Keep a recent-flight margin; evicting an old chunk is safe, but immediately
            // forgetting the current chunk would also discard the manually relayed drone.
            if (Math.abs(dx) <= STREAM_RADIUS + 3 && Math.abs(dz) <= STREAM_RADIUS + 3) return false;
            player.connection.send(new net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket(
                    ChunkPos.getX(key), ChunkPos.getZ(key)));
            return true;
        });
    }

    private static void sendData(ServerPlayer player, AbstractDroneEntity drone) {
        var values = drone.getEntityData().getNonDefaultValues();
        if (values != null) player.connection.send(new ClientboundSetEntityDataPacket(drone.getId(), values));
    }

    private static void endSession(ServerPlayer player, Session session, boolean resendChunks) {
        if (session.manualEntity) {
            player.connection.send(new ClientboundRemoveEntitiesPacket(session.entityId));
        }
        // Vanilla retains ownership of the ordinary player chunk stream. On link exit the
        // client restores the cache centre and vanilla supplies any missing player chunks.
        // Do not manually replace those chunks: doing so can unload the operating player.
    }

    private static int serverViewDistance(ServerLevel level) {
        try {
            ChunkMap map = level.getChunkSource().chunkMap;
            Object value = field(ChunkMap.class, map, "viewDistance", "f_140126_").get(map);
            return value instanceof Integer i ? i : 6;
        } catch (ReflectiveOperationException e) {
            return 6;
        }
    }

    @SubscribeEvent
    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Session session = SESSIONS.remove(player.getUUID());
            if (session != null) endSession(player, session, false);
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            Session session = SESSIONS.remove(player.getUUID());
            if (session != null && session.manualEntity) {
                player.connection.send(new ClientboundRemoveEntitiesPacket(session.entityId));
            }
        }
    }

    /** True when vanilla's ChunkMap already tracks the drone for this player. */
    private static boolean vanillaTracking(ServerPlayer player, ServerLevel level, int entityId) {
        try {
            ChunkMap map = level.getChunkSource().chunkMap;
            Object entityMap = field(ChunkMap.class, map, "entityMap", "f_140150_").get(map);
            if (!(entityMap instanceof it.unimi.dsi.fastutil.ints.Int2ObjectMap<?> tracked)) return false;
            Object trackedEntity = tracked.get(entityId);
            if (trackedEntity == null) return false;
            Object seenBy = field(trackedEntity.getClass(), trackedEntity, "seenBy", "f_140475_").get(trackedEntity);
            return seenBy instanceof Set<?> set && set.contains(player.connection);
        } catch (ReflectiveOperationException e) {
            BigChickenDroneMod.LOGGER.warn("BCD_LINK_TRACKING_LOOKUP", e);
            return false;
        }
    }

    private static Field field(Class<?> owner, Object instance, String... names) throws NoSuchFieldException {
        // Fields are declared on the concrete TrackedEntity class in both official and SRG forms.
        for (String name : names) {
            try {
                Field f = owner.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(String.join("/", names));
    }
}
