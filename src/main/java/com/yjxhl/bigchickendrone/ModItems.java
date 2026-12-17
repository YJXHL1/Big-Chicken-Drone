/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone;

import com.yjxhl.bigchickendrone.item.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public class ModItems {
    // 注册物品
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, BigChickenDroneMod.MODID);

    // 注册创造模式标签页
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, BigChickenDroneMod.MODID); // 修复这里

    // 注册三个系列的无人机物品
    public static final RegistryObject<Item> MINI_DRONE_ITEM =
            ITEMS.register("mini_drone_item",
                    () -> new MiniDroneItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<Item> AIR_DRONE_ITEM =
            ITEMS.register("air_drone_item",
                    () -> new AirDroneItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<Item> MAVIC_DRONE_ITEM =
            ITEMS.register("mavic_drone_item",
                    () -> new MavicDroneItem(new Item.Properties().stacksTo(1)));

    // 维修工具
    public static final RegistryObject<Item> DRONE_REPAIR_KIT =
            ITEMS.register("drone_repair_kit",
                    () -> new Item(new Item.Properties().stacksTo(16)));

    public static final RegistryObject<Item> ADVANCED_REPAIR_KIT =
            ITEMS.register("advanced_repair_kit",
                    () -> new Item(new Item.Properties().stacksTo(8)));

    // 电池
    public static final RegistryObject<Item> DRONE_BATTERY =
            ITEMS.register("drone_battery",
                    () -> new Item(new Item.Properties().stacksTo(4)));

    // 高级电池
    public static final RegistryObject<Item> ADVANCED_BATTERY =
            ITEMS.register("advanced_battery",
                    () -> new Item(new Item.Properties().stacksTo(2)));

    // 遥控器
    public static final RegistryObject<Item> DRONE_REMOTE_CONTROL =
            ITEMS.register("drone_remote_control",
                    () -> new DroneRemoteControl(new Item.Properties().stacksTo(1)));

    // 注册创造模式标签页
    public static final RegistryObject<CreativeModeTab> DRONE_TAB = CREATIVE_MODE_TABS.register("drone_tab",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.bigchickendrone")) // 确保在zh_cn.json里有对应翻译
                    .icon(() -> new ItemStack(MAVIC_DRONE_ITEM.get()))
                    .displayItems((parameters, output) -> {
                        // 无人机系列
                        output.accept(MINI_DRONE_ITEM.get());
                        output.accept(AIR_DRONE_ITEM.get());
                        output.accept(MAVIC_DRONE_ITEM.get());

                        // 配件
                        output.accept(DRONE_REPAIR_KIT.get());
                        output.accept(ADVANCED_REPAIR_KIT.get());
                        output.accept(DRONE_BATTERY.get());
                        output.accept(ADVANCED_BATTERY.get());
                        
                        // 遥控器
                        output.accept(DRONE_REMOTE_CONTROL.get());
                    })
                    .build());

    // 注册方法，在主类中被调用
    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
        CREATIVE_MODE_TABS.register(eventBus); // 注册创造模式标签页的DeferredRegister
    }
}