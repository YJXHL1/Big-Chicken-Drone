/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.item;

import com.yjxhl.bigchickendrone.ModEntities;
import com.yjxhl.bigchickendrone.entity.AirSeriesDrone;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class AirDroneItem extends AbstractDroneItem {
    public AirDroneItem(Properties properties) { super(properties); }
    @Override protected AirSeriesDrone createDrone(Level level, BlockPos pos, ItemStack stack) { return new AirSeriesDrone(ModEntities.AIR_DRONE.get(), level); }
    @Override protected String seriesTranslationKey() { return "tooltip.bigchickendrone.air_series"; }
}
