package com.rton.howstheweather.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaundryAdvisorTest {
    private val zone = ZoneId.of("Asia/Taipei")

    @Test fun `early morning evaluates today 08_00 to 17_00 without live rain override`() {
        val now = taipei(2026, 7, 15, 6, 30)
        val dayStart = taipei(2026, 7, 15, 8, 0)
        val advice = advise(
            now = now,
            periods = listOf(
                period(dayStart, 0, 30, 32, humidity = 65, wind = 3, rain = 10, desc = "晴", code = "01"),
                period(dayStart, 3, 32, 34, humidity = 60, wind = 3, rain = 10, desc = "晴", code = "01"),
                period(dayStart, 6, 31, 33, humidity = 64, wind = 2, rain = 10, desc = "晴時多雲", code = "02"),
            ),
            weeklyPeriods = listOf(weeklyDayPeriod(2026, 7, 15, uv = 9)),
            rainingNow = true, // pre-dawn shower should not force today's 08:00-17:00 window indoor
        )!!

        assertEquals("今日 08:00–17:00", advice.windowLabel)
        assertFalse(advice.isTomorrow)
        assertFalse(advice.rainingNow)
        assertEquals(LaundryRating.GREAT, advice.rating)
        assertEquals(LaundryUvSource.FORECAST, advice.uvSource)
        assertEquals(9, advice.effectiveUvIndex)
    }

    @Test fun `midday evaluates remaining today window and uses live UV`() {
        val now = taipei(2026, 7, 15, 10, 0)
        val advice = advise(
            now = now,
            periods = listOf(
                period(now, 0, 31, 33, humidity = 65, wind = 3, rain = 10, desc = "晴", code = "01"),
                period(now, 3, 32, 34, humidity = 62, wind = 3, rain = 10, desc = "晴時多雲", code = "02"),
                period(now, 6, 30, 32, humidity = 66, wind = 2, rain = 10, desc = "晴時多雲", code = "02"),
            ),
            current = currentObservation(now, uvIndex = 9),
            weeklyPeriods = listOf(weeklyDayPeriod(2026, 7, 15, uv = 10)),
        )!!

        assertEquals("今日 10:00–17:00", advice.windowLabel)
        assertFalse(advice.isTomorrow)
        assertEquals(LaundryRating.GREAT, advice.rating)
        assertEquals(DryingPace.FAST, advice.dryingPace)
        assertTrue(advice.score >= 80)
        assertEquals(9, advice.effectiveUvIndex)
        assertEquals(LaundryUvSource.CURRENT, advice.uvSource)
        assertTrue(advice.strongUv)
    }

    @Test fun `evening switches to tomorrow 08_00 to 17_00 and ignores tonight rain and current AQI`() {
        val now = taipei(2026, 5, 10, 21, 0)
        val tomorrowStart = taipei(2026, 5, 11, 8, 0)
        val advice = advise(
            now = now,
            periods = listOf(
                period(now, 0, 21, 22, humidity = 90, wind = 1, rain = 80, desc = "陣雨", code = "08"),
                period(tomorrowStart, 0, 26, 28, humidity = 65, wind = 3, rain = 10, desc = "晴", code = "01"),
                period(tomorrowStart, 3, 28, 30, humidity = 60, wind = 3, rain = 10, desc = "晴", code = "01"),
                period(tomorrowStart, 6, 27, 29, humidity = 64, wind = 2, rain = 10, desc = "晴時多雲", code = "02"),
            ),
            current = currentObservation(now, uvIndex = 0),
            weeklyPeriods = listOf(
                weeklyDayPeriod(2026, 5, 10, uv = 2),
                weeklyDayPeriod(2026, 5, 11, uv = 8),
            ),
            airQuality = AirQualityObservation(
                stationName = "古亭",
                coordinate = GeoPoint(25.02, 121.53),
                aqi = 135,
                status = "對敏感族群不健康",
                primaryPollutant = "細懸浮微粒",
                observedAt = now,
            ),
            rainingNow = true,
        )!!

        assertEquals("明日 08:00–17:00", advice.windowLabel)
        assertTrue(advice.isTomorrow)
        assertFalse(advice.rainingNow)
        assertEquals(LaundryRating.GREAT, advice.rating)
        assertEquals(8, advice.effectiveUvIndex)
        assertEquals(LaundryUvSource.FORECAST, advice.uvSource)
        assertTrue(advice.strongUv)
        assertNull(advice.poorAirQualityAqi)
    }

    @Test fun `same relative humidity dries much better in summer heat than winter cold`() {
        val now = taipei(2026, 7, 15, 10, 0)
        val warm = advise(
            now = now,
            periods = listOf(period(now, 0, 31, 33, humidity = 75, wind = 2, rain = 10, desc = "多雲", code = "04")),
            weeklyPeriods = listOf(weeklyDayPeriod(2026, 7, 15, uv = 6)),
        )!!
        val cold = advise(
            now = now,
            periods = listOf(period(now, 0, 13, 15, humidity = 75, wind = 2, rain = 10, desc = "陰", code = "07")),
            weeklyPeriods = listOf(weeklyDayPeriod(2026, 7, 15, uv = 2)),
        )!!

        assertTrue(
            "Expected warm score (${warm.evaporationScore}) >> cold score (${cold.evaporationScore})",
            warm.evaporationScore - cold.evaporationScore >= 30,
        )
        assertTrue(warm.rating == LaundryRating.GREAT || warm.rating == LaundryRating.GOOD)
        assertTrue(cold.rating == LaundryRating.SLOW || cold.rating == LaundryRating.INDOOR)
    }

    @Test fun `live UV boosts drying score more than overcast zero UV under same temp and humidity`() {
        val now = taipei(2026, 5, 10, 11, 0)
        val basePeriod = period(now, 0, 23, 25, humidity = 72, wind = 2, rain = 10, desc = "多雲", code = "04")

        val highUv = advise(now, listOf(basePeriod), current = currentObservation(now, uvIndex = 9))!!
        val zeroUv = advise(now, listOf(basePeriod), current = currentObservation(now, uvIndex = 0))!!

        assertTrue(highUv.evaporationScore > zeroUv.evaporationScore)
        assertEquals(LaundryUvSource.CURRENT, highUv.uvSource)
        assertTrue(highUv.strongUv)
        assertFalse(zeroUv.strongUv)
    }

    @Test fun `active rain during daytime forces indoor rating while noting covered balcony viability`() {
        val now = taipei(2026, 7, 15, 10, 0)
        val advice = advise(
            now = now,
            periods = listOf(period(now, 0, 30, 32, humidity = 70, wind = 3, rain = 70, desc = "短暫陣雨", code = "08")),
            rainingNow = true,
        )!!

        assertEquals(LaundryRating.INDOOR, advice.rating)
        assertTrue(advice.score <= 15)
        assertTrue(advice.coveredBalconyViable)
        assertFalse(advice.strongUv)
    }

    @Test fun `moderate rain probability recommends covered balcony`() {
        val now = taipei(2026, 7, 15, 10, 0)
        val advice = advise(
            now = now,
            periods = listOf(period(now, 0, 28, 30, humidity = 70, wind = 2, rain = 40, desc = "多雲短暫陣雨", code = "08")),
            weeklyPeriods = listOf(weeklyDayPeriod(2026, 7, 15, uv = 6)),
        )!!

        assertEquals(LaundryRating.COVERED_ONLY, advice.rating)
        assertTrue(advice.score <= 55)
    }

    @Test fun `flags strong wind and poor air quality during today window`() {
        val now = taipei(2026, 11, 15, 11, 0)
        val advice = advise(
            now = now,
            periods = listOf(period(now, 0, 24, 26, humidity = 65, wind = 11, rain = 10, desc = "晴", code = "01")),
            airQuality = AirQualityObservation(
                stationName = "古亭",
                coordinate = GeoPoint(25.02, 121.53),
                aqi = 128,
                status = "對敏感族群不健康",
                primaryPollutant = "細懸浮微粒",
                observedAt = now,
            ),
        )!!

        assertTrue(advice.strongWind)
        assertEquals(128, advice.poorAirQualityAqi)
    }

    @Test fun `returns null when forecast is missing`() {
        val now = taipei(2026, 11, 15, 11, 0)
        assertNull(
            LaundryAdvisor.advise(
                forecast = null,
                weekly = null,
                currentWeather = null,
                airQuality = null,
                now = now,
                zone = zone,
            ),
        )
    }

    private fun taipei(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Instant =
        LocalDate.of(year, month, day).atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant()

    private fun weeklyDayPeriod(year: Int, month: Int, day: Int, uv: Int) = AreaForecastPeriod(
        startAt = taipei(year, month, day, 6, 0),
        endAt = taipei(year, month, day, 18, 0),
        precipitationProbabilityPercent = 10,
        minimumTemperatureCelsius = 24,
        maximumTemperatureCelsius = 30,
        weatherDescription = "晴",
        weatherCode = "01",
        uvIndex = uv,
    )

    private fun advise(
        now: Instant,
        periods: List<AreaForecastPeriod>,
        current: CurrentWeatherObservation? = null,
        weeklyPeriods: List<AreaForecastPeriod> = emptyList(),
        airQuality: AirQualityObservation? = null,
        rainingNow: Boolean = false,
        hasActiveTyphoon: Boolean = false,
    ): LaundryAdvice? {
        val forecast = AreaForecast(
            target = GeoPoint(25.033, 121.565),
            areaCoordinate = GeoPoint(25.033, 121.565),
            countyName = "臺北市",
            districtName = "信義區",
            periods = periods,
            sourceId = "F-D0047-061",
        )
        val weekly = weeklyPeriods.takeIf { it.isNotEmpty() }?.let { list ->
            AreaForecast(
                target = GeoPoint(25.033, 121.565),
                areaCoordinate = GeoPoint(25.033, 121.565),
                countyName = "臺北市",
                districtName = "信義區",
                periods = list,
                sourceId = "F-D0047-063",
            )
        }
        return LaundryAdvisor.advise(
            forecast = forecast,
            weekly = weekly,
            currentWeather = current,
            airQuality = airQuality,
            now = now,
            zone = zone,
            rainingNow = rainingNow,
            hasActiveTyphoon = hasActiveTyphoon,
        )
    }

    private fun period(
        base: Instant,
        offsetHours: Long,
        minTemp: Int,
        maxTemp: Int,
        humidity: Int = 70,
        wind: Int = 2,
        rain: Int = 10,
        desc: String = "多雲",
        code: String = "04",
    ) = AreaForecastPeriod(
        startAt = base.plusSeconds(offsetHours * 3600L),
        endAt = base.plusSeconds((offsetHours + 3) * 3600L),
        precipitationProbabilityPercent = rain,
        minimumTemperatureCelsius = minTemp,
        maximumTemperatureCelsius = maxTemp,
        weatherDescription = desc,
        weatherCode = code,
        relativeHumidityPercent = humidity,
        windSpeedMetersPerSecond = wind,
    )

    private fun currentObservation(now: Instant, uvIndex: Int?) = CurrentWeatherObservation(
        stationName = "臺北",
        coordinate = GeoPoint(25.037, 121.515),
        weatherDescription = "晴",
        temperatureCelsius = 28f,
        relativeHumidityPercent = 65f,
        windSpeedMetersPerSecond = 2.5f,
        windDirectionDegrees = 90f,
        precipitationTodayMillimeters = 0f,
        airPressureHectopascals = 1012f,
        uvIndex = uvIndex,
        observedAt = now.minusSeconds(600),
        sourceId = "O-A0003-001",
    )
}
