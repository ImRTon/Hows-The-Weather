package com.rton.howstheweather.domain

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class LaundryRating {
    /** Fast drying, low rain risk. */
    GREAT,

    /** Good drying conditions, low rain risk. */
    GOOD,

    /** Moderate rain risk; better under a covered balcony. */
    COVERED_ONLY,

    /** Dry weather, but low evaporation rate (cool, humid, or stagnant air). */
    SLOW,

    /** Raining, high rain probability, or extremely poor evaporation. */
    INDOOR,
}

enum class DryingPace {
    FAST,
    MODERATE,
    SLOW,
    DIFFICULT,
}

enum class LaundryUvSource {
    CURRENT,
    FORECAST,
    NONE,
}

data class LaundryAdvice(
    val windowStart: Instant,
    val windowEnd: Instant,
    /** Human-readable daytime drying window label, e.g. "今日 08:00–17:00" or "明日 08:00–17:00". */
    val windowLabel: String,
    val isTomorrow: Boolean,
    val areaName: String,
    val sourceId: String,
    /** Overall 0..100 outdoor laundry index after rain guardrails. */
    val score: Int,
    /** Pure physical 0..100 drying score from VPD, wind, and solar/UV before rain guardrails. */
    val evaporationScore: Int,
    val rating: LaundryRating,
    val dryingPace: DryingPace,
    val summary: String,
    val averageTemperatureCelsius: Int,
    val averageHumidityPercent: Int,
    val averageWindMetersPerSecond: Float,
    val maxRainChancePercent: Int?,
    val rainingNow: Boolean,
    val effectiveUvIndex: Int?,
    val uvSource: LaundryUvSource,
    val strongUv: Boolean,
    val strongWind: Boolean,
    val poorAirQualityAqi: Int?,
    val coveredBalconyViable: Boolean,
)

/**
 * Computes a practical laundry drying index over a fixed daytime drying window (08:00–17:00).
 *
 * - Before 08:00: evaluates today's 08:00–17:00 window.
 * - Between 08:00 and 15:00: evaluates today's remaining daytime window (now..17:00) and incorporates
 *   current rain state, live UV, and current AQI.
 * - From 15:00 onward: evaluates tomorrow's 08:00–17:00 window using forecast data only.
 *
 * Stage 1 estimates physical evaporation power across the daytime window using:
 * - Vapor Pressure Deficit (VPD) from temperature and relative humidity
 * - Airflow factor from wind speed (diminishing returns above light breeze)
 * - Solar heating boost from daytime solar angle, sky condition, and current/forecasted UV
 *
 * Stage 2 applies outdoor decision guardrails for rain, strong wind / typhoon, and poor air quality.
 */
object LaundryAdvisor {
    const val DAYTIME_START_HOUR = 8
    const val DAYTIME_END_HOUR = 17
    /** After this local hour, fewer than 2 hours of today's window remain, so switch to tomorrow. */
    const val TOMORROW_CUTOFF_HOUR = 15

    private const val FALLBACK_HUMIDITY = 75f
    private const val FALLBACK_WIND = 2f
    private const val WIND_BONUS_CAP_MPS = 10f
    private const val STRONG_WIND_MPS = 10f
    private const val RAIN_INDOOR_PERCENT = 60
    private const val RAIN_CAUTION_PERCENT = 30
    private const val STRONG_UV_THRESHOLD = 6
    private const val POOR_AQI_THRESHOLD = 101
    private val CURRENT_OBSERVATION_MAX_AGE: Duration = Duration.ofHours(2)

    internal data class DryingWindow(
        val start: Instant,
        val end: Instant,
        val label: String,
        val isTomorrow: Boolean,
        val isActiveNow: Boolean,
    )

