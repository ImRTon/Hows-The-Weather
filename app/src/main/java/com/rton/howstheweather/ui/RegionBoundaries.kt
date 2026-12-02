package com.rton.howstheweather.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.ln

internal class RegionBoundary(
    val name: String,
    val anchor: Offset,
    private val rings: List<FloatArray>,
) {
    val bounds: Rect = run {
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        for (ring in rings) {
            for (index in ring.indices step 2) {
                left = minOf(left, ring[index])
                top = minOf(top, ring[index + 1])
                right = maxOf(right, ring[index])
                bottom = maxOf(bottom, ring[index + 1])
            }
        }
        Rect(left, top, right, bottom)
    }

    val path by lazy(LazyThreadSafetyMode.NONE) {
        Path().apply {
            fillType = PathFillType.EvenOdd
            rings.forEach { ring ->
                moveTo(ring[0], ring[1])
                for (index in 2 until ring.size step 2) {
                    lineTo(ring[index], ring[index + 1])
                }
                close()
            }
        }
    }

    fun contains(point: Offset): Boolean {
        if (!bounds.contains(point)) return false
        var inside = false
        for (ring in rings) {
            var previous = ring.size - 2
            for (index in ring.indices step 2) {
                val y = ring[index + 1]
                val previousY = ring[previous + 1]
                if ((y > point.y) != (previousY > point.y)) {
                    val crossing = ring[index] + (ring[previous] - ring[index]) * (point.y - y) / (previousY - y)
                    if (point.x < crossing) inside = !inside
                }
                previous = index
            }
        }
        return inside
    }
}

internal data class CountyBoundaries(val outline: RegionBoundary, val districts: List<RegionBoundary>)

internal fun readRegionBoundaries(input: InputStream): Map<String, CountyBoundaries> =
    DataInputStream(input.buffered()).use { data ->
        require(data.readInt() == 0x54574131)
        List(data.readUnsignedShort()) {
            val outline = data.readBoundary()
            CountyBoundaries(outline, List(data.readUnsignedShort()) { data.readBoundary() })
        }.associateBy { it.outline.name }
    }

private fun DataInputStream.readBoundary(): RegionBoundary {
    val name = ByteArray(readUnsignedShort()).also { readFully(it) }.decodeToString()
    val anchor = Offset(readFloat(), readFloat())
    val rings = List(readUnsignedShort()) { FloatArray(readUnsignedShort() * 2) { readFloat() } }
    require(rings.isNotEmpty() && rings.all { it.size >= 6 })
    return RegionBoundary(name, anchor, rings)
}

internal fun List<RegionBoundary>.combinedBounds(): Rect = map(RegionBoundary::bounds).reduce { bounds, next ->
    Rect(
        minOf(bounds.left, next.left), minOf(bounds.top, next.top),
        maxOf(bounds.right, next.right), maxOf(bounds.bottom, next.bottom),
    )
}

internal data class RegionMapCamera(val center: Offset, val scale: Float) {
    fun screenPoint(point: Offset, viewport: Size): Offset = viewport.center + (point - center) * scale

    fun mapPoint(point: Offset, viewport: Size): Offset = center + (point - viewport.center) / scale

    fun withGesture(viewport: Size, zoom: Float, pan: Offset): RegionMapCamera =
        RegionMapCamera(mapPoint(viewport.center - pan / zoom, viewport), scale * zoom)

    fun interpolateTo(target: RegionMapCamera, progress: Float): RegionMapCamera = when {
        progress <= 0f -> this
        progress >= 1f -> target
        else -> RegionMapCamera(
            center = center + (target.center - center) * progress,
            scale = scale * exp(ln(target.scale / scale) * progress),
        )
    }
}

internal fun fitRegionMap(bounds: Rect, viewport: Size, padding: Float, bottomInset: Float = 0f): RegionMapCamera {
    val width = (viewport.width - padding * 2).coerceAtLeast(1f)
    val height = (viewport.height - padding * 2 - bottomInset).coerceAtLeast(1f)
    val scale = minOf(width / bounds.width, height / bounds.height)
    return RegionMapCamera(bounds.center + Offset(0f, bottomInset / (2 * scale)), scale)
}

internal fun regionAtScreenPoint(
    position: Offset,
    camera: RegionMapCamera,
    viewport: Size,
    regions: List<RegionBoundary>,
    dragging: Boolean,
    captionAt: (Offset) -> RegionBoundary?,
): RegionBoundary? {
    val mapPoint = camera.mapPoint(position, viewport)
    return (if (dragging) null else captionAt(position)) ?: regions.firstOrNull { it.contains(mapPoint) }
}

internal fun regionSelectionPoint(contact: Offset, cursorOffset: Offset, extension: Float = 1f): Offset =
    contact - cursorOffset * extension

internal data class RegionLabelPlacement(val bounds: Rect, val opacity: Float = 1f) {
    fun interpolateTo(target: RegionLabelPlacement, fraction: Float): RegionLabelPlacement = RegionLabelPlacement(
        bounds = lerp(bounds, target.bounds, fraction),
        opacity = opacity + (target.opacity - opacity) * fraction,
    )
}
