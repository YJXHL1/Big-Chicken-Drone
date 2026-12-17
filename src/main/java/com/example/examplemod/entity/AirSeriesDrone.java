package com.example.examplemod.entity;

import com.example.examplemod.ModItems;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class AirSeriesDrone extends AbstractDroneEntity {
    public AirSeriesDrone(EntityType<? extends Mob> entityType, Level level) {
        super(entityType, level);
        this.flightTime = 1800;
        this.maxSpeed = 0.6f;
        this.cameraQuality = 2000;
        this.hasObstacleAvoidance = true;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 25)
                .add(Attributes.FLYING_SPEED, 0.6).add(Attributes.MOVEMENT_SPEED, 0.4).add(Attributes.ARMOR, 4);
    }

    @Override public DroneSeries getSeries() { return DroneSeries.KESTREL_AIR; }

    @Override
    public ItemStack getDroneItemStack() {
        ItemStack stack = new ItemStack(ModItems.AIR_DRONE_ITEM.get());
        writeStateToStack(stack);
        return stack;
    }
}
