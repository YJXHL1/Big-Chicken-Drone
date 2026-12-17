/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import com.yjxhl.bigchickendrone.entity.AbstractDroneEntity;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.TickEvent;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/** Render-thread framebuffer readback, asynchronous PNG/DNG writing and FFmpeg encoding. */
public final class MediaCapture {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicLong LAST_MESSAGE = new AtomicLong();
    private static final Executor FRAME_WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "Drone frame writer"); thread.setDaemon(true); return thread;
    });
    private static boolean recording;
    private static Path session;
    private static CameraSpecs specs;
    private static int fps;
    private static int frameNumber;
    private static volatile boolean encoding;
    private static volatile int captured;
    private static volatile int failedFrames;
    private static long startedNanos;
    private static long nextFrameNanos;
    private static String previousFfmpeg;
    private static boolean pendingPhoto;
    private static boolean pendingRecordStop;
    private static boolean pendingHide;
    private static int photoCountdown;
    private static boolean oldHideGui;

    public static boolean isRecording() { return recording; }
    public static boolean isEncoding() { return encoding; }
    public static int frameCount() { return captured; }
    public static int frameRate() { return fps; }

    public static void takePhoto() {
        if (!DroneCamera.isActive()) {
            notifyUser(Component.translatable("message.bigchickendrone.camera_required"));
            return;
        }
        if (pendingPhoto || recording || encoding) return;
        pendingPhoto = true;
        pendingHide = true;
        photoCountdown = 2;
    }

    public static void toggleRecording() {
        if (recording) {
            recording = false;
            pendingRecordStop = true;
            return;
        }
        if (pendingRecordStop || pendingPhoto || encoding) return;
        AbstractDroneEntity drone = DroneCamera.getDrone();
        if (drone == null) {
            notifyUser(Component.translatable("message.bigchickendrone.camera_required"));
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Path root = minecraft.gameDirectory.toPath().resolve("drone_media");
        session = root.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + "_" + drone.getSeries().name().toLowerCase());
        specs = CameraSpecs.forSeries(drone.getSeries());
        fps = CameraSettings.fps(specs);
        frameNumber = captured = failedFrames = 0;
        startedNanos = System.nanoTime();
        nextFrameNanos = startedNanos;
        CaptureFramebuffer.resize(CameraSettings.captureQuality.width(specs), CameraSettings.captureQuality.height(specs));
        recording = true;
        try { Files.createDirectories(session.resolve("frames")); }
        catch (IOException exception) { recording = false; notifyUser(Component.literal("Capture folder error: " + exception.getMessage())); return; }
        notifyUser(Component.translatable("message.bigchickendrone.recording_started", specs.resolutionName(), fps));
    }

    public static void clientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            if (recording) toggleRecording();
            return;
        }
        if (recording && !DroneCamera.isActive()) {
            notifyUser(Component.translatable("message.bigchickendrone.recording_interrupted"));
            toggleRecording();
        }
    }

    /**
     * True when the render stage should run the extra off-screen capture pass this frame.
     * Frames that are not going to be captured are skipped entirely, so recording does not
     * halve the live camera frame rate by rendering the world twice at the capture resolution.
     */
    static boolean shouldRenderCapturePass() {
        if (pendingHide) return true;
        if (pendingPhoto) return true;
        if (!recording) return false;
        if (!CaptureFramebuffer.isReady()) return true;
        return System.nanoTime() >= nextFrameNanos;
    }

    /** Must run after the world framebuffer is complete, before any GUI/HUD is drawn. */
    public static void captureFrame() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.getMainRenderTarget() == null) return;
        if (pendingHide) {
            oldHideGui = minecraft.options.hideGui;
            minecraft.options.hideGui = true;
            pendingHide = false;
            AbstractDroneEntity subject = DroneCamera.getDrone();
            if (subject != null) {
                CameraSpecs requested = CameraSpecs.forSeries(subject.getSeries());
                CaptureFramebuffer.resize(requested.stillWidth(), requested.stillHeight());
            }
            return;
        }
        if (pendingPhoto && --photoCountdown <= 0 && CaptureFramebuffer.current() != null) {
            pendingPhoto = false;
            RenderTarget target = CaptureFramebuffer.current();
            if (target == null) return;
            NativeImage image = Screenshot.takeScreenshot(target);
            Path folder = minecraft.gameDirectory.toPath().resolve("drone_media").resolve("photos");
            AbstractDroneEntity drone = DroneCamera.getDrone();
            CameraSpecs current = drone == null ? specs : CameraSpecs.forSeries(drone.getSeries());
            float focal = current.focalLengths()[Math.min(CameraSettings.lensIndex, current.focalLengths().length-1)];
            CompletableFuture.runAsync(() -> writePhoto(image, folder, current, focal), Util.ioPool());
            minecraft.options.hideGui = oldHideGui;
            if (recording) CaptureFramebuffer.resize(CameraSettings.captureQuality.width(specs), CameraSettings.captureQuality.height(specs));
            else CaptureFramebuffer.release();
        }
        if (recording) {
            RenderTarget target = CaptureFramebuffer.current();
            if (target == null) return; // Wait until the high-resolution world frame is ready.
            long now = System.nanoTime();
            if (now < nextFrameNanos) { finishPendingRecording(); return; }
            if (now - startedNanos > 1000L*1000*1000*60*60*2) {
                notifyUser(Component.translatable("message.bigchickendrone.recording_limit"));
                toggleRecording();
                return;
            }
            NativeImage image = Screenshot.takeScreenshot(target);
            int number = frameNumber++;
            Path frame = session.resolve("frames").resolve(String.format("frame_%07d.png", number));
            NativeImage copy = image;
            CompletableFuture.runAsync(() -> {
                try { copy.writeToFile(frame); }
                catch (IOException exception) { failedFrames++; LOGGER.error("Video frame write failed", exception); }
                finally { copy.close(); }
            }, FRAME_WRITER);
            captured++;
            nextFrameNanos += 1_000_000_000L / fps;
        }
        if (pendingRecordStop) finishPendingRecording();
    }

    private static void finishPendingRecording() {
        if (!pendingRecordStop) return;
        pendingRecordStop = false;
        encoding = true;
        Path completedSession = session;
        CameraSpecs completedSpecs = specs;
        int completedFps = fps;
        int frames = captured - failedFrames;
        CaptureFramebuffer.release();
        System.out.println("BCD_ENCODE_BEGIN " + completedSession + " frames=" + frames);
        FRAME_WRITER.execute(() -> {
            try {
                System.out.println("BCD_ENCODE_QUEUE " + completedSession);
                encode(completedSession, completedSpecs, completedFps, frames);
                System.out.println("BCD_ENCODE_DONE " + completedSession);
            } finally { encoding = false; }
        });
    }

    public static void exportTestImage(NativeImage image, Path folder) {
        writePhoto(image, folder, CameraSpecs.forSeries(AbstractDroneEntity.DroneSeries.EAGLE_MAVIC), 28);
    }

    private static void writePhoto(NativeImage image, Path folder, CameraSpecs current, float focal) {
        try {
            Files.createDirectories(folder);
            String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS"));
            Path png = folder.resolve(stamp + ".png");
            image.writeToFile(png);
            if (CameraSettings.photoMode == CameraSettings.PhotoMode.PNG_TIFF) {
                ImageFormats.writeTiff(folder.resolve(stamp + ".tiff"), image, false, current.sensor(), focal, current.aperture());
            }
            if (CameraSettings.photoMode == CameraSettings.PhotoMode.DNG_RAW || CameraSettings.photoMode == CameraSettings.PhotoMode.PNG_DNG) {
                ImageFormats.writeTiff(folder.resolve(stamp + ".dng"), image, true, current.sensor(), focal, current.aperture());
            }
            notifyUser(Component.translatable("message.bigchickendrone.photo_saved", png.getFileName().toString()));
        } catch (IOException exception) {
            LOGGER.error("Photo export failed", exception);
            notifyUser(Component.literal("Photo export failed: " + exception.getMessage()));
        } finally { image.close(); }
    }

    public static void encodeTestVideo(Path directory, CameraSpecs current, int frameRate, int frames) {
        encode(directory,current,frameRate,frames);
    }

    private static void encode(Path directory, CameraSpecs current, int frameRate, int frames) {
        try {
            String ffmpeg = findFfmpeg();
            Path metadata = directory.resolve("capture.json");
            Files.writeString(metadata, String.format(java.util.Locale.ROOT,
                    "{\"sensor\":\"%s\",\"renderWidth\":%d,\"renderHeight\":%d,\"fps\":%d,\"frames\":%d,\"format\":\"%s\",\"note\":\"Minecraft render capture; not physical sensor RAW\"}",
                    current.sensor(), CameraSettings.captureQuality.width(current), CameraSettings.captureQuality.height(current), frameRate, frames, CameraSettings.videoMode), StandardCharsets.UTF_8);
            if (ffmpeg == null || frames == 0) {
                notifyUser(Component.translatable("message.bigchickendrone.frames_only", directory.toString()));
                return;
            }
            Path output = directory.resolve("flight.mp4");
            List<String> command = new ArrayList<>(List.of(ffmpeg, "-y", "-framerate", Integer.toString(frameRate),
                    "-i", directory.resolve("frames/frame_%07d.png").toString(), "-c:v",
                    CameraSettings.videoMode == CameraSettings.VideoMode.H265_10BIT ? "libx265" : "libx264",
                    "-preset", "fast", "-movflags", "+faststart"));
            if (CameraSettings.videoMode == CameraSettings.VideoMode.H265_10BIT) {
                command.addAll(List.of("-pix_fmt", "yuv420p10le", "-tag:v", "hvc1", "-crf", "16"));
            } else command.addAll(List.of("-pix_fmt", "yuv420p", "-crf", "17"));
            command.add(output.toString());
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String log = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            Files.writeString(directory.resolve("ffmpeg.log"), log, StandardCharsets.UTF_8);
            int exit = process.waitFor();
            if (exit == 0 && Files.isRegularFile(output)) {
                notifyUser(Component.translatable("message.bigchickendrone.video_saved", output.toString())
                        .withStyle(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, output.toString()))));
                if (!CameraSettings.retainFrames) deleteFrames(directory.resolve("frames"));
            } else notifyUser(Component.translatable("message.bigchickendrone.encode_failed", directory.toString()));
        } catch (Exception exception) {
            LOGGER.error("FFmpeg encoding failed", exception);
            notifyUser(Component.literal("Video encoding failed; PNG frames retained: " + directory));
        }
    }

    private static String findFfmpeg() {
        if (previousFfmpeg != null && Files.isRegularFile(Path.of(previousFfmpeg))) return previousFfmpeg;
        List<Path> candidates = List.of(Path.of("H:/ffmpeg-7.1.1-essentials_build/bin/ffmpeg.exe"),
                Path.of(System.getenv().getOrDefault("LOCALAPPDATA", ""), "Microsoft/WinGet/Links/ffmpeg.exe"));
        for (Path candidate : candidates) if (Files.isRegularFile(candidate)) { previousFfmpeg = candidate.toString(); return previousFfmpeg; }
        try {
            Process process = new ProcessBuilder("where", "ffmpeg").start();
            String result = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (process.waitFor() == 0 && !result.isEmpty()) { previousFfmpeg = result.lines().findFirst().orElse(null); return previousFfmpeg; }
        } catch (Exception ignored) { }
        return null;
    }

    private static void deleteFrames(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) return;
        try (var stream = Files.list(directory)) { for (Path file : stream.toList()) Files.deleteIfExists(file); }
        Files.deleteIfExists(directory);
    }

    private static void notifyUser(Component message) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> { if (minecraft.player != null) minecraft.player.displayClientMessage(message, false); });
    }
    private MediaCapture() {}
}
