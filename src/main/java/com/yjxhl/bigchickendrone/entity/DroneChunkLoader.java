/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.entity;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;

import java.util.Comparator;
import java.util.UUID;

/**
 * Keeps the chunks around a flying (or actively linked) drone loaded with a non-persistent
 * region ticket. The ticket lives in memory only: when the drone stops flying, crashes,
 * is recovered or the level is saved/closed, nothing is left behind.
 *
 * <p>Radius is measured in chunks from the drone's chunk (1 = 3x3, 2 = 5x5). A drone that is
 * paired with an online pilot inside link range uses {@link #LINK_RADIUS} so the server can
 * stream terrain to the pilot's drone view.</p>
 */
public final class DroneChunkLoader {
    /** Chunks kept loaded around a linked drone (3 = 7x7); also the drone-camera stream radius. */
    public static final int LINK_RADIUS = 3;
    /** Custom, non-persistent ticket type keyed by drone UUID. */
    public static final TicketType<UUID> DRONE_TICKET =
            TicketType.create("bigchickendrone:drone", Comparator.comparing(UUID::toString));

    private DroneChunkLoader() {
    }

    public static int baseRadius(AbstractDroneEntity drone) {
        return drone.getSeries() == AbstractDroneEntity.DroneSeries.EAGLE_MAVIC ? 2 : 1;
    }

    /** Called every server tick; the cheap linked check catches chunk crossings immediately. */
    public static void tick(AbstractDroneEntity drone) {
        if (!(drone.level() instanceof ServerLevel server)) return;
        update(server, drone);
    }

    public static void update(ServerLevel server, AbstractDroneEntity drone) {
        int desired = desiredRadius(server, drone);
        if (desired <= 0) {
            release(server, drone);
            return;
        }
        ChunkPos pos = drone.chunkPosition();
        // A region ticket already covers the surrounding chunks. Refresh it only after
        // the drone leaves that region, not whenever `desired` changes between 1, 2 and 3.
        // Repeatedly adding/removing the same ticket every tick resets its timeout and
        // creates needless chunk-ticket churn on slower machines.
        long previousChunk = drone.chunkTicketChunk();
        if (drone.chunkTicketRadius() == 2 && previousChunk == pos.toLong()) return;
        // addRegionTicket uses FULL(33) - distance. Radius two therefore gives
        // level 31 at the centre: a full, entity-ticking chunk (as /forceload).
        int ticketRadius = 2;
        server.getChunkSource().addRegionTicket(DRONE_TICKET, pos, ticketRadius, drone.getUUID(), true);
        // Promote the newly-issued ticket immediately, before vanilla's entity manager
        // can classify the destination as hidden and save/unload the drone.
        try {
            var runUpdates = declaredMethod(server.getChunkSource().getClass(),
                    "runDistanceManagerUpdates", "m_8489_");
            runUpdates.setAccessible(true);
            runUpdates.invoke(server.getChunkSource());
        } catch (ReflectiveOperationException exception) {
            BigChickenDroneMod.LOGGER.warn("Unable to promote drone chunk ticket", exception);
        }
        if (previousChunk != Long.MIN_VALUE) {
            server.getChunkSource().removeRegionTicket(DRONE_TICKET,
                    new ChunkPos(previousChunk), ticketRadius, drone.getUUID(), true);
        }
        drone.setChunkTicket(ticketRadius, pos.toLong());
        if (BigChickenDroneMod.LOGGER.isDebugEnabled()) {
            BigChickenDroneMod.LOGGER.debug("BCD_CHUNK_TICKET drone={} chunk=[{}, {}] detail={}",
                    drone.getSeries(), pos.x, pos.z, ticketDebug(server, pos.toLong()));
        }
    }

    public static void release(ServerLevel server, AbstractDroneEntity drone) {
        int radius = drone.chunkTicketRadius();
        if (radius <= 0) return;
        long chunk = drone.chunkTicketChunk();
        server.getChunkSource().removeRegionTicket(DRONE_TICKET,
                new ChunkPos(chunk), radius, drone.getUUID(), true);
        drone.setChunkTicket(-1, Long.MIN_VALUE);
    }

    private static java.lang.reflect.Method declaredMethod(Class<?> owner, String official, String srg,
                                                            Class<?>... arguments) throws NoSuchMethodException {
        try {
            return owner.getDeclaredMethod(official, arguments);
        } catch (NoSuchMethodException ignored) {
            return owner.getDeclaredMethod(srg, arguments);
        }
    }

    public static String ticketDebug(ServerLevel server, long chunk) {
        try {
            var manager = server.getChunkSource().chunkMap.getDistanceManager();
            Class<?> owner = manager.getClass();
            while (owner != null) {
                try {
                    var method = declaredMethod(owner, "getTicketDebugString", "m_140838_", long.class);
                    method.setAccessible(true);
                    return String.valueOf(method.invoke(manager, chunk))
                            + " entityTicking=" + manager.inEntityTickingRange(chunk)
                            + " positionTicking=" + server.getChunkSource().isPositionTicking(chunk);
                } catch (NoSuchMethodException ignored) {
                    owner = owner.getSuperclass();
                }
            }
            return "ticket debug unavailable";
        } catch (ReflectiveOperationException exception) {
            return exception.toString();
        }
    }

    private static int desiredRadius(ServerLevel server, AbstractDroneEntity drone) {
        boolean flying = drone.hasActiveFlight() || drone.isFalling();
        boolean linked = isLinked(server, drone);
        if (!flying && !linked) return -1;
        int base = baseRadius(drone);
        return linked ? Math.max(base, LINK_RADIUS) : base;
    }

    /** True when an online pilot holds the paired remote and is inside link range. */
    private static boolean isLinked(ServerLevel server, AbstractDroneEntity drone) {
        if (server.getServer() == null) return false;
        double range = drone.getControlRange();
        double rangeSqr = range * range;
        for (ServerPlayer player : server.getServer().getPlayerList().getPlayers()) {
            if (player.level() != server) continue;
            ItemStack remote = DroneRemoteControl.findHeldRemote(player);
            if (remote.isEmpty()) continue;
            if (drone.getUUID().equals(DroneRemoteControl.getPairedDroneId(remote))
                    && drone.horizontalDistanceToSqr(player) <= rangeSqr) return true;
        }
        return false;
    }
}
