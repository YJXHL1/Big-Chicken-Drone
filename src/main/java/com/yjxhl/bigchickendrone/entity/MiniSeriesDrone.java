/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.entity;

import com.yjxhl.bigchickendrone.ModItems;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class MiniSeriesDrone extends AbstractDroneEntity {
    public MiniSeriesDrone(EntityType<? extends Mob> entityType, Level level) {
        super(entityType, level);
        this.flightTime = 1200;
        this.maxSpeed = 0.4f;
        this.cameraQuality = 1200;
        this.hasObstacleAvoidance = true;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 15)
                .add(Attributes.FLYING_SPEED, 0.4).add(Attributes.MOVEMENT_SPEED, 0.3).add(Attributes.ARMOR, 2);
    }

    @Override public DroneSeries getSeries() { return DroneSeries.SPARROW_MINI; }

    @Override
    public ItemStack getDroneItemStack() {
        ItemStack stack = new ItemStack(ModItems.MINI_DRONE_ITEM.get());
        writeStateToStack(stack);
        return stack;
    }
}