    internal fun resolveWindow(now: Instant, zone: ZoneId): DryingWindow {
        val localNow = now.atZone(zone)
        val today = localNow.toLocalDate()
        val todayStart = today.atTime(LocalTime.of(DAYTIME_START_HOUR, 0)).atZone(zone).toInstant()
        val todayEnd = today.atTime(LocalTime.of(DAYTIME_END_HOUR, 0)).atZone(zone).toInstant()
        val cutoff = today.atTime(LocalTime.of(TOMORROW_CUTOFF_HOUR, 0)).atZone(zone).toInstant()

        return when {
            now.isBefore(todayStart) -> DryingWindow(
                start = todayStart,
                end = todayEnd,
                label = "今日 %02d:00–%02d:00".format(DAYTIME_START_HOUR, DAYTIME_END_HOUR),
                isTomorrow = false,
                isActiveNow = false,
            )
            now.isBefore(cutoff) -> {
                val startHour = localNow.hour
                DryingWindow(
                    start = now,
                    end = todayEnd,
                    label = "今日 %02d:00–%02d:00".format(startHour, DAYTIME_END_HOUR),
                    isTomorrow = false,
                    isActiveNow = true,
                )
            }
            else -> {
                val tomorrow = today.plusDays(1)
                val tomorrowStart = tomorrow.atTime(LocalTime.of(DAYTIME_START_HOUR, 0)).atZone(zone).toInstant()
                val tomorrowEnd = tomorrow.atTime(LocalTime.of(DAYTIME_END_HOUR, 0)).atZone(zone).toInstant()
                DryingWindow(
                    start = tomorrowStart,
                    end = tomorrowEnd,
                    label = "明日 %02d:00–%02d:00".format(DAYTIME_START_HOUR, DAYTIME_END_HOUR),
                    isTomorrow = true,
                    isActiveNow = false,
                )
            }
        }
    }

