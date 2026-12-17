/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.entity;

import net.minecraft.util.Mth;

/**
 * Controllable gimbal pitch envelope per series, taken from DJI's published specs.
 *
 * <ul>
 *   <li>Mini 5 Pro: controllable pitch -90..55.</li>
 *   <li>Air 3S: controllable pitch -90..60.</li>
 *   <li>Mavic 4 Pro: controllable pitch -90..70.</li>
 * </ul>
 * Pitch is in DJI convention: negative looks down, positive looks up. The gimbal only controls
 * pitch; horizontal mouse movement directly turns the aircraft (no separate gimbal yaw offset).
 */
public record GimbalLimits(float minPitch, float maxPitch) {
    public static GimbalLimits forSeries(AbstractDroneEntity.DroneSeries series) {
        return switch (series) {
            case SPARROW_MINI -> new GimbalLimits(-90f, 55f);
            case KESTREL_AIR -> new GimbalLimits(-90f, 60f);
            case EAGLE_MAVIC -> new GimbalLimits(-90f, 70f);
        };
    }

    public float clampPitch(float pitch) { return Mth.clamp(pitch, minPitch, maxPitch); }

    /** Result of one mouse-look step: horizontal movement rotates the aircraft, gimbal pitch only. */
    public record LookResult(float yaw, float pitch) { }

    public static LookResult applyLook(float yaw, float pitch, float yawDelta, float pitchDelta,
                                       boolean invertY, GimbalLimits limits) {
        float pitchStep = invertY ? -pitchDelta : pitchDelta;
        return new LookResult(yaw + yawDelta, limits.clampPitch(pitch - pitchStep));
    }
}
