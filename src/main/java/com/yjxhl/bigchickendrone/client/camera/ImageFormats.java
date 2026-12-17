/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.camera;

import com.mojang.blaze3d.platform.NativeImage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Minimal little-endian TIFF/DNG writer for RGB render frames; no native dependency. */
public final class ImageFormats {
    private record Entry(int tag, int type, int count, int valueOffset) {}
    private record Data(byte[] bytes, int entryIndex) {}

    public static void writeTiff(Path path, NativeImage image, boolean dng,
                                 String camera, float focalLength, float aperture) throws IOException {
        List<Entry> entries = new ArrayList<>();
        List<Data> data = new ArrayList<>();
        int width = image.getWidth(), height = image.getHeight();
        byte[] rgb = new byte[width * height * 3];
        int index = 0;
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            int abgr = image.getPixelRGBA(x, y);
            rgb[index++] = (byte)(abgr & 255);
            rgb[index++] = (byte)(abgr >> 8 & 255);
            rgb[index++] = (byte)(abgr >> 16 & 255);
        }
        add(entries, data, 256, 3, 1, new int[]{width});
        add(entries, data, 257, 3, 1, new int[]{height});
        add(entries, data, 258, 3, 3, new int[]{8,8,8});
        add(entries, data, 259, 3, 1, new int[]{1});
        add(entries, data, 262, 3, 1, new int[]{2});
        addAscii(entries, data, 271, "Big Chicken Drone");
        addAscii(entries, data, 272, camera);
        addAscii(entries, data, 305, "Minecraft render capture; not a physical camera sensor");
        addAscii(entries, data, 306, OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        add(entries, data, 282, 5, 1, new int[]{72,1});
        add(entries, data, 283, 5, 1, new int[]{72,1});
        add(entries, data, 296, 3, 1, new int[]{2});
        entries.add(new Entry(273, 4, 1, 0));
        add(entries, data, 277, 3, 1, new int[]{3});
        entries.add(new Entry(279, 4, 1, rgb.length));
        add(entries, data, 284, 3, 1, new int[]{1});
        if (dng) {
            add(entries, data, 50706, 1, 4, new int[]{1,4,0,0});
            addAscii(entries, data, 50708, "Big Chicken Drone rendered RGB DNG");
            add(entries, data, 50711, 3, 1, new int[]{1});
            add(entries, data, 33434, 5, 1, new int[]{1,60});
            add(entries, data, 33437, 5, 1, new int[]{Math.round(aperture*10),10});
            add(entries, data, 34855, 3, 1, new int[]{100});
            add(entries, data, 37386, 5, 1, new int[]{Math.round(focalLength*10),10});
            addAscii(entries, data, 42036, camera);
        }
        entries.sort(java.util.Comparator.comparingInt(Entry::tag));
        int ifdOffset = 8;
        int dataOffset = ifdOffset + 2 + entries.size()*12 + 4;
        int stripOffset = dataOffset;
        for (Data item : data) stripOffset += item.bytes().length + (item.bytes().length & 1);
        try (var out = new java.io.BufferedOutputStream(Files.newOutputStream(path))) {
            out.write(new byte[]{'I','I',42,0});
            writeInt(out, ifdOffset);
            writeShort(out, entries.size());
            for (Entry entry : entries) {
                writeShort(out, entry.tag()); writeShort(out, entry.type()); writeInt(out, entry.count());
                int value = entry.valueOffset();
                if (entry.tag() == 273) value = stripOffset;
                else if (value < 0) {
                    Data found = null;
                    for (Data item : data) if (item.entryIndex() == entry.tag()) { found = item; break; }
                    if (found != null) {
                        value = dataOffset;
                        for (Data item : data) {
                            if (item == found) break;
                            value += item.bytes().length + (item.bytes().length & 1);
                        }
                    }
                }
                if (entry.type() == 1 && entry.count() == 4) writeInt(out, value);
                else if (entry.type() == 3 && entry.count() == 1) { writeShort(out, value); writeShort(out, 0); }
                else writeInt(out, value);
            }
            writeInt(out, 0);
            for (Data item : data) { out.write(item.bytes()); if ((item.bytes().length & 1) != 0) out.write(0); }
            out.write(rgb);
        }
    }

    private static void addAscii(List<Entry> entries, List<Data> data, int tag, String text) {
        byte[] bytes = ascii(text);
        data.add(new Data(bytes, tag));
        entries.add(new Entry(tag, 2, bytes.length, -1));
    }
    private static void add(List<Entry> entries, List<Data> data, int tag, int type, int count, int[] values) {
        int bytes = (type == 1 ? 1 : type == 3 ? 2 : 4) * count;
        if (bytes <= 4 && type == 3) {
            int value = values[0] | (count > 1 ? values[1] << 16 : 0);
            entries.add(new Entry(tag,type,count,value));
        } else if (type == 1 && count == 4) {
            entries.add(new Entry(tag,type,count,values[0]|values[1]<<8|values[2]<<16|values[3]<<24));
        } else {
            data.add(new Data(valuesToBytes(values, type), tag));
            entries.add(new Entry(tag,type,count,-1));
        }
    }
    private static byte[] ascii(String text) { return (text+'\0').getBytes(StandardCharsets.UTF_8); }
    private static byte[] valuesToBytes(int[] values, int type) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (int value : values) {
            out.write(value&255); out.write(value>>8&255);
            if(type!=3){out.write(value>>16&255); out.write(value>>24&255);}
        }
        return out.toByteArray();
    }
    private static void writeInt(java.io.OutputStream out, int value) throws IOException {
        out.write(value&255); out.write(value>>8&255); out.write(value>>16&255); out.write(value>>24&255);
    }
    private static void writeShort(java.io.OutputStream out, int value) throws IOException {
        out.write(value&255); out.write(value>>8&255);
    }
    private ImageFormats() {}
}
