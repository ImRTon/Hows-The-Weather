package com.rton.howstheweather.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RegionBoundariesTest {
    @Test
    fun `every forecast region has a selectable boundary`() {
        val resources = File("src/main/res/raw")
        val atlas = readRegionBoundaries(resources.resolve("taiwan_region_boundaries.bin").inputStream())
        val forecastRegions = resources.resolve("cwa_forecast_regions.tsv").readLines()
            .filter { it.isNotBlank() && !it.startsWith('#') }
            .map { it.split('\t') }
            .groupBy({ it[0] }, { it[1] })

        assertEquals(forecastRegions, atlas.mapValues { (_, county) -> county.districts.map { it.name } })
        atlas.values.forEach { county ->
            (county.districts + county.outline).forEach { region ->
                assertTrue("${county.outline.name} ${region.name}", region.contains(region.anchor))
                assertFalse(region.contains(region.bounds.topLeft - Offset(1f, 1f)))
            }
        }
    }

    @Test
    fun `overview fits above island buttons and hit testing follows zoom and pan`() {
        val bounds = Rect(left = -1f, top = 0f, right = 1f, bottom = 4f)
        val viewport = Size(280f, 400f)
        val camera = fitRegionMap(bounds, viewport, padding = 20f, bottomInset = 64f)
        assertEquals(20f, camera.screenPoint(bounds.topLeft, viewport).y, 0.001f)
        assertEquals(316f, camera.screenPoint(bounds.bottomRight, viewport).y, 0.001f)

        val zoomed = camera.withGesture(viewport, zoom = 3f, pan = Offset(60f, -20f))
        val coordinate = Offset(-0.7f, 1.25f)
        val roundTrip = zoomed.mapPoint(zoomed.screenPoint(coordinate, viewport), viewport)
        assertEquals(coordinate.x, roundTrip.x, 0.00001f)
        assertEquals(coordinate.y, roundTrip.y, 0.00001f)
    }

    @Test
    fun `drag selects the boundary under the cursor even when a different caption is there`() {
        val viewport = Size(200f, 200f)
        val camera = RegionMapCamera(Offset.Zero, 20f)
        val west = square("西區", -2f)
        val east = square("東區", 0f)
        val cursor = camera.screenPoint(east.anchor, viewport)

        assertEquals(west, regionAtScreenPoint(cursor, camera, viewport, listOf(west, east), dragging = false) { west })
        assertEquals(east, regionAtScreenPoint(cursor, camera, viewport, listOf(west, east), dragging = true) { west })
        val sea = camera.screenPoint(Offset(3f, 3f), viewport)
        assertNull(regionAtScreenPoint(sea, camera, viewport, listOf(west, east), dragging = true) { west })
    }

    @Test
    fun `predictive back camera reaches the overview without jumping at either end`() {
        val district = RegionMapCamera(Offset(2f, 4f), 400f)
        val overview = RegionMapCamera(Offset.Zero, 100f)

        assertEquals(district, district.interpolateTo(overview, 0f))
        val halfway = district.interpolateTo(overview, .5f)
        assertEquals(Offset(1f, 2f), halfway.center)
        assertEquals(200f, halfway.scale, 0.001f)
        assertEquals(overview, district.interpolateTo(overview, 1f))
    }

    @Test
    fun `drag selects above and to the left of the finger while tapping uses the contact point`() {
        val viewport = Size(320f, 320f)
        val camera = RegionMapCamera(Offset.Zero, 68f)
        val upper = square("西北區", 0f)
        val lower = square("東南區", 1f, top = 1f)
        val contact = camera.screenPoint(lower.anchor, viewport)
        val regions = listOf(upper, lower)

        val cursor = regionSelectionPoint(contact, cursorOffset = Offset(45f, 68f))
        assertEquals(upper, regionAtScreenPoint(cursor, camera, viewport, regions, dragging = true) { null })
        val tap = regionSelectionPoint(contact, cursorOffset = Offset.Zero)
        assertEquals(lower, regionAtScreenPoint(tap, camera, viewport, regions, dragging = false) { null })
    }

    @Test
    fun `the crosshair selects the geography at its visible position during extension`() {
        val contact = Offset(200f, 200f)
        val offset = Offset(45f, 68f)
        val viewport = Size(320f, 320f)
        val camera = RegionMapCamera(Offset.Zero, 68f)
        val nearFinger = square("近區", 0f)
        val atFullOffset = square("遠區", -1f, top = -1f)
        val regions = listOf(nearFinger, atFullOffset)

        assertEquals(contact, regionSelectionPoint(contact, offset, extension = 0f))
        val halfway = regionSelectionPoint(contact, offset, extension = .5f)
        val extended = regionSelectionPoint(contact, offset)
        assertEquals(Offset(177.5f, 166f), halfway)
        assertEquals(Offset(155f, 132f), extended)
        assertEquals(nearFinger, regionAtScreenPoint(halfway, camera, viewport, regions, dragging = true) { null })
        assertEquals(atFullOffset, regionAtScreenPoint(extended, camera, viewport, regions, dragging = true) { null })
    }

    @Test
    fun `label relayout moves through the intermediate position and opacity`() {
        val old = RegionLabelPlacement(Rect(-26f, -8f, -6f, 8f), opacity = .5f)
        val target = RegionLabelPlacement(Rect(6f, -8f, 26f, 8f))

        assertEquals(old, old.interpolateTo(target, 0f))
        val halfway = old.interpolateTo(target, .5f)
        assertEquals(Rect(-10f, -8f, 10f, 8f), halfway.bounds)
        assertEquals(.75f, halfway.opacity, .001f)
        assertEquals(target, old.interpolateTo(target, 1f))
    }

    private fun square(name: String, left: Float, top: Float = 0f) = RegionBoundary(
        name = name,
        anchor = Offset(left + .5f, top + .5f),
        rings = listOf(floatArrayOf(left, top, left + 1f, top, left + 1f, top + 1f, left, top + 1f)),
    )
}