    fun advise(
        forecast: AreaForecast?,
        weekly: AreaForecast?,
        currentWeather: CurrentWeatherObservation?,
        airQuality: AirQualityObservation?,
        now: Instant,
        zone: ZoneId,
        rainingNow: Boolean = false,
        hasActiveTyphoon: Boolean = false,
    ): LaundryAdvice? {
        forecast ?: return null
        val window = resolveWindow(now, zone)
        val overlapping = forecast.periods.filter { it.endAt.isAfter(window.start) && it.startAt.isBefore(window.end) }
        if (overlapping.isEmpty()) return null

        val useLiveObservation = window.isActiveNow &&
            currentWeather != null &&
            !currentWeather.observedAt.isAfter(now.plus(Duration.ofMinutes(15))) &&
            Duration.between(currentWeather.observedAt, now) <= CURRENT_OBSERVATION_MAX_AGE

        val liveWeather = if (useLiveObservation) currentWeather else null
        val currentUv = liveWeather?.uvIndex
        val forecastUv = forecastUvFor(weekly, window.start, window.end)

        var totalWeightMinutes = 0f
        var weightedEvaporation = 0f
        var weightedTemp = 0f
        var weightedHumidity = 0f
        var weightedWind = 0f

        for (period in overlapping) {
            val segStart = if (period.startAt.isAfter(window.start)) period.startAt else window.start
            val segEnd = if (period.endAt.isBefore(window.end)) period.endAt else window.end
            val weightMinutes = Duration.between(segStart, segEnd).toMinutes().coerceAtLeast(1L).toFloat()

            val temp = periodTemperature(period, liveWeather) ?: continue
            val humidity = (period.relativeHumidityPercent?.toFloat()
                ?: liveWeather?.relativeHumidityPercent
                ?: FALLBACK_HUMIDITY).coerceIn(0f, 100f)
            val wind = (period.windSpeedMetersPerSecond?.toFloat()
                ?: liveWeather?.windSpeedMetersPerSecond
                ?: FALLBACK_WIND).coerceAtLeast(0f)

            val daylightWeight = daylightWeight(segStart, segEnd, zone)
            val isImmediateSegment = window.isActiveNow && !segStart.isAfter(now.plus(Duration.ofMinutes(30)))
            val solarBoost = solarBoost(
                daylightWeight = daylightWeight,
                weatherDescription = period.weatherDescription,
                weatherCode = period.weatherCode,
                liveUv = if (isImmediateSegment) currentUv else null,
                forecastUv = forecastUv,
            )

            val vpd = vaporPressureDeficitKpa(temp, humidity)
            val windFactor = 0.7f + 0.35f * sqrt(min(wind, WIND_BONUS_CAP_MPS))
            val evaporationIndex = vpd * windFactor * (1f + solarBoost)

            totalWeightMinutes += weightMinutes
            weightedEvaporation += evaporationIndex * weightMinutes
            weightedTemp += temp * weightMinutes
            weightedHumidity += humidity * weightMinutes
            weightedWind += wind * weightMinutes
        }

        if (totalWeightMinutes <= 0f) return null

        val meanEvaporation = weightedEvaporation / totalWeightMinutes
        val avgTemp = (weightedTemp / totalWeightMinutes).roundToInt()
        val avgHumidity = (weightedHumidity / totalWeightMinutes).roundToInt()
        val avgWind = weightedWind / totalWeightMinutes

        val evaporationScore = evaporationToScore(meanEvaporation)
        val dryingPace = paceFor(evaporationScore)

        val maxRain = overlapping.mapNotNull(AreaForecastPeriod::precipitationProbabilityPercent).maxOrNull()
        val maxWind = overlapping.mapNotNull(AreaForecastPeriod::windSpeedMetersPerSecond).maxOrNull()?.toFloat()
            ?: liveWeather?.windSpeedMetersPerSecond
            ?: avgWind
        val strongWind = hasActiveTyphoon || maxWind >= STRONG_WIND_MPS

        val (effectiveUv, uvSource) = when {
            currentUv != null -> currentUv to LaundryUvSource.CURRENT
            forecastUv != null -> forecastUv to LaundryUvSource.FORECAST
            else -> null to LaundryUvSource.NONE
        }

        val effectiveRainingNow = window.isActiveNow && rainingNow
        val rainBlocked = effectiveRainingNow || (maxRain ?: 0) >= RAIN_INDOOR_PERCENT
        val rainCaution = !rainBlocked && (maxRain ?: 0) >= RAIN_CAUTION_PERCENT

        val score = when {
            effectiveRainingNow -> min(evaporationScore, 15)
            (maxRain ?: 0) >= RAIN_INDOOR_PERCENT -> min(evaporationScore, 25)
            rainCaution -> min(evaporationScore, 55)
            else -> evaporationScore
        }

        val rating = when {
            rainBlocked -> LaundryRating.INDOOR
            rainCaution -> LaundryRating.COVERED_ONLY
            evaporationScore >= 75 -> LaundryRating.GREAT
            evaporationScore >= 50 -> LaundryRating.GOOD
            evaporationScore >= 25 -> LaundryRating.SLOW
            else -> LaundryRating.INDOOR
        }

        val strongUv = !rainBlocked && (effectiveUv ?: 0) >= STRONG_UV_THRESHOLD
        val poorAqi = if (!window.isTomorrow) airQuality?.aqi?.takeIf { it >= POOR_AQI_THRESHOLD } else null
        val coveredBalconyViable = rainBlocked && dryingPace in setOf(DryingPace.FAST, DryingPace.MODERATE)

        val summary = buildSummary(
            rating = rating,
            dryingPace = dryingPace,
            isTomorrow = window.isTomorrow,
            rainingNow = effectiveRainingNow,
            maxRain = maxRain,
            avgHumidity = avgHumidity,
            avgWind = avgWind,
            avgTemp = avgTemp,
            strongUv = strongUv,
            coveredBalconyViable = coveredBalconyViable,
        )

        return LaundryAdvice(
            windowStart = window.start,
            windowEnd = window.end,
            windowLabel = window.label,
            isTomorrow = window.isTomorrow,
            areaName = forecast.displayName,
            sourceId = forecast.sourceId,
            score = score,
            evaporationScore = evaporationScore,
            rating = rating,
            dryingPace = dryingPace,
            summary = summary,
            averageTemperatureCelsius = avgTemp,
            averageHumidityPercent = avgHumidity,
            averageWindMetersPerSecond = avgWind,
            maxRainChancePercent = maxRain,
            rainingNow = effectiveRainingNow,
            effectiveUvIndex = effectiveUv,
            uvSource = uvSource,
            strongUv = strongUv,
            strongWind = strongWind,
            poorAirQualityAqi = poorAqi,
            coveredBalconyViable = coveredBalconyViable,
        )
    }

