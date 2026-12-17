/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone;

import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.yjxhl.bigchickendrone.item.DroneRemoteControl;
import com.yjxhl.bigchickendrone.server.DroneLinkService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.UUID;
import java.util.function.Supplier;
import net.minecraftforge.network.NetworkEvent;

/** The client sends intent only; flight, ownership, links and collisions are validated by the server. */
public final class ModNetwork {
    private static final String PROTOCOL = "2";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(BigChickenDroneMod.MODID, "main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    // --- Client -> server intelligent flight / settings commands ---
    public static final int CMD_STOP_AUTO = 0;
    public static final int CMD_TRACK_FOLLOW = 1;
    public static final int CMD_TRACK_ORBIT = 2;
    public static final int CMD_TRACK_ZOOM_IN = 3;
    public static final int CMD_TRACK_ZOOM_OUT = 4;
    public static final int CMD_POI_ORBIT = 5;
    public static final int CMD_WAYPOINT_ADD = 6;
    public static final int CMD_WAYPOINT_START = 7;
    public static final int CMD_WAYPOINT_CLEAR = 8;
    public static final int CMD_QUICK_DRONIE = 9;
    public static final int CMD_QUICK_PULLBACK = 10;
    public static final int CMD_QUICK_ORBIT = 11;
    public static final int CMD_QUICK_HELIX = 12;
    public static final int CMD_CRUISE_TOGGLE = 13;
    public static final int CMD_SET_APAS = 14;
    public static final int CMD_SET_FLIGHT_MODE = 15;

    // --- Server -> client one-shot commands ---
    public static final int CLIENT_AUTO_PHOTO = 0;

    private ModNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(ControlPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ControlPacket::encode).decoder(ControlPacket::new)
                .consumerMainThread(ControlPacket::handle).add();
        CHANNEL.messageBuilder(ActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ActionPacket::encode).decoder(ActionPacket::new)
                .consumerMainThread(ActionPacket::handle).add();
        CHANNEL.messageBuilder(LinkPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(LinkPacket::encode).decoder(LinkPacket::new)
                .consumerMainThread(LinkPacket::handle).add();
        CHANNEL.messageBuilder(CommandPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(CommandPacket::encode).decoder(CommandPacket::new)
                .consumerMainThread(CommandPacket::handle).add();
        CHANNEL.messageBuilder(ClientCommandPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ClientCommandPacket::encode).decoder(ClientCommandPacket::new)
                .consumerMainThread(ClientCommandPacket::handle).add();
    }

    public record ControlPacket(UUID droneId, int inputMask, float yaw) {
        private void encode(FriendlyByteBuf buffer) {
            buffer.writeUUID(droneId);
            buffer.writeByte(inputMask);
            buffer.writeFloat(yaw);
        }

        private ControlPacket(FriendlyByteBuf buffer) {
            this(buffer.readUUID(), buffer.readByte(), buffer.readFloat());
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            ServerPlayer player = contextSupplier.get().getSender();
            if (player != null) {
                Entity entity = player.serverLevel().getEntity(droneId);
                if (entity instanceof AbstractDroneEntity drone && drone.canControl(player)
                        && drone.horizontalDistanceToSqr(player) <= drone.getControlRange() * drone.getControlRange()
                        && droneId.equals(DroneRemoteControl.getPairedDroneId(DroneRemoteControl.findHeldRemote(player)))) {
                    drone.setController(player.getUUID(), inputMask, yaw);
                }
            }
        }
    }

    public record ActionPacket(UUID droneId, Action action) {
        public enum Action { RETURN_HOME, HOVER, CYCLE_MODE }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeUUID(droneId);
            buffer.writeEnum(action);
        }

        private ActionPacket(FriendlyByteBuf buffer) {
            this(buffer.readUUID(), buffer.readEnum(Action.class));
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            ServerPlayer player = contextSupplier.get().getSender();
            if (player == null) return;
            AbstractDroneEntity drone = pairedDrone(player, droneId);
            if (drone == null) return;
            switch (action) {
                case RETURN_HOME -> {
                    boolean wasReturning = drone.isReturningHome();
                    boolean wasLanding = wasReturning && drone.getRthReason() == AbstractDroneEntity.RthReason.LANDING;
                    drone.returnHome();
                    if (wasReturning && !drone.isReturningHome()) {
                        player.displayClientMessage(Component.translatable(wasLanding
                                ? "message.bigchickendrone.landing_cancelled"
                                : "message.bigchickendrone.rth_cancelled"), true);
                    }
                }
                case HOVER -> drone.stopFlying();
                case CYCLE_MODE -> {
                    AbstractDroneEntity.FlightMode mode = drone.cycleFlightMode();
                    player.displayClientMessage(Component.translatable("message.bigchickendrone.flight_mode_set",
                            Component.translatable(mode.translationKey())), true);
                }
            }
        }
    }

    /** Generic intelligent flight / settings command with optional position payload. */
    public record CommandPacket(UUID droneId, int command, double x, double y, double z) {
        public CommandPacket(UUID droneId, int command) { this(droneId, command, 0, 0, 0); }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeUUID(droneId);
            buffer.writeVarInt(command);
            buffer.writeDouble(x);
            buffer.writeDouble(y);
            buffer.writeDouble(z);
        }

        private CommandPacket(FriendlyByteBuf buffer) {
            this(buffer.readUUID(), buffer.readVarInt(), buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            ServerPlayer player = contextSupplier.get().getSender();
            if (player == null) return;
            AbstractDroneEntity drone = pairedDrone(player, droneId);
            if (drone == null) return;
            Component message = drone.handleCommand(player, command, x, y, z);
            if (message != null) player.displayClientMessage(message, true);
        }
    }

    /** Server -> client one-shot actions (currently used to take a photo on waypoint arrival). */
    public record ClientCommandPacket(UUID droneId, int command) {
        private void encode(FriendlyByteBuf buffer) {
            buffer.writeUUID(droneId);
            buffer.writeVarInt(command);
        }

        private ClientCommandPacket(FriendlyByteBuf buffer) {
            this(buffer.readUUID(), buffer.readVarInt());
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            NetworkEvent.Context context = contextSupplier.get();
            UUID id = droneId;
            int command = this.command;
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> com.yjxhl.bigchickendrone.client.ClientCommands.handle(id, command)));
        }
    }

    private static AbstractDroneEntity pairedDrone(ServerPlayer player, UUID droneId) {
        Entity entity = player.serverLevel().getEntity(droneId);
        if (!(entity instanceof AbstractDroneEntity drone) || !drone.canControl(player)
                || drone.horizontalDistanceToSqr(player) > drone.getControlRange() * drone.getControlRange()) {
            return null;
        }
        ItemStack remote = DroneRemoteControl.findHeldRemote(player);
        if (remote.isEmpty() || !drone.getUUID().equals(DroneRemoteControl.getPairedDroneId(remote))) return null;
        return drone;
    }

    /** The client opened/closed the drone camera or moved its chunk cache to the drone. */
    public record LinkPacket(UUID droneId, boolean active, int centerX, int centerZ) {
        public LinkPacket(UUID droneId, boolean active) { this(droneId, active, Integer.MIN_VALUE, Integer.MIN_VALUE); }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeUUID(droneId);
            buffer.writeBoolean(active);
            if (active) {
                buffer.writeVarInt(centerX);
                buffer.writeVarInt(centerZ);
            }
        }

        private LinkPacket(FriendlyByteBuf buffer) {
            this(buffer.readUUID(), buffer.readBoolean(),
                    buffer.isReadable() ? buffer.readVarInt() : 0,
                    buffer.isReadable() ? buffer.readVarInt() : 0);
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            ServerPlayer player = contextSupplier.get().getSender();
            if (player == null) return;
            if (!active) {
                DroneLinkService.setViewing(player, droneId, false);
                return;
            }
            Entity entity = player.serverLevel().getEntity(droneId);
            if (!(entity instanceof AbstractDroneEntity drone) || drone.getBatteryLevel() <= 0) return;
            ItemStack remote = DroneRemoteControl.findHeldRemote(player);
            if (remote.isEmpty() || !droneId.equals(DroneRemoteControl.getPairedDroneId(remote))) return;
            if (!drone.canControl(player)) return;
            if (drone.horizontalDistanceToSqr(player) > drone.getControlRange() * drone.getControlRange()) return;
            if (centerX == Integer.MIN_VALUE && centerZ == Integer.MIN_VALUE) {
                DroneLinkService.setViewing(player, droneId, true);
            } else {
                DroneLinkService.setViewing(player, drone, centerX, centerZ);
            }
        }
    }
}
