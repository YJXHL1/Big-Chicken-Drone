/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.model;

import com.yjxhl.bigchickendrone.BigChickenDroneMod;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Vector3f;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Small resource-backed OBJ renderer. Geometry is triangulated by Blender at export. */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = BigChickenDroneMod.MODID,
        value = net.minecraftforge.api.distmarker.Dist.CLIENT, bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.MOD)
public final class ObjMesh {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<String, ObjMesh> CACHE = new HashMap<>();
    private final List<Triangle> triangles = new ArrayList<>();
    private final List<Propeller> propellers = new ArrayList<>();
    private final ResourceLocation texture;
    private VertexBuffer vertexBuffer;
    private int cachedLight;
    private int cachedOverlay;
    private int cachedAlpha;
    private boolean uploadAttempted;

    public record Propeller(float x, float y, float z, int direction, ObjMesh mesh) {}
    private record Vertex(Vector3f position, Vector3f normal, float u, float v, float[] color) {}
    private record Triangle(Vertex a, Vertex b, Vertex c) {}

    public static ObjMesh get(String name) {
        return CACHE.computeIfAbsent(name, ObjMesh::load);
    }

    private ObjMesh(String name, Map<String, float[]> colors) {
        ResourceLocation textureLocation = ResourceLocation.fromNamespaceAndPath(BigChickenDroneMod.MODID,
                "textures/model/" + name + ".png");
        ResourceLocation meshLocation = ResourceLocation.fromNamespaceAndPath(BigChickenDroneMod.MODID,
                "models/mesh/" + name + ".obj");
        List<Vector3f> positions = new ArrayList<>();
        List<Vector3f> normals = new ArrayList<>();
        List<float[]> uvs = new ArrayList<>();
        String material = "";
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Minecraft.getInstance().getResourceManager().getResourceOrThrow(meshLocation).open(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length == 0) continue;
                switch (parts[0]) {
                    case "v" -> positions.add(new Vector3f(Float.parseFloat(parts[1]), Float.parseFloat(parts[2]), Float.parseFloat(parts[3])));
                    case "vn" -> normals.add(new Vector3f(Float.parseFloat(parts[1]), Float.parseFloat(parts[2]), Float.parseFloat(parts[3])).normalize());
                    case "vt" -> uvs.add(new float[]{Float.parseFloat(parts[1]), 1 - Float.parseFloat(parts[2])});
                    case "usemtl" -> material = parts[1].replace('_', ' ');
                    case "f" -> {
                        Vertex a = vertex(parts[1], positions, normals, uvs, colors.get(material));
                        Vertex b = vertex(parts[2], positions, normals, uvs, colors.get(material));
                        Vertex c = vertex(parts[3], positions, normals, uvs, colors.get(material));
                        triangles.add(new Triangle(a, b, c));
                    }
                    default -> { }
                }
            }
        } catch (IOException | RuntimeException exception) {
            LOGGER.error("Unable to load Blender mesh {}", name, exception);
        }
        NativeImage image = new NativeImage(2, 2, false);
        int argb = 0xFFFFFFFF;
        image.setPixelRGBA(0, 0, argb);
        image.setPixelRGBA(1, 0, argb);
        image.setPixelRGBA(0, 1, argb);
        image.setPixelRGBA(1, 1, argb);
        DynamicTexture dynamicTexture = new DynamicTexture(image);
        dynamicTexture.upload();
        Minecraft.getInstance().getTextureManager().register(textureLocation, dynamicTexture);
        this.texture = textureLocation;
        if (!name.equals("remote_control") && !name.contains("_rotor_")) {
            loadRotors(name, colors);
        }
    }

    private void loadRotors(String name, Map<String, float[]> colors) {
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(BigChickenDroneMod.MODID,
                "models/mesh/" + name + ".rotors.json");
        try (var stream = Minecraft.getInstance().getResourceManager().getResourceOrThrow(location).open()) {
            JsonObject root = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.get("format").getAsInt() != 1) throw new IOException("Unsupported rotor metadata version");
            var rotors = root.getAsJsonArray("rotors");
            if (rotors.size() != 4) throw new IOException("Expected four model-authored rotors");
            for (int index = 0; index < rotors.size(); index++) {
                JsonObject rotor = rotors.get(index).getAsJsonObject();
                var center = rotor.getAsJsonArray("center");
                int direction = rotor.get("direction").getAsInt();
                if (direction != 1 && direction != -1) throw new IOException("Invalid rotor direction");
                propellers.add(new Propeller(center.get(0).getAsFloat(), center.get(1).getAsFloat(),
                        center.get(2).getAsFloat(), direction, new ObjMesh(name + "_rotor_" + index, colors)));
            }
            LOGGER.info("Loaded {} model-authored airframe and four articulated rotor meshes", name);
        } catch (IOException | RuntimeException exception) {
            // A missing optional metadata file must not crash resource loading or world rendering.
            LOGGER.error("Unable to load articulated rotors for {}; airframe will remain visible", name, exception);
            propellers.clear();
        }
    }

    private static ObjMesh load(String name) {
        Map<String, float[]> colors = new HashMap<>();
        try (var stream = Minecraft.getInstance().getResourceManager().getResourceOrThrow(
                ResourceLocation.fromNamespaceAndPath(BigChickenDroneMod.MODID, "models/mesh/" + name + ".materials.json")).open()) {
            JsonObject root = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            for (String key : root.keySet()) {
                var array = root.getAsJsonArray(key);
                colors.put(key, new float[]{array.get(0).getAsFloat()/255, array.get(1).getAsFloat()/255,
                        array.get(2).getAsFloat()/255, array.get(3).getAsFloat()});
            }
        } catch (IOException exception) {
            LOGGER.warn("No Blender material palette for {}", name, exception);
        }
        return new ObjMesh(name, colors);
    }

    private static Vertex vertex(String token, List<Vector3f> positions, List<Vector3f> normals,
                                 List<float[]> uvs, float[] color) {
        String[] indices = token.split("/");
        int vi = Integer.parseInt(indices[0]) - 1;
        int ti = indices.length > 1 && !indices[1].isEmpty() ? Integer.parseInt(indices[1]) - 1 : -1;
        int ni = indices.length > 2 ? Integer.parseInt(indices[2]) - 1 : -1;
        return new Vertex(positions.get(vi), ni >= 0 ? normals.get(ni) : new Vector3f(0, 1, 0),
                ti >= 0 ? uvs.get(ti)[0] : 0, ti >= 0 ? uvs.get(ti)[1] : 0,
                color == null ? new float[]{.65f, .68f, .7f, 1} : color);
    }

    public void render(PoseStack pose, VertexConsumer consumer, int light, int overlay, float alpha) {
        for (Triangle triangle : triangles) {
            vertex(pose, consumer, triangle.a, light, overlay, alpha);
            vertex(pose, consumer, triangle.b, light, overlay, alpha);
            vertex(pose, consumer, triangle.c, light, overlay, alpha);
        }
    }

    /**
     * Upload local-space triangles once. The entity shader transforms their normals;
     * lighting is cached per light value and rotors retain their local motor pivots.
     */
    public void render(PoseStack pose, int light, int overlay, float alpha) {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(() -> render(pose, light, overlay, alpha));
            return;
        }
        if (triangles.isEmpty()) return;
        if (vertexBuffer != null && (cachedLight != light || cachedOverlay != overlay || cachedAlpha != Float.floatToIntBits(alpha))) {
            vertexBuffer.close();
            vertexBuffer = null;
            uploadAttempted = false;
        }
        if (!uploadAttempted) upload(light, overlay, alpha);
        if (vertexBuffer == null) return;
        PoseStack.Pose current = pose.last();
        RenderSystem.getModelViewStack().pushPose();
        RenderSystem.getModelViewStack().mulPoseMatrix(current.pose());
        RenderSystem.applyModelViewMatrix();
        try {
            net.minecraft.client.renderer.ShaderInstance shader = RenderSystem.getShader();
            if (shader == null) return;
            RenderType type = renderType();
            type.setupRenderState();
            try {
                vertexBuffer.bind();
                vertexBuffer.drawWithShader(RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(), shader);
                VertexBuffer.unbind();
            } finally {
                type.clearRenderState();
            }
        } finally {
            RenderSystem.getModelViewStack().popPose();
            RenderSystem.applyModelViewMatrix();
        }
    }

    private void upload(int light, int overlay, float alpha) {
        uploadAttempted = true;
        BufferBuilder builder = new BufferBuilder(Math.max(4096, triangles.size() * 3 * 32));
        builder.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.NEW_ENTITY);
        PoseStack pose = new PoseStack();
        render(pose, builder, light, overlay, alpha);
        BufferBuilder.RenderedBuffer data = builder.endOrDiscardIfEmpty();
        if (data == null) return;
        vertexBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        vertexBuffer.bind();
        vertexBuffer.upload(data);
        VertexBuffer.unbind();
        cachedLight = light;
        cachedOverlay = overlay;
        cachedAlpha = Float.floatToIntBits(alpha);
    }

    private static void vertex(PoseStack pose, VertexConsumer consumer, Vertex vertex,
                               int light, int overlay, float alpha) {
        consumer.vertex(pose.last().pose(), vertex.position.x(), vertex.position.y(), vertex.position.z())
                .color(vertex.color[0], vertex.color[1], vertex.color[2], vertex.color[3] * alpha)
                .uv(vertex.u, vertex.v).overlayCoords(overlay).uv2(light)
                .normal(pose.last().normal(), vertex.normal.x(), vertex.normal.y(), vertex.normal.z()).endVertex();
    }

    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onResourceReload(net.minecraftforge.client.event.RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((preparation, resources, backgroundProfiler, gameProfiler, backgroundExecutor, gameExecutor) ->
                java.util.concurrent.CompletableFuture.completedFuture(null).thenCompose(unused -> preparation.wait(null))
                        .thenAcceptAsync(unused -> releaseAll(), gameExecutor));
    }

    public static void releaseAll() {
        for (ObjMesh mesh : CACHE.values()) {
            if (mesh.vertexBuffer != null) mesh.vertexBuffer.close();
            mesh.vertexBuffer = null;
            mesh.uploadAttempted = false;
            net.minecraft.client.renderer.texture.AbstractTexture texture =
                    Minecraft.getInstance().getTextureManager().getTexture(mesh.texture);
            if (texture != null) texture.releaseId();
        }
        CACHE.clear();
    }

    public RenderType renderType() { return RenderType.entityTranslucentCull(texture); }
    public List<Propeller> propellers() { return propellers; }
}
