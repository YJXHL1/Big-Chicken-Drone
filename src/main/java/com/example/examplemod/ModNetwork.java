package com.example.examplemod;

import com.example.examplemod.entity.AbstractDroneEntity;
import com.example.examplemod.item.DroneRemoteControl;
import com.example.examplemod.server.DroneLinkService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraftforge.network.NetworkEvent;

/** The client sends intent only; flight, ownership and collisions are validated by the server. */
public final class ModNetwork {
    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(ExampleMod.MODID, "main"),
            () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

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
        public enum Action { ABILITY, RETURN_HOME, HOVER }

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
            Entity entity = player.serverLevel().getEntity(droneId);
            if (!(entity instanceof AbstractDroneEntity drone) || !drone.canControl(player)
                    || drone.horizontalDistanceToSqr(player) > drone.getControlRange() * drone.getControlRange()) return;
            ItemStack remote = DroneRemoteControl.findHeldRemote(player);
            if (remote.isEmpty() || !drone.getUUID().equals(DroneRemoteControl.getPairedDroneId(remote))) return;
            switch (action) {
                case ABILITY -> DroneRemoteControl.activateAbility(player, remote, drone);
                case RETURN_HOME -> drone.returnHome();
                case HOVER -> drone.stopFlying();
            }
        }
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
            if (!(entity instanceof AbstractDroneEntity drone) || drone.isCrashed()) return;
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
