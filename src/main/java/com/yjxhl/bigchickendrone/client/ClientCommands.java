/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client;

import com.yjxhl.bigchickendrone.ModNetwork;
import com.yjxhl.bigchickendrone.client.camera.DroneCamera;
import com.yjxhl.bigchickendrone.client.camera.MediaCapture;

import java.util.UUID;

/** Client-side handler for server-requested one-shot actions. */
public final class ClientCommands {
    private ClientCommands() { }

    public static void handle(UUID droneId, int command) {
        if (command == ModNetwork.CLIENT_AUTO_PHOTO) {
            if (DroneCamera.isActive() && droneId != null && droneId.equals(DroneCamera.getDroneId())) {
                MediaCapture.takePhoto();
            }
        }
    }
}
