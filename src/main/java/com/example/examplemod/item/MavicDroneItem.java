package com.example.examplemod.item;

import com.example.examplemod.ModEntities;
import com.example.examplemod.entity.MavicSeriesDrone;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class MavicDroneItem extends AbstractDroneItem {
    public MavicDroneItem(Properties properties) { super(properties); }
    @Override protected MavicSeriesDrone createDrone(Level level, BlockPos pos, ItemStack stack) { return new MavicSeriesDrone(ModEntities.MAVIC_DRONE.get(), level); }
    @Override protected String seriesTranslationKey() { return "tooltip.bigchickendrone.mavic_series"; }
    @Override protected String abilityTranslationKey() { return "tooltip.bigchickendrone.mavic_ability"; }
}
