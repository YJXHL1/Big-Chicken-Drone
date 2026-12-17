package com.example.examplemod.entity;

import com.example.examplemod.ModItems;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class MavicSeriesDrone extends AbstractDroneEntity {
    private static final EntityDataAccessor<Integer> STEALTH_TICKS = SynchedEntityData.defineId(MavicSeriesDrone.class, EntityDataSerializers.INT);
    private int stealthCooldown;

    public MavicSeriesDrone(EntityType<? extends Mob> entityType, Level level) {
        super(entityType, level);
        this.flightTime = 3000;
        this.maxSpeed = 0.8f;
        this.cameraQuality = 4800;
        this.hasObstacleAvoidance = true;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 40)
                .add(Attributes.FLYING_SPEED, 0.8).add(Attributes.MOVEMENT_SPEED, 0.5)
                .add(Attributes.ARMOR, 8).add(Attributes.KNOCKBACK_RESISTANCE, 0.5);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(STEALTH_TICKS, 0);
    }

    @Override public DroneSeries getSeries() { return DroneSeries.EAGLE_MAVIC; }

    @Override
    public ItemStack getDroneItemStack() {
        ItemStack stack = new ItemStack(ModItems.MAVIC_DRONE_ITEM.get());
        writeStateToStack(stack);
        return stack;
    }

    @Override
    public void performSpecialAbility() {
        if (isCrashed() || getBatteryLevel() < 30 || stealthCooldown > 0 || this.level().isClientSide) return;
        chargeBattery(-30);
        this.entityData.set(STEALTH_TICKS, 400);
        this.stealthCooldown = 600;
        this.playSound(SoundEvents.BEACON_ACTIVATE, 1, 0.5f);
    }

    @Override
    public void tick() {
        super.tick();
        int remaining = this.entityData.get(STEALTH_TICKS);
        if (!this.level().isClientSide) {
            if (stealthCooldown > 0) stealthCooldown--;
            if (remaining > 0) {
                this.entityData.set(STEALTH_TICKS, remaining - 1);
                if (remaining % 100 == 0) chargeBattery(-1);
                if (remaining == 1) this.playSound(SoundEvents.BEACON_DEACTIVATE, 1, 0.5f);
            }
        } else if (remaining > 0 && this.tickCount % 5 == 0) {
            this.level().addParticle(ParticleTypes.ASH, getX(), getY(), getZ(), 0, 0.02, 0);
        }
    }

    public boolean isStealthModeActive() { return this.entityData.get(STEALTH_TICKS) > 0; }
    public int getStealthCooldown() { return stealthCooldown; }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("StealthTicks", this.entityData.get(STEALTH_TICKS));
        tag.putInt("StealthCooldown", stealthCooldown);
    }
    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        this.entityData.set(STEALTH_TICKS, tag.getInt("StealthTicks"));
        stealthCooldown = tag.getInt("StealthCooldown");
    }
}
