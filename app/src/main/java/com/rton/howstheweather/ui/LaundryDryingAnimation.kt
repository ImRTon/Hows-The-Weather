package com.rton.howstheweather.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.rton.howstheweather.domain.DryingPace
import com.rton.howstheweather.domain.LaundryAdvice
import com.rton.howstheweather.domain.LaundryRating
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class LaundryMotionParams(
    /** Steady wind lean in degrees (0..26). */
    val meanLeanDegrees: Float,
    /** Gust sway amplitude in degrees (1.5..14). */
    val swayAmplitudeDegrees: Float,
    /** Oscillation angular speed in rad/s. */
    val swayFrequency: Float,
    /** Normalized fabric billow intensity (0..1). */
    val billowStrength: Float,
    /** Normalized sun size (0.18..1.0) driven directly by the laundry score. */
    val sunScale: Float,
    /** Normalized solar glow & ray intensity (0..1). */
    val solarIntensity: Float,
    /** Number of rising evaporation wisps (0..6). */
    val vaporWispCount: Int,
    /** Whether to render a protective balcony awning above the clothesline. */
    val showAwning: Boolean,
    /** Rain streak intensity (0 = dry, 0.45 = outer shower, 1.0 = full rain). */
    val rainIntensity: Float,
    /** Whether rain falls only outside the sheltered awning zone. */
    val rainOutsideAwningOnly: Boolean,
    /** Humid low-lying mist / clinging droplet intensity (0..1). */
    val humidMistIntensity: Float,
)

internal fun laundryMotionParamsFor(advice: LaundryAdvice): LaundryMotionParams {
    val wind = advice.averageWindMetersPerSecond.coerceIn(0f, 15f)
    val windNorm = (wind / 10f).coerceIn(0f, 1f)
    val meanLean = (windNorm * 22f + if (advice.strongWind) 4f else 0f).coerceIn(0f, 26f)
    val swayAmp = (1.6f + windNorm * 9.5f + if (advice.strongWind) 3f else 0f).coerceIn(1.6f, 14f)
    val swayFreq = 1.35f + windNorm * 2.4f
    val billow = (windNorm * 0.85f + if (advice.strongWind) 0.15f else 0f).coerceIn(0f, 1f)

    val rainBlocked = advice.rating == LaundryRating.INDOOR &&
        (advice.rainingNow || (advice.maxRainChancePercent ?: 0) >= 60)
    val coveredCaution = advice.rating == LaundryRating.COVERED_ONLY

    val scoreNorm = (advice.score / 100f).coerceIn(0f, 1f)
    val sunScale = (0.18f + scoreNorm * 0.82f).coerceIn(0.18f, 1f)

    val uv = advice.effectiveUvIndex ?: 0
    val uvBoost = (uv / 10f).coerceIn(0f, 1f) * 0.25f
    val solar = when {
        rainBlocked -> (0.12f + scoreNorm * 0.15f).coerceIn(0f, 0.25f)
        coveredCaution -> (0.35f + scoreNorm * 0.35f + uvBoost * 0.5f).coerceIn(0.3f, 0.72f)
        else -> (0.28f + scoreNorm * 0.57f + uvBoost).coerceIn(0.28f, 1f)
    }

    val vaporCount = when {
        rainBlocked -> 0
        advice.dryingPace == DryingPace.FAST -> 6
        advice.dryingPace == DryingPace.MODERATE -> 4
        advice.dryingPace == DryingPace.SLOW -> 1
        else -> 0
    }

    val showAwning = coveredCaution || (rainBlocked && advice.coveredBalconyViable)
    val rainIntensity = when {
        advice.rainingNow -> 1.0f
        rainBlocked -> 0.78f
        coveredCaution -> 0.48f
        else -> 0f
    }
    val rainOutsideOnly = showAwning && (coveredCaution || advice.coveredBalconyViable)

    val humidMist = when {
        rainBlocked -> 0.45f
        advice.dryingPace == DryingPace.DIFFICULT -> 0.85f
        advice.dryingPace == DryingPace.SLOW -> 0.5f
        else -> 0f
    }

    return LaundryMotionParams(
        meanLeanDegrees = meanLean,
        swayAmplitudeDegrees = swayAmp,
        swayFrequency = swayFreq,
        billowStrength = billow,
        sunScale = sunScale,
        solarIntensity = solar,
        vaporWispCount = vaporCount,
        showAwning = showAwning,
        rainIntensity = rainIntensity,
        rainOutsideAwningOnly = rainOutsideOnly,
        humidMistIntensity = humidMist,
    )
}

