package com.rton.howstheweather.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector3D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.exp
import kotlin.math.ln

private val IslandCounties = listOf("澎湖縣", "金門縣", "連江縣")
private val RemoteTownships = setOf("烏坵鄉", "東引鄉")
private val CursorExtensionEasing = CubicBezierEasing(.24f, .32f, .38f, 1f)
private val CameraConverter = TwoWayConverter<RegionMapCamera, AnimationVector3D>(
    convertToVector = { AnimationVector3D(it.center.x, it.center.y, ln(it.scale)) },
    convertFromVector = { RegionMapCamera(Offset(it.v1, it.v2), exp(it.v3)) },
)

@Composable
internal fun RegionMap(
    atlas: Map<String, CountyBoundaries>,
    countyName: String?,
    currentCounty: String?,
    currentDistrict: String?,
    backProgress: State<Float>,
    gestureReturnedToOverview: Boolean,
    onPreview: (String?) -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val sea = lerp(colors.surfaceContainerLow, colors.secondaryContainer, .24f)
    BoxWithConstraints(modifier.clip(RoundedCornerShape(16.dp)).background(sea)) {
        val viewport = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        if (viewport.width > 0 && viewport.height > 0) {
            RegionMapContent(
                atlas, countyName, currentCounty, currentDistrict, backProgress, gestureReturnedToOverview,
                onPreview, onSelect, viewport, sea,
            )
        }
    }
}