    /** Saturation vapor pressure deficit in kPa (Tetens formula). */
    internal fun vaporPressureDeficitKpa(celsius: Float, humidityPercent: Float): Float {
        val saturation = 0.6108f * exp(17.27f * celsius / (celsius + 237.3f))
        return (saturation * (1f - humidityPercent.coerceIn(0f, 100f) / 100f)).coerceAtLeast(0f)
    }

    /**
     * Piecewise-linear mapping from physical evaporation index E to 0..100 score.
     * Calibrated for Taiwan's daytime climate:
     * - E <= 0.25 (cold/humid winter): <= 18
     * - E = 0.45 (cool/humid): 35
     * - E = 0.80 (mild breezy): 58
     * - E = 1.30 (warm sunny/breezy): 82
     * - E >= 1.90 (hot dry/sunny): 100
     */
    internal fun evaporationToScore(evaporationIndex: Float): Int {
        val e = evaporationIndex.coerceAtLeast(0f)
        val raw = when {
            e <= 0.45f -> (e / 0.45f) * 35f
            e <= 0.80f -> 35f + ((e - 0.45f) / 0.35f) * 23f
            e <= 1.30f -> 58f + ((e - 0.80f) / 0.50f) * 24f
            e <= 1.90f -> 82f + ((e - 1.30f) / 0.60f) * 18f
            else -> 100f
        }
        return raw.roundToInt().coerceIn(0, 100)
    }

    internal fun paceFor(evaporationScore: Int): DryingPace = when {
        evaporationScore >= 75 -> DryingPace.FAST
        evaporationScore >= 50 -> DryingPace.MODERATE
        evaporationScore >= 25 -> DryingPace.SLOW
        else -> DryingPace.DIFFICULT
    }

    private fun periodTemperature(
        period: AreaForecastPeriod,
        currentWeather: CurrentWeatherObservation?,
    ): Float? {
        val minT = period.minimumTemperatureCelsius
        val maxT = period.maximumTemperatureCelsius
        return when {
            minT != null && maxT != null -> (minT + maxT) / 2f
            minT != null -> minT.toFloat()
            maxT != null -> maxT.toFloat()
            else -> currentWeather?.temperatureCelsius
        }
    }

    /**
     * Estimates effective daytime solar weight in 0..1 across [start, end).
     * Midday (10..14) carries weight 1.0; morning/afternoon shoulders taper down.
     */
    internal fun daylightWeight(start: Instant, end: Instant, zone: ZoneId): Float {
        if (!end.isAfter(start)) return 0f
        var cursor = start
        var sum = 0f
        var count = 0
        while (cursor.isBefore(end)) {
            val hour = cursor.atZone(zone).hour
            sum += when (hour) {
                in 10..14 -> 1.0f
                9, 15 -> 0.75f
                8, 16 -> 0.45f
                7, 17 -> 0.2f
                else -> 0f
            }
            count++
            cursor = cursor.plus(Duration.ofHours(1))
        }
        return if (count == 0) 0f else sum / count
    }

    internal fun solarBoost(
        daylightWeight: Float,
        weatherDescription: String,
        weatherCode: String?,
        liveUv: Int?,
        forecastUv: Int?,
    ): Float {
        if (daylightWeight <= 0f) return 0f

        val skyFactor = skyClarityFactor(weatherDescription, weatherCode)
        // Prefer live observed UV when available because it directly reflects current cloud attenuation.
        val uvFactor = when {
            liveUv != null -> uvToSolarBoost(liveUv)
            forecastUv != null -> uvToSolarBoost(forecastUv) * (0.4f + 0.6f * skyFactor)
            else -> 0.32f * skyFactor
        }
        return (uvFactor * daylightWeight).coerceIn(0f, 0.42f)
    }

    private fun uvToSolarBoost(uv: Int): Float = when {
        uv >= 8 -> 0.40f
        uv >= 6 -> 0.32f
        uv >= 3 -> 0.20f
        uv >= 1 -> 0.08f
        else -> 0f
    }