@Composable
internal fun LaundryDryingAnimation(
    advice: LaundryAdvice,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = rememberReduceMotion()
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val params = remember(advice) { laundryMotionParamsFor(advice) }
    val latestParams by rememberUpdatedState(params)

    val animatedSunScale = remember { Animatable(if (reduceMotion) params.sunScale else 0.2f) }
    LaunchedEffect(params.sunScale, reduceMotion) {
        if (reduceMotion) {
            animatedSunScale.snapTo(params.sunScale)
        } else {
            animatedSunScale.animateTo(
                params.sunScale,
                spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
            )
        }
    }

    var resumed by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }

    val state = remember { LaundryAnimationState() }
    var frameTick by remember { mutableLongStateOf(0L) }

    LaunchedEffect(reduceMotion, resumed) {
        if (reduceMotion) {
            state.timeSeconds = 0.6f
            frameTick++
            return@LaunchedEffect
        }
        if (!resumed) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                last = now
                state.step(dt, latestParams)
                frameTick = now
            }
        }
    }

    Canvas(modifier.clearAndSetSemantics { }) {
        // Read frameTick so Compose invalidates the draw phase on each animation frame.
        if (frameTick < 0L) return@Canvas
        state.draw(
            scope = this,
            params = params,
            sunScale = animatedSunScale.value,
            accent = accent,
            onSurface = colors.onSurface,
            onSurfaceVariant = colors.onSurfaceVariant,
            dark = dark,
        )
    }
}

private class LaundryAnimationState {
    var timeSeconds = 0f
    private val linePath = Path()
    private val garmentPath = Path()
    private val wispPath = Path()
    private val breezePath = Path()

    fun step(dt: Float, params: LaundryMotionParams) {
        // Slightly advance faster under brisker wind so gust rhythms feel organic.
        timeSeconds += dt * (0.85f + params.billowStrength * 0.35f)
    }

    fun draw(
        scope: DrawScope,
        params: LaundryMotionParams,
        sunScale: Float,
        accent: Color,
        onSurface: Color,
        onSurfaceVariant: Color,
        dark: Boolean,
    ): Unit = with(scope) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return

        val sunColor = if (dark) Color(0xFFFFCF5C) else Color(0xFFF39C12)
        val sunCoreColor = if (dark) Color(0xFFFFE6A3) else Color(0xFFFFCA4B)
        val rainColor = if (dark) Color(0xFF9EE4FF) else Color(0xFF28738A)
        val mistColor = if (dark) Color(0xFF8FAAC4) else Color(0xFF6B8196)

