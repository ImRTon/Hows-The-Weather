package com.rton.howstheweather.ui

import com.rton.howstheweather.domain.DryingPace
import com.rton.howstheweather.domain.LaundryAdvice
import com.rton.howstheweather.domain.LaundryRating
import com.rton.howstheweather.domain.LaundryUvSource
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaundryDryingAnimationTest {
    @Test fun `strong wind increases lean, sway amplitude, and frequency`() {
        val calm = laundryMotionParamsFor(sampleAdvice(wind = 1f, strongWind = false))
        val windy = laundryMotionParamsFor(sampleAdvice(wind = 11f, strongWind = true))

        assertTrue(windy.meanLeanDegrees > calm.meanLeanDegrees + 15f)
        assertTrue(windy.swayAmplitudeDegrees > calm.swayAmplitudeDegrees + 6f)
        assertTrue(windy.swayFrequency > calm.swayFrequency)
        assertTrue(windy.billowStrength > calm.billowStrength)
    }

    @Test fun `sunny fast drying produces solar glow and evaporation wisps without rain`() {
        val params = laundryMotionParamsFor(
            sampleAdvice(rating = LaundryRating.GREAT, pace = DryingPace.FAST, uv = 9),
        )

        assertTrue(params.solarIntensity >= 0.9f)
        assertEquals(6, params.vaporWispCount)
        assertEquals(0f, params.rainIntensity, 0.001f)
        assertFalse(params.showAwning)
    }

    @Test fun `covered-only rain caution shows awning and keeps rain outside shelter`() {
        val params = laundryMotionParamsFor(
            sampleAdvice(rating = LaundryRating.COVERED_ONLY, pace = DryingPace.MODERATE, maxRain = 40),
        )

        assertTrue(params.showAwning)
        assertTrue(params.rainIntensity > 0.3f)
        assertTrue(params.rainOutsideAwningOnly)
    }

    @Test fun `sun scale grows directly with laundry drying score`() {
        val poor = laundryMotionParamsFor(sampleAdvice(score = 15, rating = LaundryRating.INDOOR, pace = DryingPace.DIFFICULT))
        val mid = laundryMotionParamsFor(sampleAdvice(score = 55, rating = LaundryRating.GOOD, pace = DryingPace.MODERATE))
        val great = laundryMotionParamsFor(sampleAdvice(score = 95, rating = LaundryRating.GREAT, pace = DryingPace.FAST))

        assertTrue(great.sunScale > mid.sunScale + 0.25f)
        assertTrue(mid.sunScale > poor.sunScale + 0.25f)
    }

    @Test fun `active rain dims solar glow and suppresses evaporation wisps`() {
        val params = laundryMotionParamsFor(
            sampleAdvice(
                score = 15,
                rating = LaundryRating.INDOOR,
                pace = DryingPace.SLOW,
                rainingNow = true,
                maxRain = 80,
                uv = 6,
            ),
        )

        assertTrue(params.solarIntensity <= 0.25f)
        assertEquals(0, params.vaporWispCount)
        assertEquals(1f, params.rainIntensity, 0.001f)
    }

    private fun sampleAdvice(
        score: Int = 78,
        rating: LaundryRating = LaundryRating.GOOD,
        pace: DryingPace = DryingPace.MODERATE,
        wind: Float = 2.5f,
        strongWind: Boolean = false,
        uv: Int? = 5,
        maxRain: Int? = 10,
        rainingNow: Boolean = false,
        coveredBalconyViable: Boolean = false,
    ) = LaundryAdvice(
        windowStart = Instant.parse("2026-07-15T00:00:00Z"),
        windowEnd = Instant.parse("2026-07-15T09:00:00Z"),
        windowLabel = "今日 08:00–17:00",
        isTomorrow = false,
        areaName = "臺北市信義區",
        sourceId = "F-D0047-061",
        score = score,
        evaporationScore = score,
        rating = rating,
        dryingPace = pace,
        summary = "測試摘要",
        averageTemperatureCelsius = 28,
        averageHumidityPercent = 66,
        averageWindMetersPerSecond = wind,
        maxRainChancePercent = maxRain,
        rainingNow = rainingNow,
        effectiveUvIndex = uv,
        uvSource = if (uv != null) LaundryUvSource.CURRENT else LaundryUvSource.NONE,
        strongUv = (uv ?: 0) >= 6,
        strongWind = strongWind,
        poorAirQualityAqi = null,
        coveredBalconyViable = coveredBalconyViable,
    )
}
