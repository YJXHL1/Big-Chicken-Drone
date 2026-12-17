/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

/** Client-only capture choices. Recording never changes server entity state. */
public final class CameraSettings {
    public enum PhotoMode { PNG, DNG_RAW, PNG_TIFF, PNG_DNG }
    public enum VideoMode { H265_10BIT, H264_8BIT }
    public enum FpsMode { AUTO, FPS_24, FPS_30, FPS_60, FPS_120 }
    public enum CaptureQuality {
        NATIVE("Native"), QHD_2K("2K QHD"), FHD("1080p");
        public final String label;
        CaptureQuality(String label) { this.label = label; }
        public int width(CameraSpecs specs) {
            return switch (this) { case NATIVE -> specs.videoWidth(); case QHD_2K -> 2560; case FHD -> 1920; };
        }
        public int height(CameraSpecs specs) {
            return switch (this) { case NATIVE -> specs.videoHeight(); case QHD_2K -> 1440; case FHD -> 1080; };
        }
    }

    public static PhotoMode photoMode = PhotoMode.PNG_DNG;
    public static VideoMode videoMode = VideoMode.H265_10BIT;
    public static FpsMode fpsMode = FpsMode.FPS_30;
    public static CaptureQuality captureQuality = CaptureQuality.NATIVE;
    public static boolean losslessSequence = true;
    public static boolean retainFrames = false;
    public static int lensIndex;
    public static float gimbalPitch = -35;
    public static float zoom = 1;

    public static int fps(CameraSpecs specs) {
        int requested = switch (fpsMode) { case AUTO -> 60; case FPS_24 -> 24; case FPS_30 -> 30;
            case FPS_60 -> 60; case FPS_120 -> 120; };
        return Math.min(requested, specs.fps());
    }
    private CameraSettings() { }
}