    private fun skyClarityFactor(description: String, code: String?): Float {
        val codeInt = code?.trim()?.toIntOrNull()
        if (codeInt != null) {
            return when (codeInt) {
                1 -> 1.0f // 晴
                2, 3 -> 0.75f // 晴時多雲 / 多雲時晴
                4 -> 0.45f // 多雲
                5, 6 -> 0.25f // 多雲時陰 / 陰時多雲
                7 -> 0.1f // 陰
                else -> 0.05f // 雨天類
            }
        }
        return when {
            "雨" in description || "雷" in description -> 0.05f
            "陰" in description && "晴" !in description -> 0.15f
            "晴" in description && "多雲" !in description -> 1.0f
            "晴" in description -> 0.75f
            "多雲" in description -> 0.45f
            else -> 0.3f
        }
    }

    private fun forecastUvFor(weekly: AreaForecast?, start: Instant, end: Instant): Int? =
        weekly?.periods
            ?.filter { it.endAt.isAfter(start) && it.startAt.isBefore(end) }
            ?.mapNotNull(AreaForecastPeriod::uvIndex)
            ?.maxOrNull()

    private fun buildSummary(
        rating: LaundryRating,
        dryingPace: DryingPace,
        isTomorrow: Boolean,
        rainingNow: Boolean,
        maxRain: Int?,
        avgHumidity: Int,
        avgWind: Float,
        avgTemp: Int,
        strongUv: Boolean,
        coveredBalconyViable: Boolean,
    ): String {
        val dayPrefix = if (isTomorrow) "明日白天" else "今日白天"
        return when (rating) {
            LaundryRating.INDOOR -> when {
                rainingNow && coveredBalconyViable -> "目前有雨，不建議露天；有遮雨處仍可晾乾"
                rainingNow -> "目前有雨，建議改用室內除濕或烘衣"
                (maxRain ?: 0) >= RAIN_INDOOR_PERCENT && coveredBalconyViable ->
                    "${dayPrefix}降雨機率 ${maxRain}%，建議移至有遮雨處"
                (maxRain ?: 0) >= RAIN_INDOOR_PERCENT ->
                    "${dayPrefix}降雨機率 ${maxRain}%，建議室內除濕或烘衣"
                avgTemp <= 17 && avgHumidity >= 80 -> "${dayPrefix}濕冷不易蒸發，建議搭配除濕機或烘衣"
                else -> "${dayPrefix}潮濕且乾燥慢，建議搭配除濕機"
            }

            LaundryRating.COVERED_ONLY -> when (dryingPace) {
                DryingPace.FAST, DryingPace.MODERATE ->
                    "${dayPrefix}乾燥條件尚可，但降雨機率 ${maxRain}%，建議放有遮雨處"
                DryingPace.SLOW, DryingPace.DIFFICULT ->
                    "${dayPrefix}降雨機率 ${maxRain}% 且乾得慢，建議放有遮雨處或除濕"
            }

            LaundryRating.GREAT -> when {
                strongUv && avgWind >= 2f -> "${dayPrefix}日照與通風佳，厚重衣物也容易乾"
                strongUv -> "${dayPrefix}日照充足適合曬被，深色衣物建議翻面"
                else -> "${dayPrefix}溫濕度與通風佳，衣物很快就能晾乾"
            }

            LaundryRating.GOOD -> when {
                avgHumidity >= 78 -> "${dayPrefix}略偏潮濕，但溫度與風速足夠晾乾一般衣物"
                else -> "${dayPrefix}條件穩定，一般衣物可放心晾曬"
            }

            LaundryRating.SLOW -> when {
                avgHumidity >= 80 && avgWind < 2f -> "${dayPrefix}濕度偏高且風小，厚衣建議搭配風扇或除濕"
                avgTemp <= 18 -> "${dayPrefix}氣溫偏低蒸發較慢，建議提早晾曬"
                else -> "${dayPrefix}乾燥速度偏慢，厚重衣物可能不易乾透"
            }
        }
    }
}
