package com.example.examplemod.item;

import com.example.examplemod.ModEntities;
import com.example.examplemod.entity.MiniSeriesDrone;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class MiniDroneItem extends AbstractDroneItem {
    public MiniDroneItem(Properties properties) { super(properties); }
    @Override protected MiniSeriesDrone createDrone(Level level, BlockPos pos, ItemStack stack) { return new MiniSeriesDrone(ModEntities.MINI_DRONE.get(), level); }
    @Override protected String seriesTranslationKey() { return "tooltip.bigchickendrone.mini_series"; }
    @Override protected String abilityTranslationKey() { return "tooltip.bigchickendrone.mini_ability"; }
}
