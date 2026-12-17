/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.item;

import com.yjxhl.bigchickendrone.ModEntities;
import com.yjxhl.bigchickendrone.entity.MavicSeriesDrone;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class MavicDroneItem extends AbstractDroneItem {
    public MavicDroneItem(Properties properties) { super(properties); }
    @Override protected MavicSeriesDrone createDrone(Level level, BlockPos pos, ItemStack stack) { return new MavicSeriesDrone(ModEntities.MAVIC_DRONE.get(), level); }
    @Override protected String seriesTranslationKey() { return "tooltip.bigchickendrone.mavic_series"; }
}
