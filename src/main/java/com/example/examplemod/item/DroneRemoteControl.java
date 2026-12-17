package com.example.examplemod.item;

import com.example.examplemod.entity.AbstractDroneEntity;
import com.example.examplemod.entity.MavicSeriesDrone;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

public class DroneRemoteControl extends Item {
    public DroneRemoteControl(Item.Properties properties) { super(properties); }

    @Override
    public void initializeClient(java.util.function.Consumer<net.minecraftforge.client.extensions.common.IClientItemExtensions> consumer) {
        consumer.accept(new net.minecraftforge.client.extensions.common.IClientItemExtensions() {
            private net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer renderer;
            @Override public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (renderer == null) renderer = new com.example.examplemod.client.camera.RemoteModelRenderer();
                return renderer;
            }
        });
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide) {
            UUID droneId = getPairedDroneId(stack);
            Entity entity = droneId == null ? null : level.getServer().getLevel(player.level().dimension()).getEntity(droneId);
            if (!(entity instanceof AbstractDroneEntity drone)) {
                player.displayClientMessage(Component.translatable("message.bigchickendrone.not_paired"), true);
            } else if (!drone.canControl(player)) {
                player.displayClientMessage(Component.translatable("message.bigchickendrone.not_owner"), true);
            } else if (player.isShiftKeyDown()) {
                drone.returnHome();
                player.displayClientMessage(Component.translatable("message.bigchickendrone.returning"), true);
            } else {
                activateAbility(player, stack, drone);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    public static void activateAbility(Player player, ItemStack remote, AbstractDroneEntity drone) {
        if (drone.isCrashed() || drone.getBatteryLevel() <= 0) {
            player.displayClientMessage(Component.translatable("message.bigchickendrone.unavailable"), true);
            return;
        }
        if (drone instanceof MavicSeriesDrone mavic && mavic.getStealthCooldown() > 0) {
            player.displayClientMessage(Component.translatable("message.bigchickendrone.cooldown",
                    (mavic.getStealthCooldown() + 19) / 20), true);
            return;
        }
        drone.performSpecialAbility();
        player.displayClientMessage(Component.translatable("message.bigchickendrone.ability_used",
                Component.translatable(drone.getType().getDescriptionId())), true);
    }

    public void pairWithDrone(ItemStack stack, AbstractDroneEntity drone) {
        CompoundTag tag = stack.getOrCreateTag();
        tag.putUUID("PairedDroneUUID", drone.getUUID());
        tag.putString("DroneSeries", drone.getSeries().name());
    }

    @Nullable
    public static UUID getPairedDroneId(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        return tag != null && tag.hasUUID("PairedDroneUUID") ? tag.getUUID("PairedDroneUUID") : null;
    }

    public static ItemStack findHeldRemote(Player player) {
        if (player.getMainHandItem().getItem() instanceof DroneRemoteControl) return player.getMainHandItem();
        if (player.getOffhandItem().getItem() instanceof DroneRemoteControl) return player.getOffhandItem();
        return ItemStack.EMPTY;
    }

    @Nullable
    public static String getPairedDroneSeries(ItemStack stack) {
        return stack.hasTag() && stack.getTag().contains("DroneSeries") ? stack.getTag().getString("DroneSeries") : null;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.bigchickendrone.pair").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.bigchickendrone.movement").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.bigchickendrone.actions").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.bigchickendrone.apas").withStyle(ChatFormatting.GREEN));
        if (getPairedDroneId(stack) != null) tooltip.add(Component.translatable("tooltip.bigchickendrone.paired").withStyle(ChatFormatting.GOLD));
    }
}