@Composable
private fun RegionMapContent(
    atlas: Map<String, CountyBoundaries>,
    countyName: String?,
    currentCounty: String?,
    currentDistrict: String?,
    backProgress: State<Float>,
    gestureReturnedToOverview: Boolean,
    onPreview: (String?) -> Unit,
    onSelect: (String) -> Unit,
    viewport: Size,
    sea: Color,
) {
    val colors = MaterialTheme.colorScheme
    val land = lerp(colors.secondaryContainer, colors.primaryContainer, .28f)
    val neighborLand = lerp(sea, land, .38f)
    val currentLand = lerp(colors.primaryContainer, colors.primary, .21f)
    val boundary = lerp(colors.outline, colors.onSurface, .25f)
    val wholeIsland = remember(atlas) { atlas.values.map { it.outline } }
    val mainland = remember(wholeIsland) { wholeIsland.filter { it.name !in IslandCounties } }
    val county = atlas[countyName]
    var lastCounty by remember { mutableStateOf(county) }
    LaunchedEffect(county) { if (county != null) lastCounty = county }
    val detailedCounty = county ?: lastCounty
    val districtShapes = remember(detailedCounty) {
        detailedCounty?.districts.orEmpty().filter { it.name !in RemoteTownships }
    }
    val insets = remember(atlas, county) {
        if (county == null) IslandCounties.mapNotNull { atlas[it]?.outline }
        else county.districts.filter { it.name in RemoteTownships }
    }
    val activeDistrict = currentDistrict.takeIf { detailedCounty?.outline?.name == currentCounty }
    val activeShape = if (county == null) currentCounty else activeDistrict
    val density = LocalDensity.current
    val insetHeight = with(density) { 68.dp.toPx() }
    val padding = with(density) { 22.dp.toPx() }
    val overviewBounds = remember(mainland) { mainland.combinedBounds() }
    val overviewFit = fitRegionMap(overviewBounds, viewport, padding, insetHeight)
    val districtBounds = remember(districtShapes) { districtShapes.takeIf { it.isNotEmpty() }?.combinedBounds() }
    val districtInset = if (detailedCounty?.districts.orEmpty().any { it.name in RemoteTownships }) insetHeight else 0f
    val districtFit = districtBounds?.let { fitRegionMap(it, viewport, padding, districtInset) }
    val fitted = if (county == null) overviewFit else districtFit ?: overviewFit
    val camera = remember { Animatable(fitted, CameraConverter) }
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    // Keep each label's offset from its map anchor fixed during a pinch.
    var labelCamera by remember(fitted) { mutableStateOf(fitted) }
    val snapToOverview = county == null && gestureReturnedToOverview
    LaunchedEffect(fitted, snapToOverview) {
        if (snapToOverview) {
            camera.snapTo(fitted)
            zoom = 1f
            pan = Offset.Zero
            return@LaunchedEffect
        }
        if (zoom != 1f || pan != Offset.Zero) {
            val current = camera.value.withGesture(viewport, zoom, pan)
            camera.snapTo(current)
            zoom = 1f
            pan = Offset.Zero
        }
        if (camera.value != fitted) {
            camera.animateTo(
                fitted,
                tween(durationMillis = 350, delayMillis = if (county == null) 0 else 40, easing = FastOutSlowInEasing),
            )
        }
    }
    val settled = !camera.isRunning && camera.targetValue == fitted
    val backIdle by remember(backProgress) { derivedStateOf { backProgress.value == 0f } }
    val maySelect = settled && backIdle
    val districtAlpha = animateFloatAsState(
        if (county == null) 0f else 1f,
        tween(durationMillis = 200, delayMillis = if (county == null) 0 else 50),
        label = "township boundaries",
    )
    val movingBetweenLevels = !settled && detailedCounty != null && !snapToOverview
    val countyOutline = animateFloatAsState(
        if (movingBetweenLevels) .82f else 0f,
        tween(durationMillis = if (movingBetweenLevels) 55 else 145, easing = FastOutSlowInEasing),
        label = "county outline",
    )
    val openingNames = remember { Animatable(.78f) }
    LaunchedEffect(Unit) { openingNames.animateTo(1f, tween(115, easing = FastOutSlowInEasing)) }
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val textMeasurer = rememberTextMeasurer(cacheSize = 64)
    val overviewText = remember(mainland, labelStyle, textMeasurer) {
        mainland.associateWith { textMeasurer.measure(it.name, labelStyle, maxLines = 1, softWrap = false) }
    }
    val districtText = remember(districtShapes, labelStyle, textMeasurer) {
        districtShapes.associateWith { textMeasurer.measure(it.name, labelStyle, maxLines = 1, softWrap = false) }
    }
    val gap = with(density) { 3.dp.toPx() }
    val gestureCamera = fitted.withGesture(viewport, zoom, pan)
    val overviewLabelCamera = if (county == null) labelCamera else overviewFit
    val districtLabelCamera = if (county != null) labelCamera else districtFit
    val overviewTargets = remember(overviewText, overviewLabelCamera, viewport, insetHeight, currentCounty, gap) {
        placeRegionLabels(overviewText, overviewLabelCamera, viewport, insetHeight, currentCounty, gap)
    }
    val districtTargets = remember(districtText, districtLabelCamera, viewport, districtInset, activeDistrict, gap) {
        districtLabelCamera?.let { placeRegionLabels(districtText, it, viewport, districtInset, activeDistrict, gap) }.orEmpty()
    }
    val overviewLabels by rememberRegionLabelLayout(overviewTargets)
    val districtLabels by key(detailedCounty) { rememberRegionLabelLayout(districtTargets) }
    var lastInsets by remember { mutableStateOf(insets) }
    SideEffect {
        if (settled && insets.isNotEmpty()) lastInsets = insets
    }

    val thumbnailBounds = remember(atlas, insets) {
        insets.associateWith { region ->
            atlas[region.name]?.districts?.filter { it.name !in RemoteTownships }?.combinedBounds() ?: region.bounds
        }
    }
    var mapCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val insetButtons = remember { mutableMapOf<RegionBoundary, LayoutCoordinates>() }
    val insetMaps = remember { mutableMapOf<RegionBoundary, LayoutCoordinates>() }
    val showInsets = insets.isNotEmpty() && settled && zoom == 1f
    val mapFrame = Rect(Offset.Zero, viewport)
    val shapes = if (county == null) mainland else districtShapes
    val hitTest by rememberUpdatedState<(Offset, Boolean) -> RegionBoundary?> { position, dragging ->
        if (!maySelect || !mapFrame.contains(position)) {
            null
        } else {
            val root = mapCoordinates?.takeIf { it.isAttached }
            val inset = if (showInsets && root != null) insets.firstOrNull { region ->
                if (dragging) {
                    val coords = insetMaps[region]?.takeIf { it.isAttached } ?: return@firstOrNull false
                    val bounds = root.localBoundingBoxOf(coords)
                    val fit = fitRegionMap(thumbnailBounds.getValue(region), bounds.size, padding = with(density) { 1.dp.toPx() })
                    bounds.contains(position) && region.contains(fit.mapPoint(position - bounds.topLeft, bounds.size))
                } else {
                    val coords = insetButtons[region]?.takeIf { it.isAttached } ?: return@firstOrNull false
                    root.localBoundingBoxOf(coords).contains(position)
                }
            } else null
            inset ?: regionAtScreenPoint(position, gestureCamera, viewport, shapes, dragging) { point ->
                val labels = if (county == null) overviewLabels else districtLabels
                labels.positioned(gestureCamera, viewport).firstOrNull {
                    it.opacity >= .4f && it.bounds.contains(point)
                }?.label?.region
            }
        }
    }
    var activeDrag by remember { mutableStateOf<RegionDrag?>(null) }
    val drag = activeDrag
    val idleNameScale = animateFloatAsState(if (drag != null) .80f else 1f, tween(135), label = "drag label size")
    val cursorOffset by rememberUpdatedState(with(density) { Offset(45.dp.toPx(), 68.dp.toPx()) })
    val onPreviewChanged by rememberUpdatedState(onPreview)
    val pointedRegion by remember {
        derivedStateOf {
            activeDrag?.let { hitTest(it.cursor(cursorOffset), true) }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { pointedRegion?.name }.collect { onPreviewChanged(it) }
    }
    LaunchedEffect(drag) {
        drag?.extension?.animateTo(1f, tween(300, easing = CursorExtensionEasing))
    }
    val preview: (Offset?) -> Unit = { position ->
        if (position == null) {
            activeDrag = null
        } else {
            val current = activeDrag
            if (current == null) activeDrag = RegionDrag(position) else current.contact = position
        }
    }
    val commit by rememberUpdatedState<(Offset, Boolean) -> Unit> { position, isDrag ->
        val point = if (isDrag) activeDrag?.cursor(cursorOffset) ?: position else position
        hitTest(point, isDrag)?.let { onSelect(it.name) }
    }
    val transform by rememberUpdatedState<(Offset, Offset, Float) -> Unit> { centroid, drag, scale ->
        if (maySelect) {
            val nextZoom = (zoom * scale).coerceIn(1f, 6f)
            val shifted = (pan + viewport.center - centroid) * (nextZoom / zoom) + centroid - viewport.center + drag
            val limit = viewport.center * (nextZoom - 1f)
            pan = Offset(shifted.x.coerceIn(-limit.x, limit.x), shifted.y.coerceIn(-limit.y, limit.y))
            zoom = nextZoom
        }
    }
    val transformFinished by rememberUpdatedState {
        if (maySelect) labelCamera = fitted.withGesture(viewport, zoom, pan)
    }
    Box(
        Modifier.fillMaxSize().onGloballyPositioned { mapCoordinates = it }
            .regionMapGestures(
                enabled = maySelect,
                onDrag = { preview(it) },
                onRelease = { position, isDrag -> commit(position, isDrag) },
                onTransform = { center, delta, scale -> transform(center, delta, scale) },
                onTransformFinished = { transformFinished() },
            ),
    ) {
        Canvas(
            Modifier.fillMaxSize().semantics {
                contentDescription = if (county == null) "台灣縣市地圖" else "${county.outline.name}鄉鎮市區地圖"
            },
        ) {
            val back = if (county != null) backProgress.value else 0f
            val rendered = if (snapToOverview && !settled) overviewFit else {
                camera.value.withGesture(size, zoom, pan).interpolateTo(overviewFit, back)
            }
            val detail = if (snapToOverview) 0f else districtAlpha.value * (1f - back)
            val base = if (county != null || detail > 0f) wholeIsland else mainland
            val mappedLand = lerp(land, neighborLand, detail)
            val edgeWidth = 1.dp.toPx()
            val pointed = pointedRegion
            drawInMap(rendered) {
                base.forEach { region ->
                    val selected = region.name == currentCounty && (county == null || region.name == countyName)
                    val fill = when {
                        region == pointed -> colors.primaryContainer
                        selected -> lerp(currentLand, land, detail)
                        else -> mappedLand
                    }
                    drawPath(region.path, fill)
                    drawPath(region.path, boundary.copy(alpha = .64f), style = Stroke(edgeWidth / rendered.scale))
                }
                if (detailedCounty != null && detail > 0f) {
                    drawPath(detailedCounty.outline.path, land, alpha = detail)
                    detailedCounty.districts.forEach { region ->
                        if (region == pointed || region.name == activeDistrict) {
                            drawPath(region.path, if (region == pointed) colors.primaryContainer else currentLand, alpha = detail)
                        }
                        drawPath(region.path, boundary.copy(alpha = .7f), alpha = detail, style = Stroke(edgeWidth / rendered.scale))
                    }
                }
                if (detailedCounty != null && !snapToOverview) {
                    val immediate = if (movingBetweenLevels && county != null) .42f else 0f
                    val emphasis = maxOf(immediate, countyOutline.value, 3.2f * back) * (1f - back)
                    if (emphasis > 0f) {
                        drawPath(
                            detailedCounty.outline.path, colors.primary, alpha = emphasis,
                            style = Stroke(1.6.dp.toPx() / rendered.scale),
                        )
                    }
                }
                if (pointed != null) {
                    drawPath(pointed.path, colors.primary, style = Stroke(1.7.dp.toPx() / rendered.scale))
                }
            }
            fun drawLabels(layer: RegionLabelLayout, alpha: Float, active: String?) {
                if (alpha <= 0f) return
                layer.positioned(rendered, size, pointed).forEach { (label, anchor, bounds, opacity) ->
                    val focused = label.region == pointed
                    val selected = focused || label.region.name == active
                    val labelAlpha = alpha * opacity
                    if (labelAlpha <= 0f) return@forEach
                    val offset = bounds.center - Offset(label.text.size.width / 2f, label.text.size.height / 2f)
                    val misplaced = label.placement.bounds.center.getDistance() > .5f
                    if (misplaced) {
                        drawLine(boundary, anchor, bounds.center, strokeWidth = edgeWidth, alpha = labelAlpha)
                        drawCircle(boundary, edgeWidth * 1.5f, center = anchor, alpha = labelAlpha)
                    }
                    val scale = if (focused) 1f else idleNameScale.value
                    withTransform({ scale(scale, scale, pivot = bounds.center) }) {
                        if (selected || misplaced) {
                            drawRoundRect(
                                if (selected) colors.primaryContainer else sea,
                                topLeft = bounds.topLeft,
                                size = bounds.size,
                                cornerRadius = CornerRadius(4.dp.toPx()),
                                alpha = labelAlpha,
                            )
                        }
                        drawText(label.text, color = if (selected) colors.onPrimaryContainer else colors.onSurface, topLeft = offset, alpha = labelAlpha)
                    }
                }
            }
            val nameVisibility = openingNames.value
            drawLabels(overviewLabels, (1f - detail) * nameVisibility, currentCounty)
            drawLabels(districtLabels, detail * nameVisibility, activeDistrict)
        }
        AnimatedVisibility(
            visible = showInsets && backIdle,
            modifier = Modifier.align(Alignment.BottomCenter).padding(8.dp),
            enter = fadeIn(tween(110), initialAlpha = .78f),
            exit = fadeOut(tween(110)),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                val visibleInsets = if (showInsets) insets else lastInsets
                visibleInsets.forEach { region ->
                    val focused = region == pointedRegion
                    IslandMapButton(
                        region = region,
                        selected = focused || region.name == activeShape,
                        bounds = thumbnailBounds[region] ?: region.bounds,
                        enabled = showInsets && maySelect,
                        textScale = { if (focused) 1f else idleNameScale.value },
                        buttonPositioned = { insetButtons[region] = it },
                        thumbnailPositioned = { insetMaps[region] = it },
                        onClick = { onSelect(region.name) },
                    )
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            activeDrag?.let {
                drawSelectionCursor(
                    center = it.cursor(cursorOffset),
                    contact = it.contact,
                    extension = it.extension.value,
                    accent = colors.primary,
                    surface = colors.surface,
                )
            }
        }
    }
}

private class RegionDrag(contact: Offset) {
    var contact by mutableStateOf(contact)
    val extension = Animatable(0f)

    fun cursor(offset: Offset): Offset = regionSelectionPoint(contact, offset, extension.value)
}

private fun Modifier.regionMapGestures(
    enabled: Boolean,
    onDrag: (Offset?) -> Unit,
    onRelease: (Offset, Boolean) -> Unit,
    onTransform: (Offset, Offset, Float) -> Unit,
    onTransformFinished: () -> Unit,
): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        // The parent owns pointer selection across the map and inset buttons.
        // The buttons still receive keyboard and accessibility activation.
        val down = awaitFirstDown(pass = PointerEventPass.Initial)
        down.consume()
        var dragging = false
        var multiTouch = currentEvent.changes.count { it.pressed } > 1
        // Use the system's hold delay to distinguish a stationary scrub from a quick tap.
        val holdDuration = viewConfiguration.longPressTimeoutMillis / 2L
        var holdRemaining = holdDuration
        try {
            while (true) {
                val event = if (dragging || multiTouch) {
                    awaitPointerEvent(PointerEventPass.Initial)
                } else {
                    withTimeoutOrNull(holdRemaining) { awaitPointerEvent(PointerEventPass.Initial) }
                }
                if (event == null) {
                    val contact = currentEvent.changes.firstOrNull { it.id == down.id && it.pressed } ?: break
                    dragging = true
                    onDrag(contact.position)
                    continue
                }
                if (event.changes.any { it.isConsumed }) break
                if (event.changes.count { it.pressed } > 1) {
                    multiTouch = true
                    onDrag(null)
                    val center = event.calculateCentroid(useCurrent = false)
                    if (center.isSpecified) onTransform(center, event.calculatePan(), event.calculateZoom())
                } else if (!multiTouch) {
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (change.pressed) {
                        holdRemaining = (holdDuration - (change.uptimeMillis - down.uptimeMillis)).coerceAtLeast(0L)
                        dragging = dragging || (change.position - down.position).getDistance() >= viewConfiguration.touchSlop
                        if (dragging) onDrag(change.position)
                    } else if (change.previousPressed) {
                        onRelease(change.position, dragging)
                    }
                }
                event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) break
            }
        } finally {
            onDrag(null)
            if (multiTouch) onTransformFinished()
        }
    }
}

