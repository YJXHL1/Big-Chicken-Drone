package com.example.examplemod.item;

import com.example.examplemod.ModEntities;
import com.example.examplemod.entity.AirSeriesDrone;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class AirDroneItem extends AbstractDroneItem {
    public AirDroneItem(Properties properties) { super(properties); }
    @Override protected AirSeriesDrone createDrone(Level level, BlockPos pos, ItemStack stack) { return new AirSeriesDrone(ModEntities.AIR_DRONE.get(), level); }
    @Override protected String seriesTranslationKey() { return "tooltip.bigchickendrone.air_series"; }
    @Override protected String abilityTranslationKey() { return "tooltip.bigchickendrone.air_ability"; }
}
