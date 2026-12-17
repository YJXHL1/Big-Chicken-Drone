/*
 * Big Chicken Drone (大鸡无人机) — original mod source code.
 * Copyright (C) 2026 YJXHL
 * SPDX-License-Identifier: GPL-3.0-only
 */

package com.yjxhl.bigchickendrone.client.ui;

import net.minecraft.util.Mth;

/**
 * Pure HUD layout math for {@link FlightDisplay}. Kept free of Minecraft client types so
 * GameTest can verify that panels never overlap on narrow or ultra-wide screens.
 *
 * <p>The telemetry parameter bar (H / D / H.S / V.S) is always docked to the very bottom of
 * the screen, centred when possible, and squeezed between the bottom-left radar and the
 * bottom-right camera card so the bar never lands on top of either widget.</p>
 */
public final class HudLayout {
    public static final int RIGHT_PANEL_WIDTH = 172;
    public static final int LINK_TOP = 6, LINK_HEIGHT = 32;
    public static final int BATTERY_TOP = 42, BATTERY_HEIGHT = 42;
    public static final int BANNER_TOP = 32, BANNER_HEIGHT = 16, BANNER_WIDTH = 300;
    public static final int COMPACT_MAX_HEIGHT = 300;

    /** Bottom dock geometry for the telemetry parameter bar. */
    public static final int TELEMETRY_WIDTH = 275;
    public static final int TELEMETRY_ONE_ROW_HEIGHT = 43;
    public static final int TELEMETRY_TWO_ROW_HEIGHT = 72;
    public static final int TELEMETRY_TWO_ROW_GAP = 30;
    public static final int TELEMETRY_BOTTOM_MARGIN = 4;
    public static final int TELEMETRY_MIN_WIDTH = 96;

    /** Bottom-right camera card, measured from the right screen edge / bottom edge. */
    public static final int CAMERA_CARD_WIDTH = 165;
    public static final int CAMERA_CARD_HEIGHT = 78;
    public static final int CAMERA_CARD_BOTTOM_MARGIN = 8;
    /** Offset from the card's bottom edge to the camera card's text origin y. */
    public static final int CAMERA_CARD_TEXT_OFFSET = 70;

    public record Rect(int left, int top, int right, int bottom) {
        public boolean intersects(Rect other) {
            return left < other.right && other.left < right && top < other.bottom && other.top < bottom;
        }
    }

    /** The right-hand radio/battery column only exists when there is room for it. */
    public static boolean hasRightPanels(int width) {
        return width >= 360;
    }

    public static int rightPanelLeft(int width) {
        return width - RIGHT_PANEL_WIDTH - 6;
    }

    /** Right-most x the top-left status strip may reach without touching the right column. */
    public static int topBandRight(int width, boolean rightPanels) {
        return rightPanels ? rightPanelLeft(width) - 4 : width - 5;
    }

    public static Rect linkPanel(int width) {
        int left = rightPanelLeft(width);
        return new Rect(left, LINK_TOP, left + RIGHT_PANEL_WIDTH, LINK_TOP + LINK_HEIGHT);
    }

    public static Rect batteryPanel(int width) {
        int left = rightPanelLeft(width);
        return new Rect(left, BATTERY_TOP, left + RIGHT_PANEL_WIDTH, BATTERY_TOP + BATTERY_HEIGHT);
    }

    public static Rect statusStrip(int stripRight) {
        return new Rect(5, 5, stripRight, 25);
    }

    public static boolean showStripBattery(int contentRight, int batteryWidth, int topBandRight) {
        return contentRight + 10 + batteryWidth + 6 <= topBandRight;
    }

    public static int stripRight(int contentRight, int batteryWidth, boolean showBattery, int topBandRight) {
        int needed = (showBattery ? contentRight + 10 + batteryWidth : contentRight) + 6;
        return Math.max(Math.min(topBandRight, needed), Math.min(topBandRight, contentRight + 6));
    }

    /** Right bound of the free band left of the right column. */
    public static int freeRightBound(int width, boolean rightPanels) {
        return rightPanels ? rightPanelLeft(width) - 5 : width - 6;
    }

    /** Warning banner: centred on screen, slid left when it would run under the right column. */
    public static Rect banner(int width, int rightBound) {
        int limit = Math.min(width - 4, rightBound + 1);
        int left = width / 2 - BANNER_WIDTH / 2;
        int right = left + BANNER_WIDTH;
        if (right > limit) {
            right = limit;
            left = right - BANNER_WIDTH;
        }
        if (left < 4) {
            left = 4;
            right = Math.min(limit, left + BANNER_WIDTH);
        }
        return new Rect(left, BANNER_TOP, right, BANNER_TOP + BANNER_HEIGHT);
    }

    /**
     * Telemetry parameter bar docked to the bottom of the screen.
     *
     * @param panel   the painted panel rect (its bottom edge sits {@link #TELEMETRY_BOTTOM_MARGIN} px above the screen bottom)
     * @param y       first text row baseline
     * @param firstX  x of the first telemetry cell
     * @param spacing horizontal distance between cells
     * @param twoRows true when the band is too narrow for four columns (2x2 grid)
     */
    public record Telemetry(Rect panel, int y, int firstX, int spacing, boolean twoRows) { }

    /**
     * Places the parameter bar on the bottom edge between {@code leftKeep} (radar on the
     * bottom-left) and the bottom-right camera card.
     */
    public static Telemetry bottomTelemetry(int width, int height, int leftKeep) {
        int bandLeft = Math.max(6, leftKeep);
        int bandRight = Math.min(width - CAMERA_CARD_WIDTH - 4, width - 6);
        int regionW = Math.max(TELEMETRY_MIN_WIDTH, bandRight - bandLeft);
        int panelW = Math.min(TELEMETRY_WIDTH, regionW);
        int left = Mth.clamp(width / 2 - panelW / 2, bandLeft, Math.max(bandLeft, bandRight - panelW));
        if (left + panelW > width - 4) left = Math.max(4, width - 4 - panelW);
        boolean twoRows = panelW < 165;
        int panelH = twoRows ? TELEMETRY_TWO_ROW_HEIGHT : TELEMETRY_ONE_ROW_HEIGHT;
        int bottom = height - TELEMETRY_BOTTOM_MARGIN;
        int top = bottom - panelH;
        int y = top + 9;
        int firstX = left + 10;
        int spacing = twoRows
                ? Math.max(44, (panelW - 20) / 2)
                : (panelW - 44) / 3;
        return new Telemetry(new Rect(left, top, left + panelW, bottom), y, firstX, spacing, twoRows);
    }

    /**
     * Bottom-right camera card. When the telemetry bar spans into the card's corner the card
     * is lifted just above the bar instead of overlapping it.
     */
    public static Rect cameraCard(int width, int height, Rect telemetryPanel) {
        Rect card = new Rect(width - CAMERA_CARD_WIDTH, height - CAMERA_CARD_BOTTOM_MARGIN - CAMERA_CARD_HEIGHT,
                width - 6, height - CAMERA_CARD_BOTTOM_MARGIN);
        if (telemetryPanel != null && card.intersects(telemetryPanel)) {
            int bottom = telemetryPanel.top() - 4;
            card = new Rect(card.left(), bottom - CAMERA_CARD_HEIGHT, card.right(), bottom);
        }
        return card;
    }

    private HudLayout() { }
}