private fun DrawScope.drawSelectionCursor(center: Offset, contact: Offset, extension: Float, accent: Color, surface: Color) {
    val towardContact = contact - center
    val length = towardContact.getDistance()
    if (length < .5.dp.toPx()) return
    val reveal = ((extension - .10f) / .64f).coerceIn(0f, 1f)
    val radius = 9.dp.toPx() * (.68f + .32f * reveal)
    val gap = 3.6.dp.toPx()
    val tetherStart = center + towardContact * (minOf(length, (radius + 1.dp.toPx()) * reveal) / length)

    drawLine(surface, tetherStart, contact, strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round, alpha = .86f)
    drawLine(accent, tetherStart, contact, strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round, alpha = .72f)
    if (reveal <= 0f) return
    fun arm(direction: Offset) {
        val start = center + direction * gap
        val end = center + direction * radius
        drawLine(surface, start, end, strokeWidth = 3.2.dp.toPx(), cap = StrokeCap.Round, alpha = reveal)
        drawLine(accent, start, end, strokeWidth = 1.45.dp.toPx(), cap = StrokeCap.Round, alpha = reveal)
    }
    arm(Offset(-1f, 0f))
    arm(Offset(1f, 0f))
    arm(Offset(0f, -1f))
    arm(Offset(0f, 1f))
}

