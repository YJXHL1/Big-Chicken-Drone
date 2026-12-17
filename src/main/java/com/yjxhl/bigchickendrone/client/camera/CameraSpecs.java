/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;

/** Camera specifications based on the official DJI Mini 5 Pro, Air 3S and Mavic 4 Pro pages. */
public record CameraSpecs(String sensor, int stillWidth, int stillHeight, int videoWidth, int videoHeight,
                          int fps, int maxBitrate, float[] focalLengths, float[] fovs, float aperture) {
    public static CameraSpecs forSeries(AbstractDroneEntity.DroneSeries series) {
        return switch (series) {
            case SPARROW_MINI -> new CameraSpecs("1-inch CMOS / 50MP", 8192, 6144, 3840, 2160, 120,
                    130, new float[]{24}, new float[]{84}, 1.8f);
            case KESTREL_AIR -> new CameraSpecs("1-inch + 1/1.3-inch CMOS / 50+48MP", 8192, 6144,
                    3840, 2160, 120, 130, new float[]{24, 70}, new float[]{84, 35}, 1.8f);
            case EAGLE_MAVIC -> new CameraSpecs("4/3 Hasselblad + dual tele / 100MP", 12288, 8192,
                    6016, 3384, 60, 180, new float[]{28, 70, 168}, new float[]{72, 35, 15}, 2.0f);
        };
    }

    public String resolutionName() { return videoWidth >= 6000 ? "6K" : "4K"; }
}
