/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.item;

import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

public abstract class AbstractDroneItem extends Item {
    protected AbstractDroneItem(Properties properties) { super(properties); }
    protected abstract AbstractDroneEntity createDrone(Level level, BlockPos pos, ItemStack stack);
    protected abstract String seriesTranslationKey();

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (context.getPlayer() == null) return InteractionResult.FAIL;

        BlockPos spawnPos = context.getClickedPos().relative(context.getClickedFace());
        ItemStack stack = context.getItemInHand();
        AbstractDroneEntity drone = createDrone(level, spawnPos, stack);
        drone.setPos(spawnPos.getX() + 0.5, spawnPos.getY() + 0.15, spawnPos.getZ() + 0.5);
        drone.setOwner(context.getPlayer().getUUID());
        if (stack.hasTag()) drone.restoreStateFromStack(stack.getTag());
        drone.setHomePos(spawnPos);
        drone.setYRot(context.getPlayer().getYRot());
        if (!level.noCollision(drone, drone.getBoundingBox())) return InteractionResult.FAIL;
        if (!level.addFreshEntity(drone)) return InteractionResult.FAIL;
        if (!context.getPlayer().isCreative()) stack.shrink(1);
        level.playSound(null, spawnPos, net.minecraft.sounds.SoundEvents.ARMOR_EQUIP_ELYTRA,
                net.minecraft.sounds.SoundSource.NEUTRAL, 1, 1);
        return InteractionResult.CONSUME;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable(seriesTranslationKey()).withStyle(ChatFormatting.GOLD));
        tooltip.add(Component.translatable("tooltip.bigchickendrone.flight_modes").withStyle(ChatFormatting.YELLOW));
        tooltip.add(Component.translatable("tooltip.bigchickendrone.apas").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.translatable("tooltip.bigchickendrone.collision").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.bigchickendrone.place").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.bigchickendrone.recover").withStyle(ChatFormatting.GRAY));
        if (stack.hasTag()) {
            CompoundTag tag = stack.getTag();
            tooltip.add(Component.translatable("tooltip.bigchickendrone.battery", tag.getInt("BatteryLevel")).withStyle(ChatFormatting.GREEN));
            tooltip.add(Component.translatable("tooltip.bigchickendrone.damage", tag.getInt("DamageLevel")).withStyle(ChatFormatting.RED));
        }
    }
}
