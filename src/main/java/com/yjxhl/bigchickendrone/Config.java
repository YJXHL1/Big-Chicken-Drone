/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;

/** Server-authoritative flight and APAS settings. */
public final class Config {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    public static final ForgeConfigSpec.BooleanValue APAS_ENABLED = BUILDER
            .comment("Enable predictive obstacle sensing and automatic bypass for all drone series.")
            .define("apas.enabled", true);
    public static final ForgeConfigSpec.DoubleValue CONTROL_RANGE = BUILDER
            .comment("Hard cap for remote-control distance in blocks. 0 = automatic (use the series O4 range).",
                    "The series O4 range is a Minecraft block distance scaled from DJI's published O4/O4+",
                    "FCC range (1 km = 32 blocks): Mini 5 Pro / Air 3S 640 blocks, Mavic 4 Pro 960 blocks.",
                    "It is a gameplay limit, not a real radio link.")
            .defineInRange("remote.controlRange", 0.0, 0.0, 4096.0);
    public static final ForgeConfigSpec.DoubleValue O4_MINI_RANGE = BUILDER
            .comment("O4 link range for the Mini series in blocks. 0 = automatic (640).")
            .defineInRange("remote.o4MiniRange", 0.0, 0.0, 4096.0);
    public static final ForgeConfigSpec.DoubleValue O4_AIR_RANGE = BUILDER
            .comment("O4 link range for the Air series in blocks. 0 = automatic (640).")
            .defineInRange("remote.o4AirRange", 0.0, 0.0, 4096.0);
    public static final ForgeConfigSpec.DoubleValue O4_MAVIC_RANGE = BUILDER
            .comment("O4+ link range for the Mavic series in blocks. 0 = automatic (960).")
            .defineInRange("remote.o4MavicRange", 0.0, 0.0, 4096.0);
    public static final ForgeConfigSpec.DoubleValue APAS_RANGE_MULTIPLIER = BUILDER
            .comment("Multiplier for series-specific sensing distances.")
            .defineInRange("apas.rangeMultiplier", 1.0, 0.5, 3.0);
    public static final ForgeConfigSpec.BooleanValue APAS_PARTICLES = BUILDER
            .comment("Show subtle navigation particles while APAS is steering around an obstacle.")
            .define("apas.navigationParticles", true);

    public static final ForgeConfigSpec SPEC = BUILDER.build();

    /** Blocks per kilometre used to scale DJI's published O4 range into Minecraft blocks. */
    public static final double O4_BLOCKS_PER_KM = 32.0;
    /** DJI published O4/O4+ FCC range in kilometres (unobstructed, no interference). */
    public static final double O4_MINI_KM = 20.0;
    public static final double O4_AIR_KM = 20.0;
    public static final double O4_MAVIC_KM = 30.0;

    private Config() {
    }

    public static void register() {
        // The filename is intentionally frozen at 2.3: Forge keeps server configs per world under
        // <world>/serverconfig/, so renaming it would silently reset existing players' settings.
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, SPEC,
                "bigchickendrone-2.3-server.toml");
    }

    /** Configured per-series O4 range, or the built-in default when the override is 0. */
    public static double o4Range(double configured, double defaultBlocks) {
        return configured > 0 ? configured : defaultBlocks;
    }

    /** Hard cap for remote control; 0 means "use the series O4 range". */
    public static double controlRangeCap() {
        if (!SPEC.isLoaded()) return 0;
        return CONTROL_RANGE.get();
    }

    public static double o4MiniRange() {
        return SPEC.isLoaded() ? o4Range(O4_MINI_RANGE.get(), O4_MINI_KM * O4_BLOCKS_PER_KM)
                : O4_MINI_KM * O4_BLOCKS_PER_KM;
    }

    public static double o4AirRange() {
        return SPEC.isLoaded() ? o4Range(O4_AIR_RANGE.get(), O4_AIR_KM * O4_BLOCKS_PER_KM)
                : O4_AIR_KM * O4_BLOCKS_PER_KM;
    }

    public static double o4MavicRange() {
        return SPEC.isLoaded() ? o4Range(O4_MAVIC_RANGE.get(), O4_MAVIC_KM * O4_BLOCKS_PER_KM)
                : O4_MAVIC_KM * O4_BLOCKS_PER_KM;
    }
}
