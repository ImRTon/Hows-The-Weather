package com.rton.howstheweather.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rton.howstheweather.domain.HomeUiState
import com.rton.howstheweather.domain.LaundryAdvice
import com.rton.howstheweather.domain.LaundryAdvisor
import com.rton.howstheweather.domain.LaundryRating
import com.rton.howstheweather.domain.LaundryUvSource
import com.rton.howstheweather.domain.RainState
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

private val LAUNDRY_RAINING_STATES = setOf(
    RainState.LIGHT,
    RainState.MODERATE,
    RainState.HEAVY,
    RainState.EXTREME,
)

private val LaundryEaseOut = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

@Composable
internal fun rememberLaundryAdvice(state: HomeUiState, now: Instant, zone: ZoneId): LaundryAdvice? {
    val rainingNow = state.decision.state in LAUNDRY_RAINING_STATES
    val hasActiveTyphoon = state.tropicalCyclones.isNotEmpty()
    return remember(
        state.areaForecast,
        state.weeklyForecast,
        state.currentWeather,
        state.airQuality,
        now,
        zone,
        rainingNow,
        hasActiveTyphoon,
    ) {
        LaundryAdvisor.advise(
            forecast = state.areaForecast,
            weekly = state.weeklyForecast,
            currentWeather = state.currentWeather,
            airQuality = state.airQuality,
            now = now,
            zone = zone,
            rainingNow = rainingNow,
            hasActiveTyphoon = hasActiveTyphoon,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LaundryAdviceCard(
    advice: LaundryAdvice,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val reduceMotion = rememberReduceMotion()
    val targetAccent = ratingAccentColor(advice.rating, dark)
    val accent by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = if (reduceMotion) snap() else tween(durationMillis = 300, easing = LaundryEaseOut),
        label = "laundryAccent",
    )
    val animatedScore by animateIntAsState(
        targetValue = advice.score,
        animationSpec = if (reduceMotion) snap() else tween(durationMillis = 480, easing = LaundryEaseOut),
        label = "laundryScore",
    )

    val ratingText = ratingLabel(advice.rating)
    val metricsLine = laundryMetricsLine(advice)
    val hazards = laundryHazardNotes(advice)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.clearAndSetSemantics {
                contentDescription = buildString {
                    append(advice.windowLabel).append(" 曬衣指數 ").append(advice.score).append(" 分，").append(ratingText)
                    append("，").append(advice.summary)
                    append("，").append(metricsLine)
                }
                progressBarRangeInfo = ProgressBarRangeInfo(advice.score.toFloat(), 0f..100f)
            },
        ) {
            LaundryDryingAnimation(
                advice = advice,
                accent = accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
            )

            Column(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = "$animatedScore",
                        modifier = Modifier.alignByBaseline(),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = ratingText,
                        modifier = Modifier.alignByBaseline(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                    )
                }

                Text(
                    text = advice.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface,
                )

                Text(
                    text = metricsLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (hazards.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        hazards.forEach { (icon, text) ->
                            LaundryHazardChip(icon = icon, label = text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LaundryHazardChip(
    icon: ImageVector,
    label: String,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surface.copy(alpha = 0.55f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = colors.primary,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurface,
            )
        }
    }
}

private fun ratingLabel(rating: LaundryRating): String = when (rating) {
    LaundryRating.GREAT -> "非常適合"
    LaundryRating.GOOD -> "適合曬衣"
    LaundryRating.COVERED_ONLY -> "建議有遮雨處"
    LaundryRating.SLOW -> "乾得慢"
    LaundryRating.INDOOR -> "不建議露天"
}

private fun ratingAccentColor(rating: LaundryRating, dark: Boolean): Color = when (rating) {
    LaundryRating.GREAT -> if (dark) Color(0xFF4FD1C5) else Color(0xFF0E7C7B)
    LaundryRating.GOOD -> if (dark) Color(0xFF6CC4A1) else Color(0xFF2B7A57)
    LaundryRating.COVERED_ONLY -> if (dark) Color(0xFFF2B84B) else Color(0xFFB76E00)
    LaundryRating.SLOW -> if (dark) Color(0xFF90A8D0) else Color(0xFF4A648C)
    LaundryRating.INDOOR -> if (dark) Color(0xFFEF7A6D) else Color(0xFFC43D32)
}

private fun laundryMetricsLine(advice: LaundryAdvice): String = buildList {
    add("${advice.averageTemperatureCelsius}°")
    add("濕度 ${advice.averageHumidityPercent}%")
    add("風 ${advice.averageWindMetersPerSecond.roundToInt()} m/s")
    advice.maxRainChancePercent?.let { add("降雨 $it%") }
    advice.effectiveUvIndex?.let { uv ->
        val prefix = if (advice.uvSource == LaundryUvSource.CURRENT) "即時 UV" else "UV"
        add("$prefix $uv")
    }
}.joinToString(" · ")

private fun laundryHazardNotes(advice: LaundryAdvice): List<Pair<ImageVector, String>> = buildList {
    if (advice.strongWind) {
        add(Icons.Default.Air to "風勢偏強 · 請夾緊衣物")
    }
    advice.poorAirQualityAqi?.let { aqi ->
        add(Icons.Default.Cloud to "空品不佳 · AQI $aqi")
    }
}