        // 1. Score-driven animated sun in the upper right: radius, glow, and rays scale with drying score.
        val pulse = 1f + 0.045f * sin(timeSeconds * 1.5f)
        val sunCenter = Offset(w * 0.84f, h * 0.34f)
        val coreRadius = h * (0.075f + 0.145f * sunScale) * pulse
        val glowRadius = coreRadius * (2.6f + 1.4f * params.solarIntensity)
        val sunAlpha = (0.28f + 0.68f * params.solarIntensity).coerceIn(0.24f, 0.96f)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    sunColor.copy(alpha = 0.34f * sunAlpha),
                    sunColor.copy(alpha = 0.12f * sunAlpha),
                    Color.Transparent,
                ),
                center = sunCenter,
                radius = glowRadius,
            ),
            radius = glowRadius,
            center = sunCenter,
        )

        // Crisp rotating solar rays when the sun is prominent enough to represent good drying.
        if (sunScale >= 0.42f && params.rainIntensity < 0.7f) {
            val rayCount = 8
            val rayAlpha = ((sunScale - 0.38f) / 0.62f).coerceIn(0f, 1f) * sunAlpha * 0.58f
            val innerR = coreRadius * 1.32f
            val outerR = coreRadius * (1.62f + 0.36f * sunScale)
            val spin = timeSeconds * 0.22f
            for (i in 0 until rayCount) {
                val theta = spin + (i * 2f * PI.toFloat() / rayCount)
                val dx = cos(theta)
                val dy = sin(theta)
                drawLine(
                    color = sunColor.copy(alpha = rayAlpha),
                    start = Offset(sunCenter.x + dx * innerR, sunCenter.y + dy * innerR),
                    end = Offset(sunCenter.x + dx * outerR, sunCenter.y + dy * outerR),
                    strokeWidth = 1.8f.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }

        drawCircle(
            color = sunColor.copy(alpha = sunAlpha * 0.92f),
            radius = coreRadius,
            center = sunCenter,
        )
        drawCircle(
            color = sunCoreColor.copy(alpha = sunAlpha * 0.85f),
            radius = coreRadius * 0.62f,
            center = sunCenter,
        )

        // 3. Gentle wind breeze streamlines when airflow is noticeable.
        if (params.billowStrength >= 0.14f && params.rainIntensity < 0.7f) {
            drawBreezeRibbons(w, h, params, accent, dark)
        }

        // 4. Optional balcony eave / awning for covered-balcony advice.
        val awningLeft = w * 0.16f
        val awningRight = w * 0.76f
        if (params.showAwning) {
            val eaveY = h * 0.13f
            drawLine(
                color = onSurfaceVariant.copy(alpha = if (dark) 0.55f else 0.45f),
                start = Offset(awningLeft, eaveY),
                end = Offset(awningRight, eaveY),
                strokeWidth = 2.6f.dp.toPx(),
                cap = StrokeCap.Round,
            )
            // Subtle angled overhang ticks on both ends.
            drawLine(
                color = onSurfaceVariant.copy(alpha = if (dark) 0.38f else 0.32f),
                start = Offset(awningLeft, eaveY),
                end = Offset(awningLeft - 6.dp.toPx(), eaveY + 5.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = onSurfaceVariant.copy(alpha = if (dark) 0.38f else 0.32f),
                start = Offset(awningRight, eaveY),
                end = Offset(awningRight + 6.dp.toPx(), eaveY + 5.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }

        // 5. Catenary clothesline anchored left to right.
        val lineYEdge = h * 0.27f
        val lineSag = h * (0.08f - 0.02f * params.billowStrength)
        linePath.reset()
        linePath.moveTo(w * 0.06f, lineYEdge)
        linePath.quadraticTo(w * 0.46f, lineYEdge + lineSag * 2f, w * 0.86f, lineYEdge)
        drawPath(
            path = linePath,
            color = onSurfaceVariant.copy(alpha = if (dark) 0.42f else 0.36f),
            style = Stroke(width = 1.6f.dp.toPx(), cap = StrokeCap.Round),
        )

        // Helper: y on quadratic Bezier catenary at t in [0, 1]
        fun linePointAt(t: Float): Offset {
            val x0 = w * 0.06f
            val x1 = w * 0.46f
            val x2 = w * 0.86f
            val y0 = lineYEdge
            val y1 = lineYEdge + lineSag * 2f
            val y2 = lineYEdge
            val inv = 1f - t
            val x = inv * inv * x0 + 2f * inv * t * x1 + t * t * x2
            val y = inv * inv * y0 + 2f * inv * t * y1 + t * t * y2
            return Offset(x, y)
        }

        // 6. Three hanging garments swinging from clothespins along the line.
        val garmentAlpha = if (params.rainIntensity > 0.7f && !params.showAwning) 0.45f else 1f
        val garmentStroke = accent.copy(alpha = garmentAlpha * if (dark) 0.92f else 0.88f)
        val garmentFill = accent.copy(alpha = garmentAlpha * if (dark) 0.20f else 0.14f)
        val pinColor = onSurface.copy(alpha = garmentAlpha * 0.65f)

        val garmentUnit = h * 0.46f
        drawHangingGarment(
            anchor = linePointAt(0.24f),
            unitSize = garmentUnit,
            phase = 0.0f,
            freqScale = 1.0f,
            params = params,
            strokeColor = garmentStroke,
            fillColor = garmentFill,
            pinColor = pinColor,
            kind = GarmentKind.SHIRT,
        )
        drawHangingGarment(
            anchor = linePointAt(0.50f),
            unitSize = garmentUnit * 0.96f,
            phase = 1.35f,
            freqScale = 0.88f,
            params = params,
            strokeColor = garmentStroke,
            fillColor = garmentFill,
            pinColor = pinColor,
            kind = GarmentKind.TOWEL,
        )
        drawHangingGarment(
            anchor = linePointAt(0.75f),
            unitSize = garmentUnit * 0.94f,
            phase = 2.6f,
            freqScale = 1.12f,
            params = params,
            strokeColor = garmentStroke,
            fillColor = garmentFill,
            pinColor = pinColor,
            kind = GarmentKind.TROUSERS,
        )

        // 7. Rising evaporation wisps for fast/moderate drying.
        if (params.vaporWispCount > 0) {
            drawEvaporationWisps(
                anchors = listOf(linePointAt(0.24f), linePointAt(0.50f), linePointAt(0.75f)),
                unitSize = garmentUnit,
                count = params.vaporWispCount,
                color = (if (params.solarIntensity > 0.5f) sunColor else accent),
                dark = dark,
            )
        }

        // 8. Humid mist band near the bottom when slow/difficult.
        if (params.humidMistIntensity > 0.05f) {
            val mistDrift = sin(timeSeconds * 0.7f) * w * 0.03f
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        mistColor.copy(alpha = 0.16f * params.humidMistIntensity),
                        mistColor.copy(alpha = 0.22f * params.humidMistIntensity),
                        Color.Transparent,
                    ),
                    startX = w * 0.08f + mistDrift,
                    endX = w * 0.92f + mistDrift,
                ),
                topLeft = Offset(0f, h * 0.78f),
                size = Size(w, h * 0.22f),
                cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
            )
        }

        // 9. Slanted rain streaks when raining or cautioning for showers.
        if (params.rainIntensity > 0.05f) {
            drawRainStreaks(
                w = w,
                h = h,
                params = params,
                rainColor = rainColor,
                awningLeft = awningLeft,
                awningRight = awningRight,
                dark = dark,
            )
        }
    }

    private enum class GarmentKind { SHIRT, TOWEL, TROUSERS }

    private fun DrawScope.drawHangingGarment(
        anchor: Offset,
        unitSize: Float,
        phase: Float,
        freqScale: Float,
        params: LaundryMotionParams,
        strokeColor: Color,
        fillColor: Color,
        pinColor: Color,
        kind: GarmentKind,
    ) {
        val t = timeSeconds * params.swayFrequency * freqScale + phase
        // Compound gust wave: primary wind pulse + subtle secondary flutter.
        val gust = 0.72f * sin(t) + 0.28f * sin(t * 2.17f + 0.9f)
        // Negative rotation swings the hanging bottom to the right (wind blowing left -> right).
        val angleDeg = -(params.meanLeanDegrees + gust * params.swayAmplitudeDegrees)
        val hemShift = unitSize * 0.09f * params.billowStrength * (0.6f + 0.4f * cos(t * 1.4f))

        // Clothespin perched on the line.
        val pinW = 3.dp.toPx()
        val pinH = 7.dp.toPx()
        drawRoundRect(
            color = pinColor,
            topLeft = Offset(anchor.x - pinW / 2f, anchor.y - pinH * 0.55f),
            size = Size(pinW, pinH),
            cornerRadius = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx()),
        )

        rotate(degrees = angleDeg, pivot = anchor) {
            garmentPath.reset()
            val topY = anchor.y + 2.dp.toPx()
            when (kind) {
                GarmentKind.SHIRT -> {
                    val halfShoulder = unitSize * 0.34f
                    val halfTorso = unitSize * 0.26f
                    val sleeveOut = unitSize * 0.50f
                    val sleeveDrop = unitSize * 0.36f
                    val bottomY = topY + unitSize * 0.92f
                    garmentPath.moveTo(anchor.x - unitSize * 0.13f, topY)
                    garmentPath.quadraticTo(anchor.x, topY + unitSize * 0.12f, anchor.x + unitSize * 0.13f, topY)
                    garmentPath.lineTo(anchor.x + halfShoulder, topY + unitSize * 0.06f)
                    garmentPath.lineTo(anchor.x + sleeveOut, topY + sleeveDrop)
                    garmentPath.lineTo(anchor.x + halfTorso + unitSize * 0.07f, topY + sleeveDrop + unitSize * 0.07f)
                    garmentPath.lineTo(anchor.x + halfTorso, topY + unitSize * 0.32f)
                    garmentPath.quadraticTo(
                        anchor.x + halfTorso + hemShift * 0.5f,
                        topY + unitSize * 0.62f,
                        anchor.x + halfTorso + hemShift,
                        bottomY,
                    )
                    garmentPath.lineTo(anchor.x - halfTorso + hemShift, bottomY)
                    garmentPath.quadraticTo(
                        anchor.x - halfTorso + hemShift * 0.4f,
                        topY + unitSize * 0.62f,
                        anchor.x - halfTorso,
                        topY + unitSize * 0.32f,
                    )
                    garmentPath.lineTo(anchor.x - halfTorso - unitSize * 0.07f, topY + sleeveDrop + unitSize * 0.07f)
                    garmentPath.lineTo(anchor.x - sleeveOut, topY + sleeveDrop)
                    garmentPath.lineTo(anchor.x - halfShoulder, topY + unitSize * 0.06f)
                    garmentPath.close()
                }

                GarmentKind.TOWEL -> {
                    val halfW = unitSize * 0.32f
                    val bottomY = topY + unitSize * 0.96f
                    garmentPath.moveTo(anchor.x - halfW, topY)
                    garmentPath.lineTo(anchor.x + halfW, topY)
                    garmentPath.quadraticTo(
                        anchor.x + halfW + hemShift * 0.6f,
                        topY + unitSize * 0.52f,
                        anchor.x + halfW + hemShift * 1.15f,
                        bottomY,
                    )
                    garmentPath.lineTo(anchor.x - halfW + hemShift * 1.15f, bottomY)
                    garmentPath.quadraticTo(
                        anchor.x - halfW + hemShift * 0.4f,
                        topY + unitSize * 0.52f,
                        anchor.x - halfW,
                        topY,
                    )
                    garmentPath.close()
                }

                GarmentKind.TROUSERS -> {
                    val waistHalf = unitSize * 0.26f
                    val legOuter = unitSize * 0.28f
                    val legInner = unitSize * 0.05f
                    val crotchY = topY + unitSize * 0.38f
                    val bottomY = topY + unitSize * 0.96f
                    garmentPath.moveTo(anchor.x - waistHalf, topY)
                    garmentPath.lineTo(anchor.x + waistHalf, topY)
                    garmentPath.lineTo(anchor.x + legOuter + hemShift, bottomY)
                    garmentPath.lineTo(anchor.x + legInner + hemShift, bottomY)
                    garmentPath.lineTo(anchor.x + hemShift * 0.25f, crotchY)
                    garmentPath.lineTo(anchor.x - legInner + hemShift * 0.85f, bottomY)
                    garmentPath.lineTo(anchor.x - legOuter + hemShift * 0.85f, bottomY)
                    garmentPath.close()
                }
            }

            drawPath(path = garmentPath, color = fillColor)
            drawPath(
                path = garmentPath,
                color = strokeColor,
                style = Stroke(
                    width = 1.9f.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )

            // Subtle woven stripe near bottom of towel for visual clarity.
            if (kind == GarmentKind.TOWEL) {
                val stripeY = topY + unitSize * 0.78f
                val halfW = unitSize * 0.27f
                drawLine(
                    color = strokeColor.copy(alpha = strokeColor.alpha * 0.55f),
                    start = Offset(anchor.x - halfW + hemShift * 0.85f, stripeY),
                    end = Offset(anchor.x + halfW + hemShift * 0.85f, stripeY),
                    strokeWidth = 1.3f.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }

    private fun DrawScope.drawEvaporationWisps(
        anchors: List<Offset>,
        unitSize: Float,
        count: Int,
        color: Color,
        dark: Boolean,
    ) {
        val riseHeight = unitSize * 0.58f
        val maxAlpha = if (dark) 0.44f else 0.38f
        for (i in 0 until count) {
            val anchor = anchors[i % anchors.size]
            val offsetX = ((i / anchors.size) - 0.5f) * unitSize * 0.28f
            val cycle = ((timeSeconds * 0.42f + i * 0.29f) % 1f)
            val fade = sin(cycle * PI.toFloat()).coerceIn(0f, 1f)
            val baseX = anchor.x + offsetX
            val baseY = anchor.y + unitSize * 0.42f - cycle * riseHeight
            val sway = sin(timeSeconds * 2.2f + i * 1.7f) * 3.5.dp.toPx()

            wispPath.reset()
            wispPath.moveTo(baseX, baseY)
            wispPath.cubicTo(
                baseX - 3.dp.toPx() + sway * 0.4f,
                baseY - 6.dp.toPx(),
                baseX + 3.dp.toPx() + sway,
                baseY - 12.dp.toPx(),
                baseX + sway * 0.7f,
                baseY - 18.dp.toPx(),
            )
            drawPath(
                path = wispPath,
                color = color.copy(alpha = maxAlpha * fade),
                style = Stroke(width = 1.35f.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }

    private fun DrawScope.drawBreezeRibbons(
        w: Float,
        h: Float,
        params: LaundryMotionParams,
        accent: Color,
        dark: Boolean,
    ) {
        val ribbonCount = if (params.billowStrength > 0.5f) 3 else 2
        val speed = 0.24f + params.billowStrength * 0.42f
        val alphaBase = (if (dark) 0.24f else 0.20f) * (0.4f + 0.6f * params.billowStrength)

        for (i in 0 until ribbonCount) {
            val progress = ((timeSeconds * speed + i * 0.37f) % 1f)
            val fade = sin(progress * PI.toFloat()).coerceIn(0f, 1f)
            val y = h * (0.36f + i * 0.20f)
            val len = w * (0.14f + 0.08f * params.billowStrength)
            val startX = -len + progress * (w + len * 1.4f)
            val amp = 3.5.dp.toPx() * (0.6f + 0.4f * params.billowStrength)

            breezePath.reset()
            breezePath.moveTo(startX, y)
            breezePath.cubicTo(
                startX + len * 0.33f,
                y - amp,
                startX + len * 0.66f,
                y + amp,
                startX + len,
                y - amp * 0.3f,
            )
            drawPath(
                path = breezePath,
                color = accent.copy(alpha = alphaBase * fade),
                style = Stroke(width = 1.3f.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }

    private fun DrawScope.drawRainStreaks(
        w: Float,
        h: Float,
        params: LaundryMotionParams,
        rainColor: Color,
        awningLeft: Float,
        awningRight: Float,
        dark: Boolean,
    ) {
        val streakCount = (10 + (params.rainIntensity * 14f).toInt()).coerceAtMost(24)
        val slantX = -6.dp.toPx() * (0.6f + params.billowStrength * 0.8f)
        val dropLen = 13.dp.toPx() * (0.8f + 0.4f * params.rainIntensity)
        val fallSpeed = 1.45f + params.rainIntensity * 0.7f
        val baseAlpha = (if (dark) 0.46f else 0.42f) * (0.55f + 0.45f * params.rainIntensity)

        for (i in 0 until streakCount) {
            val seedX = ((i * 37 + 13) % 97) / 97f
            val x = w * (0.04f + seedX * 0.92f)
            if (params.rainOutsideAwningOnly && x in (awningLeft + 4.dp.toPx())..(awningRight - 4.dp.toPx())) {
                continue
            }
            val phase = ((timeSeconds * fallSpeed + (i * 0.173f)) % 1f)
            val y = -dropLen + phase * (h + dropLen * 1.3f)
            val edgeFade = (1f - (y / h).coerceIn(0f, 1f) * 0.45f).coerceIn(0.2f, 1f)
            drawLine(
                color = rainColor.copy(alpha = baseAlpha * edgeFade),
                start = Offset(x, y),
                end = Offset(x + slantX, y + dropLen),
                strokeWidth = 1.35f.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
