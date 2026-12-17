package com.example.examplemod.entity;

import net.minecraft.util.Mth;

/**
 * Controllable gimbal envelope per series, taken from DJI's published specs.
 *
 * <ul>
 *   <li>Mini 5 Pro: controllable pitch -90..55. DJI does not publish a controllable yaw
 *       range; the structural range is -25..25, which is used here as a finite limit.</li>
 *   <li>Air 3S: controllable pitch -90..60, controllable yaw -5..5.</li>
 *   <li>Mavic 4 Pro: controllable pitch -90..70. DJI does not publish a controllable yaw
 *       range; the structural range is -22..22, which is used here as a finite limit.</li>
 * </ul>
 * Pitch is in DJI convention: negative looks down, positive looks up.
 */
public record GimbalLimits(float minPitch, float maxPitch, float minYaw, float maxYaw) {
    public static GimbalLimits forSeries(AbstractDroneEntity.DroneSeries series) {
        return switch (series) {
            case SPARROW_MINI -> new GimbalLimits(-90f, 55f, -25f, 25f);
            case KESTREL_AIR -> new GimbalLimits(-90f, 60f, -5f, 5f);
            case EAGLE_MAVIC -> new GimbalLimits(-90f, 70f, -22f, 22f);
        };
    }

    public float clampPitch(float pitch) { return Mth.clamp(pitch, minPitch, maxPitch); }
    public float clampYaw(float yaw) { return Mth.clamp(yaw, minYaw, maxYaw); }
}
