package com.lotfi.mrdzvnc.display

import kotlin.math.max

/** Geometry helpers for choosing a remote desktop size from the actual Android viewer surface. */
data class RemoteSize(val width: Int, val height: Int) {
    init { require(width >= 320 && height >= 240) }
}

object DisplayGeometry {
    /** Clamp to conservative VNC framebuffer limits and align dimensions to even pixels. */
    fun fromViewport(pixelWidth: Int, pixelHeight: Int, maxDimension: Int = 8192): RemoteSize {
        require(pixelWidth > 0 && pixelHeight > 0)
        val scale = minOf(1f, maxDimension.toFloat() / maxOf(pixelWidth, pixelHeight))
        val width = (pixelWidth * scale).toInt().coerceAtLeast(320) and -2
        val height = (pixelHeight * scale).toInt().coerceAtLeast(240) and -2
        return RemoteSize(width, height)
    }

    /** A scale multiplier that fits the remote framebuffer inside the Android viewer. */
    fun fitScale(viewWidth: Int, viewHeight: Int, remoteWidth: Int, remoteHeight: Int): Float {
        if (viewWidth <= 0 || viewHeight <= 0 || remoteWidth <= 0 || remoteHeight <= 0) return 1f
        return minOf(viewWidth.toFloat() / remoteWidth, viewHeight.toFloat() / remoteHeight)
    }

    fun evenDimension(value: Int): Int = max(2, value) and -2
}