private fun DrawScope.drawInMap(camera: RegionMapCamera, block: DrawScope.() -> Unit) {
    val origin = camera.screenPoint(Offset.Zero, size)
    withTransform({
        translate(origin.x, origin.y)
        scale(camera.scale, camera.scale, pivot = Offset.Zero)
    }, block)
}

@Composable
private fun IslandMapButton(
    region: RegionBoundary,
    selected: Boolean,
    bounds: Rect,
    enabled: Boolean,
    textScale: () -> Float,
    buttonPositioned: (LayoutCoordinates) -> Unit,
    thumbnailPositioned: (LayoutCoordinates) -> Unit,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val fill = colors.primary
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.heightIn(min = 48.dp).onGloballyPositioned(buttonPositioned),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(19.dp).clip(RoundedCornerShape(2.dp)).onGloballyPositioned(thumbnailPositioned)) {
                drawInMap(fitRegionMap(bounds, size, padding = 1.dp.toPx())) {
                    drawPath(region.path, fill)
                }
            }
            Text(
                if (region.name == "連江縣") "馬祖" else region.name.dropLast(1),
                modifier = Modifier.graphicsLayer {
                    val factor = textScale()
                    scaleX = factor
                    scaleY = factor
                },
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private data class RegionMapLabel(
    val region: RegionBoundary,
    val text: TextLayoutResult,
    val placement: RegionLabelPlacement,
)

private data class PositionedRegionLabel(
    val label: RegionMapLabel,
    val anchor: Offset,
    val bounds: Rect,
    val opacity: Float,
)

@Composable
private fun rememberRegionLabelLayout(target: List<RegionMapLabel>): State<RegionLabelLayout> {
    val layout = remember { mutableStateOf(RegionLabelLayout(target, target)) }
    LaunchedEffect(target) {
        if (layout.value.target == target) return@LaunchedEffect
        val next = RegionLabelLayout(layout.value.displayed(), target)
        layout.value = next
        next.progress.animateTo(1f, tween(180, easing = FastOutSlowInEasing))
    }
    return layout
}

private class RegionLabelLayout(from: List<RegionMapLabel>, val target: List<RegionMapLabel>) {
    val progress = Animatable(if (from == target) 1f else 0f)
    private val old = from.associateBy(RegionMapLabel::region)
    private val new = target.associateBy(RegionMapLabel::region)
    private val ordered = new.keys + old.keys

    fun displayed(): List<RegionMapLabel> {
        val fraction = progress.value
        if (fraction == 1f) return target
        return ordered.map { region ->
            val previous = old[region]
            val next = new[region]
            val label = next ?: checkNotNull(previous)
            val start = previous?.placement ?: label.placement.copy(opacity = 0f)
            val end = next?.placement ?: label.placement.copy(opacity = 0f)
            label.copy(placement = start.interpolateTo(end, fraction))
        }
    }

    fun positioned(
        camera: RegionMapCamera,
        viewport: Size,
        pointed: RegionBoundary? = null,
    ): List<PositionedRegionLabel> {
        val frame = Rect(Offset.Zero, viewport)
        val positioned = mutableListOf<PositionedRegionLabel>()
        for (label in displayed()) {
            val anchor = camera.screenPoint(label.region.anchor, viewport)
            val bounds = label.placement.bounds.translate(anchor)
            if (!frame.overlaps(bounds) || label.placement.opacity <= 0f) continue
            val covered = positioned.maxOfOrNull { other ->
                if (!bounds.overlaps(other.bounds)) 0f else {
                    val overlap = bounds.intersect(other.bounds)
                    overlap.width * overlap.height / (bounds.width * bounds.height) * other.opacity
                }
            } ?: 0f
            val visibility = if (label.region == pointed) 1f else (1f - covered * 1.8f).coerceAtLeast(0f)
            positioned += PositionedRegionLabel(label, anchor, bounds, label.placement.opacity * visibility)
        }
        return positioned
    }
}

private fun placeRegionLabels(
    texts: Map<RegionBoundary, TextLayoutResult>,
    camera: RegionMapCamera,
    viewport: Size,
    insetHeight: Float,
    preferred: String?,
    gap: Float,
): List<RegionMapLabel> {
    val placed = mutableListOf<RegionMapLabel>()
    val frame = Rect(gap, gap, viewport.width - gap, viewport.height - insetHeight - gap)
    val ordered = texts.entries.sortedWith(compareBy({ it.key.name != preferred }, { it.key.bounds.width * it.key.bounds.height }))
    for ((region, text) in ordered) {
        val anchor = camera.screenPoint(region.anchor, viewport)
        if (!frame.contains(anchor)) continue
        val width = text.size.width + gap * 2f
        val height = text.size.height + gap
        val offsets = listOf(
            Offset.Zero, Offset(-width, 0f), Offset(width, 0f), Offset(0f, -height), Offset(0f, height),
            Offset(-width, -height), Offset(width, -height), Offset(-width, height), Offset(width, height),
            Offset(-width * 1.6f, 0f), Offset(width * 1.6f, 0f), Offset(0f, -height * 2), Offset(0f, height * 2),
        )
        val position = offsets.firstNotNullOfOrNull { offset ->
            val center = anchor + offset
            val bounds = Rect(center.x - width / 2, center.y - height / 2, center.x + width / 2, center.y + height / 2)
            bounds.takeIf {
                frame.contains(it.topLeft) && frame.contains(it.bottomRight) && placed.none { label ->
                    val otherAnchor = camera.screenPoint(label.region.anchor, viewport)
                    label.placement.bounds.translate(otherAnchor).inflate(gap).overlaps(it) || it.contains(otherAnchor)
                }
            }
        }
        if (position != null) placed += RegionMapLabel(region, text, RegionLabelPlacement(position.translate(-anchor)))
    }
    return placed
}
