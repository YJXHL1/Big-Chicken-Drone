package com.example.examplemod.entity;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import com.example.examplemod.ModItems;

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

    @Override
    public void performSpecialAbility() {
        if (isCrashed() || getBatteryLevel() < 10) return;
        chargeBattery(-10);
        Vec3 direction = this.getLookAngle();
        this.setDeltaMovement(direction.scale(0.9));
        if (this.level() instanceof ServerLevel server) {
            server.sendParticles(ParticleTypes.CLOUD, getX(), getY(), getZ(), 12, 0.2, 0.1, 0.2, 0.02);
        }
        this.playSound(SoundEvents.FIREWORK_ROCKET_LAUNCH, 0.5f, 1.5f);
    }
}
