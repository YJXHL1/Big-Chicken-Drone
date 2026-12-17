package com.example.examplemod.client;

import com.example.examplemod.ModNetwork;
import com.example.examplemod.client.camera.DroneCamera;
import com.example.examplemod.client.camera.MediaCapture;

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
