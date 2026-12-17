/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone;

import com.yjxhl.bigchickendrone.entity.*;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

@Mod.EventBusSubscriber(modid = BigChickenDroneMod.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public class ModEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, BigChickenDroneMod.MODID);

    // 注册三个系列的无人机实体
    public static final RegistryObject<EntityType<MiniSeriesDrone>> MINI_DRONE =
            ENTITIES.register("mini_drone",
                    () -> EntityType.Builder.<MiniSeriesDrone>of(MiniSeriesDrone::new, MobCategory.MISC)
                            .sized(0.6f, 0.2f)  // 麻雀系列最小
                            .clientTrackingRange(32)
                            .build("bigchickendrone:mini_drone"));

    public static final RegistryObject<EntityType<AirSeriesDrone>> AIR_DRONE =
            ENTITIES.register("air_drone",
                    () -> EntityType.Builder.<AirSeriesDrone>of(AirSeriesDrone::new, MobCategory.MISC)
                            .sized(0.8f, 0.3f)  // 红隼系列中等
                            .clientTrackingRange(32)
                            .build("bigchickendrone:air_drone"));

    public static final RegistryObject<EntityType<MavicSeriesDrone>> MAVIC_DRONE =
            ENTITIES.register("mavic_drone",
                    () -> EntityType.Builder.<MavicSeriesDrone>of(MavicSeriesDrone::new, MobCategory.MISC)
                            .sized(1.0f, 0.4f)  // 天鹰系列最大
                            .clientTrackingRange(32)
                            .build("bigchickendrone:mavic_drone"));
    @SubscribeEvent
    public static void registerAttributes(EntityAttributeCreationEvent event) {
        event.put(ModEntities.MINI_DRONE.get(), MiniSeriesDrone.createAttributes().build());
        event.put(ModEntities.AIR_DRONE.get(), AirSeriesDrone.createAttributes().build());
        event.put(ModEntities.MAVIC_DRONE.get(), MavicSeriesDrone.createAttributes().build());
    }
}