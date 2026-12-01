@file:OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.rton.howstheweather.ui

import com.rton.howstheweather.diagnostics.StartupDiagnostics

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.rton.howstheweather.HomeViewModel
import com.rton.howstheweather.data.OBSERVATION_FRAME_INTERVAL_MINUTES
import com.rton.howstheweather.data.OBSERVATION_HISTORY_MINUTES
import com.rton.howstheweather.domain.*
import com.rton.howstheweather.render.RenderTheme
import com.rton.howstheweather.render.WeatherGridBitmapRenderer
import com.rton.howstheweather.render.WeatherRenderStyle
import com.rton.howstheweather.render.WeatherTileProvider
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun HomeScreen(state: HomeUiState, viewModel: HomeViewModel) {
    val snackbarHostState = remember { SnackbarHostState() }
    val refreshPull = remember(state.destination) { mutableFloatStateOf(0f) }
    var airQualityMapOpen by rememberSaveable { mutableStateOf(false) }
    var airQualityOriginBounds by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(state.destination) {
        if (state.destination != AppDestination.SUMMARY) {
            airQualityMapOpen = false
        }
    }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(
                message = it,
                withDismissAction = true,
                duration = SnackbarDuration.Short,
            )
            viewModel.clearMessage()
        }
    }
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = { AppTopBar(state, viewModel, refreshPull) },
            bottomBar = { WeatherNavigationBar(state.destination, viewModel::selectDestination) },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { padding ->
            when (state.destination) {
                AppDestination.SUMMARY -> SummaryScreen(
                    state = state,
                    onClothingToleranceChange = viewModel::setClothingTolerance,
                    onClothingWindowChange = viewModel::setClothingWindow,
                    onOpenAirQualityMap = { bounds ->
                        airQualityOriginBounds = bounds
                        airQualityMapOpen = true
                    },
                    modifier = Modifier.padding(padding).fillMaxSize(),
                )
                AppDestination.FORECAST -> ForecastScreen(
                    state = state,
                    modifier = Modifier.padding(padding).fillMaxSize(),
                )
                AppDestination.NOW,
                AppDestination.PRECIPITATION -> WeatherWorkspace(
                    state = state,
                    viewModel = viewModel,
                    refreshPull = refreshPull,
                    modifier = Modifier.padding(padding).fillMaxSize(),
                )
            }
        }
        if (airQualityMapOpen) {
            AirQualityMapScreen(
                state = state,
                originBounds = airQualityOriginBounds,
                onBack = { airQualityMapOpen = false },
            )
        }
    }
}

@Composable
private fun WeatherNavigationBar(
    destination: AppDestination,
    onSelect: (AppDestination) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = colors.primary,
        selectedTextColor = colors.onSurface,
        indicatorColor = colors.primaryContainer,
        unselectedIconColor = colors.onSurfaceVariant,
        unselectedTextColor = colors.onSurfaceVariant,
    )
    Column {
        HorizontalDivider(
            thickness = 0.5.dp,
            color = colors.outlineVariant.copy(alpha = 0.6f),
        )
        NavigationBar(
            containerColor = colors.surface,
            contentColor = colors.onSurface,
            tonalElevation = 0.dp,
        ) {
            listOf(
                Triple(AppDestination.NOW, Icons.Default.NearMe, "即時"),
                Triple(AppDestination.SUMMARY, Icons.Default.WbSunny, "摘要"),
                Triple(AppDestination.FORECAST, Icons.Default.CalendarMonth, "預報"),
                Triple(AppDestination.PRECIPITATION, Icons.Default.Map, "降水"),
            ).forEach { (item, icon, label) ->
                NavigationBarItem(
                    selected = destination == item,
                    onClick = { onSelect(item) },
                    icon = { Icon(icon, contentDescription = null) },
                    label = { Text(label) },
                    alwaysShowLabel = true,
                    colors = itemColors,
                )
            }
        }
    }
}

@Composable
private fun AppTopBar(state: HomeUiState, viewModel: HomeViewModel, refreshPull: MutableFloatState) {
    val regionAtlas = rememberRegionAtlas()
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()) }
    val isNow = state.destination == AppDestination.NOW
    val isPrecipitation = state.destination == AppDestination.PRECIPITATION
    val precipitationGrid = if (isPrecipitation) {
        state.quantitativeForecastFrames.getOrNull(state.quantitativeForecastIndex)
    } else null
    val timeContext = when (state.destination) {
        AppDestination.SUMMARY -> "天氣概況 · 穿搭 · 空氣品質 · 曬衣"
        AppDestination.FORECAST -> "逐 3 小時 · 本週日夜"
        AppDestination.PRECIPITATION -> null
        AppDestination.NOW -> when {
            state.layers.primary == PrimaryLayer.ONE_HOUR_RAIN -> "未來 1 小時"
            state.selectedMinute < 0 && state.activeGrid?.unit == WeatherUnit.LUMINANCE ->
                "過去 ${-state.selectedMinute} 分 · 衛星觀測"
            state.selectedMinute < 0 -> "過去 ${-state.selectedMinute} 分 · 雷達觀測"
            state.activeGrid?.unit == WeatherUnit.LUMINANCE -> "現在 · 衛星觀測"
            else -> "現在 · 雷達觀測"
        }
    }
    val subtitle = if (isPrecipitation) {
        val publicationFormatter = remember {
            DateTimeFormatter.ofPattern("M/d HH:mm").withZone(ZoneId.of("Asia/Taipei"))
        }
        precipitationGrid?.let { "發布 ${publicationFormatter.format(it.validAt)}" }
    } else {
        timeContext?.let { "$it · 資料 ${formatter.format(state.activeGrid?.validAt ?: state.decision.issuedAt)}" }
    }
    val growHeader = isNow || isPrecipitation
    val surface = MaterialTheme.colorScheme.surface
    val header: @Composable () -> Unit = {
        Column(Modifier.background(surface)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (growHeader) Modifier.heightIn(min = 48.dp) else Modifier.height(48.dp))
                    .padding(
                        start = 16.dp,
                        end = if (isNow) 12.dp else 0.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LocationPicker(
                    atlas = regionAtlas,
                    currentLocationName = state.target.displayName,
                    onSelect = viewModel::selectRegion,
                    modifier = Modifier.weight(1f),
                ) { locationButton ->
                    Row(
                        modifier = locationButton.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Default.LocationOn,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(
                            modifier = Modifier.weight(1f).padding(vertical = if (growHeader) 4.dp else 0.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    state.target.displayName,
                                    modifier = Modifier.weight(1f, fill = false),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (subtitle != null) {
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (!isPrecipitation && state.decision.isStale) {
                                        MaterialTheme.colorScheme.error
                                    } else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = if (growHeader) 2 else 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                if (isNow) {
                    val now = remember(state.areaForecast, state.weeklyForecast) { Instant.now() }
                    val zone = remember { ZoneId.of("Asia/Taipei") }
                    if (state.areaForecast != null) {
                        HeaderClothingAdvice(
                            advice = rememberClothingAdvice(state, now, zone),
                            selected = state.clothingWindow,
                            onSelect = viewModel::setClothingWindow,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                } else {
                    IconButton(onClick = viewModel::refresh) { Icon(Icons.Default.Refresh, "重新整理") }
                    IconButton(onClick = viewModel::cycleTheme) { Icon(Icons.Default.Contrast, "切換亮暗主題") }
                }
            }
            if (isPrecipitation) {
                QuantitativePrecipitationHeader(state, precipitationGrid)
            }
            Box(Modifier.fillMaxWidth().height(2.dp)) {
                if (state.isUpdating || state.isHistoryLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxSize()
                            .semantics {
                                contentDescription = if (state.isHistoryLoading) {
                                    "正在載入歷史觀測資料"
                                } else {
                                    "正在背景更新天氣與風場資料"
                                }
                            },
                        color = MaterialTheme.colorScheme.primary.copy(alpha = .72f),
                        trackColor = Color.Transparent,
                    )
                }
            }
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .background(surface)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        if (isNow) {
            NowPullToRefreshHeader(refreshPull, state.isUpdating, viewModel::refresh, header)
        } else {
            header()
        }
    }
}

private val HeaderRefreshThreshold = 36.dp
private val HeaderMaxPull = 48.dp

@Composable
private fun NowPullToRefreshHeader(
    pull: MutableFloatState,
    isUpdating: Boolean,
    onRefresh: () -> Unit,
    content: @Composable () -> Unit,
) {
    val updating by rememberUpdatedState(isUpdating)
    val refresh by rememberUpdatedState(onRefresh)
    val density = LocalDensity.current
    val thresholdPx = with(density) { HeaderRefreshThreshold.toPx() }
    val maxPullPx = with(density) { HeaderMaxPull.toPx() }

    Box(
        Modifier
            .semantics(mergeDescendants = true) {
                if (!isUpdating) {
                    onClick(label = "重新整理天氣") {
                        refresh()
                        true
                    }
                }
            }
            .pointerInput(thresholdPx, maxPullPx) {
                coroutineScope {
                    var rebound: Job? = null

                    fun release(allowRefresh: Boolean) {
                        if (allowRefresh && pull.floatValue >= thresholdPx && !updating) {
                            refresh()
                        }
                        if (pull.floatValue > 0f) {
                            rebound = launch {
                                animate(
                                    initialValue = pull.floatValue,
                                    targetValue = 0f,
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                ) { value, _ ->
                                    pull.floatValue = value.coerceAtLeast(0f)
                                }
                            }
                        }
                    }

                    detectVerticalDragGestures(
                        onDragStart = { rebound?.cancel() },
                        onDragEnd = { release(allowRefresh = true) },
                        onDragCancel = { release(allowRefresh = false) },
                    ) { _, delta ->
                        if (!updating) {
                            pull.floatValue = (pull.floatValue + delta * .55f).coerceIn(0f, maxPullPx)
                        }
                    }
                }
            },
    ) {
        Box(
            Modifier.align(Alignment.TopCenter).height(HeaderMaxPull).clipToBounds(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Refresh,
                contentDescription = null,
                modifier = Modifier.size(22.dp).graphicsLayer {
                    val distance = pull.floatValue
                    val progress = (distance / thresholdPx).coerceIn(0f, 1f)
                    alpha = progress
                    translationY = (distance - maxPullPx) / 2f
                    rotationZ = 180f * progress
                },
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        // Keep the header's measured height fixed so pulling never remeasures the map.
        Box(Modifier.graphicsLayer { translationY = pull.floatValue }) {
            content()
        }
    }
}

@Composable
private fun WeatherWorkspace(
    state: HomeUiState,
    viewModel: HomeViewModel,
    refreshPull: FloatState,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val haptics = LocalHapticFeedback.current
        val bounds = with(density) {
            calculateResizablePanelBounds(
                totalHeight = constraints.maxHeight.toFloat(),
                preferredMinDecisionHeight = PANEL_COLLAPSED_HEIGHT.toPx(),
                preferredMinMapHeight = PANEL_MIN_MAP_HEIGHT.toPx(),
                preferredHandleHeight = LAYER_RAIL_HEIGHT.toPx(),
                handleTouchHeight = PANEL_HANDLE_TOUCH_HEIGHT.toPx(),
            )
        }
        val handleTouchPx = with(density) { PANEL_HANDLE_TOUCH_HEIGHT.toPx() }
        val handleStripPx = with(density) { LAYER_RAIL_SEGMENT_ROW_HEIGHT.toPx() }
        val dividerHeight = with(density) { bounds.handleHeight.toDp() }

        // Anchors wrap the measured decision content, so every device gets the
        // same content-fitted panel instead of a screen-fraction with padding.
        var headerPx by remember { mutableIntStateOf(0) }
        var priorityPx by remember { mutableIntStateOf(0) }
        var expandedPx by remember { mutableIntStateOf(0) }
        val anchors = remember(bounds, headerPx, priorityPx, expandedPx, density) {
            if (headerPx == 0 || priorityPx == 0 || expandedPx == 0) {
                null
            } else with(density) {
                calculatePanelAnchorHeights(
                    bounds = bounds,
                    collapsedHeight = PANEL_COLLAPSED_HEIGHT.toPx(),
                    balancedContentHeight = PANEL_CONTENT_TOP_PADDING.toPx() + headerPx +
                        PANEL_CONTENT_SPACING.toPx() + priorityPx + PANEL_CONTENT_BOTTOM_PADDING.toPx(),
                    expandedContentHeight = expandedPx.toFloat(),
                )
            }
        }

        // The live height is read only in layout/draw lambdas so dragging and
        // settling never recompose the map subtree.
        val panelHeight = remember { mutableFloatStateOf(Float.NaN) }
        val motion = remember { PanelMotion() }
        // Restoring the persisted anchor at startup must not animate: every
        // animation frame resizes the map view, which stutters while it loads.
        var userMovedPanel by remember { mutableStateOf(false) }
        val currentBounds by rememberUpdatedState(bounds)
        val dragState = rememberDraggableState { delta ->
            val current = panelHeight.floatValue
            if (!current.isNaN()) {
                panelHeight.floatValue = currentBounds.clampDecisionHeight(current + delta)
            }
        }
        val dragInteraction = remember { MutableInteractionSource() }
        val decay = rememberSplineBasedDecay<Float>()
        val flingThreshold = with(density) { PANEL_FLING_THRESHOLD.toPx() }
        val displayedHeight: () -> Float = {
            panelHeight.floatValue.takeUnless { it.isNaN() }
                ?: anchors?.heightFor(state.panelAnchor)
                ?: bounds.minDecisionHeight
        }

        suspend fun settleTo(anchor: PanelAnchor, heights: PanelAnchorHeights, velocity: Float) {
            val target = heights.heightFor(anchor)
            // Default priority yields to a new finger-down, which interrupts the
            // spring exactly where it is instead of fighting the user.
            dragState.drag(MutatePriority.Default) {
                motion.targetPx = target
                val start = panelHeight.floatValue.takeUnless { it.isNaN() } ?: target
                animate(
                    initialValue = start,
                    targetValue = target,
                    initialVelocity = velocity,
                    animationSpec = PanelSettleSpring,
                ) { value, _ -> dragBy(value - panelHeight.floatValue) }
            }
        }

        LaunchedEffect(state.panelAnchor, anchors) {
            val heights = anchors ?: return@LaunchedEffect
            val target = heights.heightFor(state.panelAnchor)
            if (panelHeight.floatValue.isNaN() || !userMovedPanel) {
                panelHeight.floatValue = target
                motion.targetPx = target
                return@LaunchedEffect
            }
            // A released fling is already springing toward this anchor with its
            // own velocity; restarting here would make it stall.
            if (abs(motion.targetPx - target) < 0.5f && !panelHeight.floatValue.isNaN()) {
                if (abs(panelHeight.floatValue - target) < 0.5f || motion.settling > 0) return@LaunchedEffect
            }
            motion.settling++
            try {
                settleTo(state.panelAnchor, heights, 0f)
            } finally {
                motion.settling--
            }
        }

        val panelDrag = Modifier.draggable(
            state = dragState,
            orientation = Orientation.Vertical,
            interactionSource = dragInteraction,
            onDragStarted = {
                userMovedPanel = true
                motion.targetPx = Float.NaN
            },
            onDragStopped = { velocity ->
                val heights = anchors ?: return@draggable
                val current = panelHeight.floatValue.takeUnless { it.isNaN() } ?: return@draggable
                val target = resolvePanelSettleAnchor(
                    anchors = heights,
                    currentHeight = current,
                    velocity = velocity,
                    projectedHeight = decay.calculateTargetValue(current, velocity),
                    velocityThreshold = flingThreshold,
                )
                motion.targetPx = heights.heightFor(target)
                motion.settling++
                if (target != state.panelAnchor) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                }
                viewModel.setPanel(target)
                try {
                    settleTo(target, heights, velocity)
                } finally {
                    motion.settling--
                }
            },
        )

        val mapModifier = when (state.destination) {
            AppDestination.NOW -> Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val top = (displayedHeight() + bounds.handleHeight).roundToInt()
                        .coerceIn(0, constraints.maxHeight)
                    val height = constraints.maxHeight - top
                    val placeable = measurable.measure(
                        constraints.copy(minHeight = height, maxHeight = height),
                    )
                    layout(placeable.width, constraints.maxHeight) { placeable.place(0, top) }
                }
            AppDestination.PRECIPITATION,
            AppDestination.SUMMARY,
            AppDestination.FORECAST -> Modifier.fillMaxSize()
        }

        Box(Modifier.fillMaxSize()) {
            PersistentWeatherMap(state, viewModel, mapModifier)
            if (state.destination == AppDestination.NOW) {
                // Follow the header in the draw phase so the map keeps its viewport.
                Box(Modifier.matchParentSize().graphicsLayer { translationY = refreshPull.floatValue }) {
                    DecisionPanel(
                        state = state,
                        anchors = anchors,
                        panelHeight = displayedHeight,
                        onHeaderMeasured = { headerPx = it },
                        onPriorityMeasured = { priorityPx = it },
                        onExpandedMeasured = { expandedPx = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .layout { measurable, constraints ->
                                val height = displayedHeight().roundToInt().coerceIn(0, constraints.maxHeight)
                                val placeable = measurable.measure(
                                    constraints.copy(minHeight = height, maxHeight = height),
                                )
                                layout(placeable.width, height) { placeable.place(0, 0) }
                            }
                            .then(panelDrag),
                    )
                    // The divider doubles as the primary-layer rail: vertical drags resize
                    // the panels, taps and horizontal swipes switch the layer.
                    MapLayerRail(
                        selected = state.layers.primary,
                        radarCoverage = state.radarCoverage,
                        radarLoading = state.radarRegionalLoading,
                        onSelect = viewModel::setPrimaryLayer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(dividerHeight)
                            .offset { IntOffset(0, displayedHeight().roundToInt()) }
                            .zIndex(1f)
                            .then(panelDrag),
                    )
                    PanelHandle(
                        anchor = state.panelAnchor,
                        interactionSource = dragInteraction,
                        onClick = {
                            userMovedPanel = true
                            viewModel.cyclePanel()
                        },
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .width(96.dp)
                            .height(PANEL_HANDLE_TOUCH_HEIGHT)
                            .offset {
                                // The touch target starts where the segment row ends and
                                // reaches down into the map, never over the segments.
                                val y = displayedHeight() + handleStripPx
                                IntOffset(0, y.coerceIn(0f, bounds.maxHandleTouchOffset).roundToInt())
                            }
                            .zIndex(2f)
                            .then(panelDrag),
                    )
                }
            }
        }
    }
}

/** Non-observable bookkeeping for the panel spring; never drives composition. */
private class PanelMotion {
    var targetPx: Float = Float.NaN
    var settling: Int = 0
}

private val PANEL_COLLAPSED_HEIGHT = 48.dp
private val PANEL_MIN_MAP_HEIGHT = 180.dp
private val PANEL_HANDLE_TOUCH_HEIGHT = 48.dp
private val PANEL_CONTENT_TOP_PADDING = 10.dp
private val PANEL_CONTENT_BOTTOM_PADDING = 12.dp
private val PANEL_CONTENT_SPACING = 10.dp
private val PANEL_FLING_THRESHOLD = 360.dp // per second
private val PanelSettleSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 420f)

@Composable
private fun PanelHandle(
    anchor: PanelAnchor,
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dragged by interactionSource.collectIsDraggedAsState()
    val barWidth by animateDpAsState(if (dragged) 44.dp else 32.dp, label = "handle-width")
    val barColor by animateColorAsState(
        if (dragged) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = .75f),
        label = "handle-color",
    )
    Box(
        modifier = modifier
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .semantics {
                role = Role.Button
                contentDescription = "上下拖曳調整決策卡與地圖大小"
                stateDescription = when (anchor) {
                    PanelAnchor.DECISION -> "決策卡展開"
                    PanelAnchor.BALANCED -> "決策卡與地圖平衡"
                    PanelAnchor.MAP -> "地圖優先"
                }
                onClick("切換面板大小") { onClick(); true }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        // The pill sits in the rail's bottom strip, under the layer segments; the
        // rest of the 48 dp target reaches down into the map, clear of the segments.
        Box(
            Modifier
                .padding(top = 3.dp)
                .size(width = barWidth, height = 4.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(barColor)
                .indication(
                    interactionSource = interactionSource,
                    indication = ripple(color = MaterialTheme.colorScheme.primary),
                ),
        )
    }
}

@Composable
private fun DecisionPanel(
    state: HomeUiState,
    anchors: PanelAnchorHeights?,
    panelHeight: () -> Float,
    onHeaderMeasured: (Int) -> Unit,
    onPriorityMeasured: (Int) -> Unit,
    onExpandedMeasured: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settledCollapsed = state.panelAnchor == PanelAnchor.MAP
    val forecastPeriods = state.areaForecast?.periods.orEmpty()
        .ifEmpty { state.weeklyForecast?.periods.orEmpty() }
    val now = remember(forecastPeriods, state.target.coordinate) { java.time.Instant.now() }
    val priorityPeriods = remember(forecastPeriods, now) {
        PriorityForecastSelector.select(forecastPeriods, now)
    }
    val upcomingRain = remember(state.areaForecast, now) {
        val until = now.plusSeconds(12 * 60 * 60L)
        state.areaForecast?.periods.orEmpty()
            .filter { it.endAt > now && it.startAt < until }
            .sortedBy(AreaForecastPeriod::startAt)
            .take(4)
    }
    // Content alpha follows the live panel height, so the summary and the full
    // card crossfade continuously under the finger instead of popping at anchors.
    val summaryProgress: () -> Float = {
        anchors?.summaryProgress(panelHeight()) ?: if (settledCollapsed) 0f else 1f
    }
    val detailProgress: () -> Float = {
        anchors?.detailProgress(panelHeight()) ?: if (state.panelAnchor == PanelAnchor.DECISION) 1f else 0f
    }
    Surface(modifier.clipToBounds(), color = MaterialTheme.colorScheme.surface) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .onSizeChanged { onExpandedMeasured(it.height) }
                    .graphicsLayer {
                        val visible = ((summaryProgress() - .2f) / .5f).coerceIn(0f, 1f)
                        alpha = visible
                        translationY = -(1f - visible) * 6.dp.toPx()
                    }
                    .then(if (settledCollapsed) Modifier.clearAndSetSemantics { } else Modifier)
                    .padding(
                        start = 20.dp,
                        end = 20.dp,
                        top = PANEL_CONTENT_TOP_PADDING,
                        bottom = PANEL_CONTENT_BOTTOM_PADDING,
                    ),
                verticalArrangement = Arrangement.spacedBy(PANEL_CONTENT_SPACING),
            ) {
                Text(
                    state.decision.headline,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { onHeaderMeasured(it.height) }
                        .decisionMarquee(enabled = !settledCollapsed),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
                PriorityForecastRow(
                    periods = priorityPeriods,
                    loading = state.areaForecastLoading && state.weeklyForecastLoading,
                    animateWaves = !settledCollapsed,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { onPriorityMeasured(it.height) },
                )
                Column(
                    Modifier.graphicsLayer {
                        alpha = ((detailProgress() - .1f) / .6f).coerceIn(0f, 1f)
                    },
                    verticalArrangement = Arrangement.spacedBy(PANEL_CONTENT_SPACING),
                ) {
                    UpcomingRainStrip(
                        periods = upcomingRain,
                        animateWaves = state.panelAnchor == PanelAnchor.DECISION,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    CurrentObservationLine(
                        observation = state.currentWeather,
                        loading = state.currentWeatherLoading,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            CollapsedDecisionSummary(
                headline = state.decision.headline,
                rainProbability = priorityPeriods.firstOrNull()?.precipitationProbabilityPercent,
                marquee = settledCollapsed,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(PANEL_COLLAPSED_HEIGHT)
                    .graphicsLayer { alpha = (1f - summaryProgress() / .35f).coerceIn(0f, 1f) }
                    .then(if (!settledCollapsed) Modifier.clearAndSetSemantics { } else Modifier),
            )
        }
    }
}

@Composable
private fun CollapsedDecisionSummary(
    headline: String,
    rainProbability: Int?,
    marquee: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            headline,
            modifier = Modifier.weight(1f).decisionMarquee(enabled = marquee),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
        Spacer(Modifier.width(12.dp))
        Icon(
            Icons.Default.WaterDrop,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            rainProbability?.let { "降雨 $it%" } ?: "降雨 —",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun Modifier.decisionMarquee(enabled: Boolean): Modifier =
    if (enabled) {
        basicMarquee(
            iterations = Int.MAX_VALUE,
            repeatDelayMillis = 0,
            initialDelayMillis = 0,
            spacing = MarqueeSpacing.fractionOfContainer(0.08f),
        )
    } else {
        this
    }

@Composable
private fun PriorityForecastRow(
    periods: List<PriorityForecastPeriod>,
    loading: Boolean,
    animateWaves: Boolean,
    modifier: Modifier = Modifier,
) {
    if (periods.isEmpty()) {
        Surface(
            modifier = modifier.heightIn(min = 112.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .42f),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                Text(
                    if (loading) "正在取得今天與明天預報" else "今天與明天預報暫缺",
                    modifier = Modifier.padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    val reduceMotion = rememberReduceMotion()
    val wavePhase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animateWaves, reduceMotion) {
        if (!animateWaves || reduceMotion) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                wavePhase.floatValue = (now - start) / 1_000_000_000f
            }
        }
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        periods.forEachIndexed { index, period ->
            PriorityForecastCard(
                period = period,
                isPrimary = index == 0,
                cardIndex = index,
                wavePhase = { wavePhase.floatValue },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private const val PRIORITY_NOTABLE_RAIN_PERCENT = 30

@Composable
private fun PriorityForecastCard(
    period: PriorityForecastPeriod,
    isPrimary: Boolean,
    cardIndex: Int,
    wavePhase: () -> Float,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val daytime = remember(period.startAt, period.label) {
        "晚" !in period.label && period.startAt.atZone(ZoneId.of("Asia/Taipei")).hour in 6..17
    }
    val rainPercent = period.precipitationProbabilityPercent
    val rainFraction = ((rainPercent ?: 0).coerceIn(0, 100)) / 100f
    val notableRain = (rainPercent ?: 0) >= PRIORITY_NOTABLE_RAIN_PERCENT
    val fillProgress = remember { Animatable(0f) }
    LaunchedEffect(rainFraction) {
        fillProgress.animateTo(
            targetValue = rainFraction,
            animationSpec = spring(dampingRatio = .76f, stiffness = Spring.StiffnessLow),
        )
    }
    val iconTint = weatherIconColor(period.weatherDescription, daytime)
    val borderColor = when {
        isPrimary -> colors.primary.copy(alpha = if (dark) .42f else .32f)
        notableRain -> colors.primary.copy(alpha = if (dark) .26f else .20f)
        else -> colors.outline.copy(alpha = if (dark) .18f else .14f)
    }
    val baseContainerColor = colors.surfaceVariant.copy(alpha = if (dark) .58f else .52f)
    val topTint = if (isPrimary) {
        colors.primary.copy(alpha = if (dark) .08f else .05f)
    } else {
        Color.Transparent
    }

    Surface(
        modifier = modifier.heightIn(min = 112.dp),
        shape = RoundedCornerShape(16.dp),
        color = baseContainerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Box(
            Modifier
                .drawBehind {
                    val width = size.width
                    val height = size.height
                    if (topTint != Color.Transparent) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(topTint, Color.Transparent),
                                startY = 0f,
                                endY = height * 0.55f,
                            ),
                        )
                    }
                    val level = fillProgress.value.coerceIn(0f, 1f)
                    if (level > 0.005f) {
                        // Cap visual water height at 88% so even 100% rain keeps the top rim and wave crest visible.
                        val waterHeight = height * (0.06f + 0.82f * level)
                        val baseSurfaceY = height - waterHeight
                        val time = wavePhase()
                        val phaseOffset = cardIndex * 1.15f
                        val amp = (1.0f + 1.6f * level) * density
                        val wavelength = width.coerceAtLeast(48f * density) * 0.95f
                        val step = 4.dp.toPx().coerceAtLeast(2f)

                        fun surfaceY(x: Float, shift: Float, speed: Float, scale: Float): Float {
                            val wave = sin(x / wavelength * 2f * PI.toFloat() - time * speed + phaseOffset + shift) * amp * scale
                            return (baseSurfaceY + wave).coerceIn(2.dp.toPx(), height - 1.dp.toPx())
                        }

                        val backPath = Path().apply {
                            moveTo(0f, height)
                            var x = 0f
                            while (x < width) {
                                lineTo(x, surfaceY(x, shift = 1.5f, speed = 1.6f, scale = 0.8f))
                                x += step
                            }
                            lineTo(width, surfaceY(width, shift = 1.5f, speed = 1.6f, scale = 0.8f))
                            lineTo(width, height)
                            close()
                        }
                        drawPath(
                            path = backPath,
                            color = colors.primary.copy(alpha = if (dark) .14f else .10f),
                        )

                        val frontPath = Path()
                        val crestPath = Path()
                        frontPath.moveTo(0f, height)
                        var x = 0f
                        var first = true
                        while (x < width) {
                            val y = surfaceY(x, shift = 0f, speed = 2.2f, scale = 1f)
                            frontPath.lineTo(x, y)
                            if (first) {
                                crestPath.moveTo(x, y)
                                first = false
                            } else {
                                crestPath.lineTo(x, y)
                            }
                            x += step
                        }
                        val endY = surfaceY(width, shift = 0f, speed = 2.2f, scale = 1f)
                        frontPath.lineTo(width, endY)
                        if (first) crestPath.moveTo(width, endY) else crestPath.lineTo(width, endY)
                        frontPath.lineTo(width, height)
                        frontPath.close()

                        val crestAlpha = if (notableRain) {
                            if (dark) .34f else .25f
                        } else {
                            if (dark) .22f else .16f
                        }
                        val floorAlpha = if (notableRain) {
                            if (dark) .16f else .11f
                        } else {
                            if (dark) .10f else .07f
                        }
                        drawPath(
                            path = frontPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    colors.primary.copy(alpha = crestAlpha),
                                    colors.primary.copy(alpha = floorAlpha),
                                ),
                                startY = baseSurfaceY,
                                endY = height,
                            ),
                        )
                        drawPath(
                            path = crestPath,
                            color = colors.primary.copy(
                                alpha = if (notableRain) (if (dark) .72f else .58f) else (if (dark) .42f else .34f),
                            ),
                            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                .padding(horizontal = 11.dp, vertical = 10.dp)
                .semantics {
                    contentDescription = buildString {
                        append(period.label).append('，').append(period.weatherDescription)
                        period.precipitationProbabilityPercent?.let {
                            append("，降雨機率").append(it).append("百分比")
                        }
                        append('，').append(formatPriorityTemperature(period))
                    }
                },
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        period.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isPrimary) colors.primary else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(iconTint.copy(alpha = if (dark) .16f else .12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            weatherIcon(period.weatherDescription, daytime),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = iconTint,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        Icons.Default.WaterDrop,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = if (notableRain) colors.primary else colors.primary.copy(alpha = .58f),
                    )
                    Text(
                        rainPercent?.let { "$it%" } ?: "—",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 19.sp,
                            lineHeight = 22.sp,
                        ),
                        fontWeight = FontWeight.Bold,
                        color = if (notableRain) colors.primary else colors.onSurface,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        period.weatherDescription,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        formatPriorityTemperature(period),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface.copy(alpha = .88f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

internal fun upcomingRainSummaryLabel(periods: List<AreaForecastPeriod>): String {
    val chances = periods.mapNotNull { it.precipitationProbabilityPercent?.coerceIn(0, 100) }
    if (chances.isEmpty()) return "暫無資料"
    val maxChance = chances.max()
    val minChance = chances.min()
    return when {
        maxChance == 0 -> "全程 0%"
        minChance == maxChance -> "維持 $maxChance%"
        else -> "最高 $maxChance%"
    }
}

/**
 * Samples the normalized [0, 1] water-level curve across 3-hour forecast slots at [position] in [0, 1].
 *
 * Each slot sits at the center of its equal-width column `(i + 0.5) / count`, connected by
 * monotone cubic Hermite (`smoothStep`) interpolation so the water level never overshoots [0, 1].
 */
internal fun sampleRainWaterLevelFraction(probabilities: List<Int?>, position: Float): Float {
    if (probabilities.isEmpty()) return 0f
    val count = probabilities.size
    val knownIndices = probabilities.indices.filter { probabilities[it] != null }
    if (knownIndices.isEmpty()) return 0f
    fun centerFor(index: Int): Float = (index + 0.5f) / count
    fun levelFor(index: Int): Float = (probabilities[index]!!.coerceIn(0, 100)) / 100f

    val x = position.coerceIn(0f, 1f)
    val firstKnown = knownIndices.first()
    val lastKnown = knownIndices.last()
    if (x <= centerFor(firstKnown)) return levelFor(firstKnown)
    if (x >= centerFor(lastKnown)) return levelFor(lastKnown)

    for (k in 0 until knownIndices.size - 1) {
        val leftIndex = knownIndices[k]
        val rightIndex = knownIndices[k + 1]
        val leftX = centerFor(leftIndex)
        val rightX = centerFor(rightIndex)
        if (x in leftX..rightX) {
            val span = (rightX - leftX).coerceAtLeast(1e-5f)
            val t = ((x - leftX) / span).coerceIn(0f, 1f)
            val smooth = t * t * (3f - 2f * t)
            val leftLevel = levelFor(leftIndex)
            val rightLevel = levelFor(rightIndex)
            return leftLevel + (rightLevel - leftLevel) * smooth
        }
    }
    return levelFor(lastKnown)
}

@Composable
private fun UpcomingRainStrip(
    periods: List<AreaForecastPeriod>,
    animateWaves: Boolean,
    modifier: Modifier = Modifier,
) {
    if (periods.isEmpty()) return
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Asia/Taipei")) }
    val summary = remember(periods) { upcomingRainSummaryLabel(periods) }
    val probabilities = remember(periods) { periods.map { it.precipitationProbabilityPercent } }
    val maxChance = remember(probabilities) { probabilities.filterNotNull().maxOrNull() ?: 0 }
    val colors = MaterialTheme.colorScheme

    Surface(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = buildString {
                append("接下來 12 小時降雨趨勢，").append(summary)
                periods.forEach { period ->
                    append("；").append(formatter.format(period.startAt)).append(" ")
                    append(period.precipitationProbabilityPercent?.let { "降雨機率 $it%" } ?: "降雨機率未知")
                }
            }
        },
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceVariant.copy(alpha = .32f),
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "接下來 12 小時降雨趨勢",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        Icons.Default.WaterDrop,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = if (maxChance >= PRIORITY_NOTABLE_RAIN_PERCENT) {
                            colors.primary
                        } else {
                            colors.onSurfaceVariant.copy(alpha = .7f)
                        },
                    )
                    Text(
                        summary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (maxChance >= PRIORITY_NOTABLE_RAIN_PERCENT) {
                            colors.primary
                        } else {
                            colors.onSurfaceVariant
                        },
                    )
                }
            }
            RainWaterLevelChart(
                probabilities = probabilities,
                animateWaves = animateWaves,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(60.dp)
                    .clip(RoundedCornerShape(10.dp)),
            )
            Row(Modifier.fillMaxWidth()) {
                periods.forEach { period ->
                    val chance = period.precipitationProbabilityPercent ?: -1
                    val isPeak = chance == maxChance && maxChance >= PRIORITY_NOTABLE_RAIN_PERCENT
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            formatter.format(period.startAt),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isPeak) FontWeight.Bold else FontWeight.Medium,
                            color = if (isPeak) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RainWaterLevelChart(
    probabilities: List<Int?>,
    animateWaves: Boolean,
    modifier: Modifier = Modifier,
) {
    val reduceMotion = rememberReduceMotion()
    val fillProgress = remember { Animatable(0f) }
    LaunchedEffect(probabilities) {
        fillProgress.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = .76f, stiffness = Spring.StiffnessLow),
        )
    }
    val wavePhase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(animateWaves, reduceMotion) {
        if (!animateWaves || reduceMotion) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                wavePhase.floatValue = (now - start) / 1_000_000_000f
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val tankBackground = colors.surface.copy(alpha = if (dark) .46f else .58f)
    val guideColor = colors.outline.copy(alpha = if (dark) .22f else .18f)
    val primaryColor = colors.primary
    val onSurfaceColor = colors.onSurface
    val onSurfaceVariantColor = colors.onSurfaceVariant
    val cutoutColor = colors.surface
    val maxChance = remember(probabilities) { probabilities.filterNotNull().maxOrNull() ?: 0 }

    Canvas(modifier.background(tankBackground)) {
        val width = size.width
        val height = size.height
        if (width <= 0f || height <= 0f || probabilities.isEmpty()) {
            return@Canvas
        }

        val topInset = 19.dp.toPx()
        val bottomInset = 5.dp.toPx()
        val usableHeight = (height - topInset - bottomInset).coerceAtLeast(1f)
        val progress = fillProgress.value
        val time = wavePhase.floatValue

        fun baseY(x: Float): Float {
            val fraction = sampleRainWaterLevelFraction(probabilities, x / width) * progress
            return height - bottomInset - fraction * usableHeight
        }

        fun waveY(x: Float, phaseShift: Float, speed: Float, scale: Float): Float {
            val fraction = sampleRainWaterLevelFraction(probabilities, x / width) * progress
            val amp = (0.5f + 1.4f * fraction) * density * scale
            val wavelength = 92f * density
            val ripple = sin(x / wavelength * 2f * PI.toFloat() - time * speed + phaseShift) * amp
            return (baseY(x) + ripple).coerceIn(topInset - 2.dp.toPx(), height - 1.5.dp.toPx())
        }

        // Subtle 50% watermark reference line across the middle of the tank.
        val midY = height - bottomInset - 0.5f * usableHeight
        drawLine(
            color = guideColor,
            start = Offset(0f, midY),
            end = Offset(width, midY),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f),
        )

        val step = 4.dp.toPx().coerceAtLeast(2f)

        // Back harmonic wave for liquid depth.
        val backWavePath = Path().apply {
            moveTo(0f, height)
            var x = 0f
            while (x < width) {
                lineTo(x, waveY(x, phaseShift = 1.4f, speed = 1.7f, scale = 0.85f))
                x += step
            }
            lineTo(width, waveY(width, phaseShift = 1.4f, speed = 1.7f, scale = 0.85f))
            lineTo(width, height)
            close()
        }
        drawPath(
            path = backWavePath,
            color = primaryColor.copy(alpha = if (dark) .18f else .14f),
        )

        // Primary water body and surface crest path.
        val frontFillPath = Path()
        val crestLinePath = Path()
        frontFillPath.moveTo(0f, height)
        var x = 0f
        var first = true
        while (x < width) {
            val y = waveY(x, phaseShift = 0f, speed = 2.4f, scale = 1f)
            frontFillPath.lineTo(x, y)
            if (first) {
                crestLinePath.moveTo(x, y)
                first = false
            } else {
                crestLinePath.lineTo(x, y)
            }
            x += step
        }
        val endY = waveY(width, phaseShift = 0f, speed = 2.4f, scale = 1f)
        frontFillPath.lineTo(width, endY)
        if (first) crestLinePath.moveTo(width, endY) else crestLinePath.lineTo(width, endY)
        frontFillPath.lineTo(width, height)
        frontFillPath.close()

        drawPath(
            path = frontFillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    primaryColor.copy(alpha = if (dark) .44f else .34f),
                    primaryColor.copy(alpha = if (dark) .10f else .07f),
                ),
                startY = topInset,
                endY = height,
            ),
        )

        // Vertical stems from each 3-hour slot anchor to the tank floor.
        val count = probabilities.size
        val columnWidth = width / count
        probabilities.forEachIndexed { index, chance ->
            chance ?: return@forEachIndexed
            val nodeX = columnWidth * (index + 0.5f)
            val nodeY = waveY(nodeX, phaseShift = 0f, speed = 2.4f, scale = 1f)
            drawLine(
                color = primaryColor.copy(alpha = if (dark) .22f else .18f),
                start = Offset(nodeX, nodeY),
                end = Offset(nodeX, height),
                strokeWidth = 1.dp.toPx(),
            )
        }

        // Trend crest line (類折線圖主線).
        drawPath(
            path = crestLinePath,
            color = primaryColor.copy(alpha = if (dark) .92f else .85f),
            style = Stroke(
                width = 2.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            ),
        )

        // Anchor nodes and compact percentage labels riding on the water surface at each 3-hour slot.
        val haloPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = cutoutColor.copy(alpha = .85f).toArgb()
            textSize = 11.dp.toPx()
            textAlign = android.graphics.Paint.Align.CENTER
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = 3.dp.toPx()
            strokeJoin = android.graphics.Paint.Join.ROUND
            isFakeBoldText = true
        }
        val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 11.dp.toPx()
            textAlign = android.graphics.Paint.Align.CENTER
        }
        probabilities.forEachIndexed { index, chance ->
            val nodeX = columnWidth * (index + 0.5f)
            if (chance == null) {
                labelPaint.color = onSurfaceVariantColor.copy(alpha = .7f).toArgb()
                labelPaint.isFakeBoldText = false
                drawContext.canvas.nativeCanvas.drawText("—", nodeX, height - 8.dp.toPx(), labelPaint)
                return@forEachIndexed
            }
            val nodeY = waveY(nodeX, phaseShift = 0f, speed = 2.4f, scale = 1f)
            val notable = chance >= PRIORITY_NOTABLE_RAIN_PERCENT
            val isPeak = chance == maxChance && notable
            val center = Offset(nodeX, nodeY)
            if (isPeak) {
                drawCircle(
                    color = primaryColor.copy(alpha = if (dark) .28f else .22f),
                    radius = 7.dp.toPx(),
                    center = center,
                )
            }
            drawCircle(
                color = cutoutColor,
                radius = if (isPeak) 4.5.dp.toPx() else 3.8.dp.toPx(),
                center = center,
            )
            drawCircle(
                color = primaryColor,
                radius = if (isPeak) 3.2.dp.toPx() else 2.5.dp.toPx(),
                center = center,
            )
            val text = "$chance%"
            val labelY = (nodeY - 6.5.dp.toPx()).coerceAtLeast(11.5.dp.toPx())
            labelPaint.color = when {
                isPeak -> primaryColor.toArgb()
                notable -> onSurfaceColor.toArgb()
                else -> onSurfaceVariantColor.toArgb()
            }
            labelPaint.isFakeBoldText = notable
            drawContext.canvas.nativeCanvas.apply {
                drawText(text, nodeX, labelY, haloPaint)
                drawText(text, nodeX, labelY, labelPaint)
            }
        }
    }
}

@Composable
private fun CurrentObservationLine(
    observation: CurrentWeatherObservation?,
    loading: Boolean,
    modifier: Modifier = Modifier,
) {
    val formatter = remember { DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Asia/Taipei")) }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .32f),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                observation != null -> {
                    val description = observation.weatherDescription ?: "目前天氣"
                    Icon(
                        weatherIcon(description),
                        contentDescription = null,
                        modifier = Modifier.size(21.dp),
                        tint = weatherIconColor(description),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        buildString {
                            append("目前 ").append(description)
                            observation.temperatureCelsius?.let { append(" · ").append(formatOneDecimal(it, "°C")) }
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${observation.stationName} ${formatter.format(observation.observedAt)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                loading -> Text("目前觀測載入中", style = MaterialTheme.typography.bodyMedium)
                else -> Text(
                    "目前觀測暫缺",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun formatPriorityTemperature(period: PriorityForecastPeriod): String {
    val minimum = period.minimumTemperatureCelsius
    val maximum = period.maximumTemperatureCelsius
    return when {
        minimum == null || maximum == null -> "溫度 —"
        minimum == maximum -> "$minimum°C"
        else -> "$minimum–$maximum°C"
    }
}

private fun formatOneDecimal(value: Float, suffix: String): String =
    String.format(Locale.TAIWAN, "%.1f%s", value, suffix)

private fun weatherIcon(description: String, daytime: Boolean = true): ImageVector = when {
    "雷" in description -> Icons.Default.Thunderstorm
    "雪" in description -> Icons.Default.AcUnit
    "雨" in description -> Icons.Default.WaterDrop
    "晴" in description -> if (daytime) Icons.Default.WbSunny else Icons.Default.NightsStay
    "雲" in description || "陰" in description -> Icons.Default.Cloud
    else -> Icons.Default.Info
}

@Composable
private fun weatherIconColor(description: String, daytime: Boolean = true): Color = when {
    "雷" in description -> MaterialTheme.colorScheme.tertiary
    "雨" in description -> MaterialTheme.colorScheme.primary
    "晴" in description -> if (daytime) Color(0xFFE6A400) else Color(0xFF8AA8FF)
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun PersistentWeatherMap(state: HomeUiState, viewModel: HomeViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val mapCamera = remember { WeatherMapCameraState(MapCameraPosition(state.mapCenter, state.mapZoom)) }
    val fused = remember { LocationServices.getFusedLocationProviderClient(context) }
    var locating by remember { mutableStateOf(false) }
    var userInitiatedLocate by remember { mutableStateOf(false) }
    var recenterRequest by remember { mutableStateOf<GeoPoint?>(null) }
    val requestDeviceLocation: (Boolean) -> Unit = { userInitiated ->
        val targetAtRequest = viewModel.uiState.value.target
        if (!locating && (userInitiated || !targetAtRequest.isManuallySelected)) {
            locating = true
            if (userInitiated) userInitiatedLocate = true
            val targetIsUnchanged = {
                val target = viewModel.uiState.value.target
                target.copy(displayName = targetAtRequest.displayName) == targetAtRequest
            }
            requestBestLocation(
                client = fused,
                onSuccess = { location ->
                    locating = false
                    val point = GeoPoint(location.latitude, location.longitude)
                    if (!targetIsUnchanged()) {
                        userInitiatedLocate = false
                    } else if (shouldRefreshDeviceTarget(targetAtRequest, point)) {
                        viewModel.selectTarget(point, true)
                    } else {
                        // Recenter a panned map without invalidating and
                        // downloading all location-dependent weather again.
                        recenterRequest = point
                    }
                },
                onFailure = { reason ->
                    locating = false
                    userInitiatedLocate = false
                    if (targetIsUnchanged()) viewModel.showMessage(reason)
                },
            )
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (grants.values.any { it }) {
            requestDeviceLocation(true)
        } else {
            userInitiatedLocate = false
            viewModel.showMessage("需要位置權限才能回到目前位置")
        }
    }
    val locateOrRequestPermission = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (granted) requestDeviceLocation(true)
        else permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    var mapLoaded by remember { mutableStateOf(false) }
    val mapLoadStarted = remember { StartupDiagnostics.begin("map.visibleLoad") }
    DisposableEffect(Unit) {
        StartupDiagnostics.event("map.workspace.enter")
        onDispose { StartupDiagnostics.event("map.workspace.dispose") }
    }
    var mapLoadTimedOut by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val alreadyGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (alreadyGranted) requestDeviceLocation(false)
    }
    val darkMap = MaterialTheme.colorScheme.background.luminance() < .35f
    LaunchedEffect(mapLoaded) {
        if (!mapLoaded) {
            delay(8_000)
            if (!mapLoaded) {
                mapLoadTimedOut = true
                StartupDiagnostics.event("map.visibleLoad.timeout")
            }
        } else {
            mapLoadTimedOut = false
        }
    }
    val renderTheme = if (darkMap) RenderTheme.DARK else RenderTheme.LIGHT
    val grid = state.activeGrid
    val quantitativeGrid = state.quantitativeForecastFrames.getOrNull(state.quantitativeForecastIndex)
    // Keep the base map attribution clear of our docked bottom controls and legend.
    val mapBottomContentPadding = when {
        state.destination == AppDestination.PRECIPITATION -> 82.dp
        state.legendExpanded -> 64.dp
        else -> 40.dp
    }
    // Google Maps centers the camera target in the area above its bottom padding;
    // osmdroid applies no padding to its projection.
    val mapCenterBottomInset = if (configuredMapProvider == MapProvider.GOOGLE) mapBottomContentPadding else 0.dp
    val mapCenterBottomInsetPx by rememberUpdatedState(with(LocalDensity.current) { mapCenterBottomInset.toPx() })
    val windCamera = remember(mapCamera) {
        {
            val position = mapCamera.position
            WindParticleCamera(position.center, position.zoom, bottomInsetPx = mapCenterBottomInsetPx)
        }
    }
    var frontTileSlot by remember(renderTheme) { mutableIntStateOf(0) }
    var slot0Frame by remember(renderTheme) { mutableStateOf<Pair<WeatherGrid, android.graphics.Bitmap>?>(null) }
    var slot1Frame by remember(renderTheme) { mutableStateOf<Pair<WeatherGrid, android.graphics.Bitmap>?>(null) }
    var displayedGrid by remember(renderTheme) { mutableStateOf<WeatherGrid?>(null) }
    var displayedMinute by remember(renderTheme) { mutableIntStateOf(state.selectedMinute) }
    var timelineFromMinute by remember(renderTheme) { mutableIntStateOf(state.selectedMinute) }
    var timelineToMinute by remember(renderTheme) { mutableIntStateOf(state.selectedMinute) }
    val tileBlend = remember(renderTheme) { Animatable(0f) }
    var backBufferVisible by remember(renderTheme) { mutableStateOf(false) }

    LaunchedEffect(state.destination, grid, renderTheme) {
        if (state.destination != AppDestination.NOW) return@LaunchedEffect
        val targetGrid = grid
        if (targetGrid == null) {
            slot0Frame = null
            slot1Frame = null
            displayedGrid = null
            backBufferVisible = false
            return@LaunchedEffect
        }
        val shown = displayedGrid
        val targetBitmap = withContext(Dispatchers.Default) {
            WeatherGridBitmapRenderer.render(targetGrid, weatherRenderStyle(targetGrid.unit, renderTheme))
        }
        val activeSlotFrame = if (frontTileSlot == 0) slot0Frame else slot1Frame
        if (shown != null && activeSlotFrame != null &&
            (shown === targetGrid || shown.rendersSameFrameAs(targetGrid))
        ) {
            if (tileBlend.value > 0f) {
                tileBlend.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = (TILE_COVERAGE_BLEND_DURATION_MILLIS * tileBlend.value)
                            .roundToInt()
                            .coerceAtLeast(1),
                        easing = FastOutSlowInEasing,
                    ),
                )
            }
            backBufferVisible = false
            if (frontTileSlot == 0) slot0Frame = targetGrid to targetBitmap
            else slot1Frame = targetGrid to targetBitmap
            displayedGrid = targetGrid
            displayedMinute = state.selectedMinute
            timelineFromMinute = state.selectedMinute
            timelineToMinute = state.selectedMinute
            viewModel.onWeatherFramePresented(targetGrid)
            return@LaunchedEffect
        }

        if (activeSlotFrame == null) {
            if (frontTileSlot == 0) slot0Frame = targetGrid to targetBitmap
            else slot1Frame = targetGrid to targetBitmap
            backBufferVisible = false
            tileBlend.snapTo(0f)
            displayedGrid = targetGrid
            displayedMinute = state.selectedMinute
            timelineFromMinute = state.selectedMinute
            timelineToMinute = state.selectedMinute
            viewModel.onWeatherFramePresented(targetGrid)
            return@LaunchedEffect
        }

        val isPlaybackBlend = state.isPlaying && shown?.unit == targetGrid.unit
        val isCoverageBlend = !isPlaybackBlend && shown != null && shown.isCoverageTransitionTo(targetGrid)
        val backTileSlot = 1 - frontTileSlot
        tileBlend.snapTo(0f)
        if (backTileSlot == 0) slot0Frame = targetGrid to targetBitmap
        else slot1Frame = targetGrid to targetBitmap
        backBufferVisible = true
        withFrameNanos { }

        if (isPlaybackBlend) {
            timelineFromMinute = displayedMinute
            timelineToMinute = state.selectedMinute
            tileBlend.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = TILE_BLEND_DURATION_MILLIS,
                    easing = LinearEasing,
                ),
            )
        } else if (isCoverageBlend) {
            tileBlend.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = TILE_COVERAGE_BLEND_DURATION_MILLIS,
                    easing = FastOutSlowInEasing,
                ),
            )
        } else {
            tileBlend.snapTo(1f)
        }
        frontTileSlot = backTileSlot
        backBufferVisible = false
        displayedGrid = targetGrid
        displayedMinute = state.selectedMinute
        timelineFromMinute = state.selectedMinute
        timelineToMinute = state.selectedMinute
        tileBlend.snapTo(0f)
        viewModel.onWeatherFramePresented(targetGrid)
    }

    var quantitativeFrame by remember(renderTheme) {
        mutableStateOf<Pair<WeatherGrid, android.graphics.Bitmap>?>(null)
    }
    LaunchedEffect(state.destination, quantitativeGrid, renderTheme) {
        if (state.destination != AppDestination.PRECIPITATION) return@LaunchedEffect
        val target = quantitativeGrid
        if (target == null) {
            quantitativeFrame = null
            return@LaunchedEffect
        }
        val style = when (target.unit) {
            WeatherUnit.MILLIMETERS_ONE_HOUR -> WeatherRenderStyle.hourlyRain(renderTheme, 1f)
            WeatherUnit.MILLIMETERS_PER_HOUR -> WeatherRenderStyle.rain(renderTheme, 1f)
            WeatherUnit.MILLIMETERS_TWELVE_HOURS -> WeatherRenderStyle.twelveHourRain(renderTheme, 1f)
            else -> null
        } ?: return@LaunchedEffect
        val bitmap = withContext(Dispatchers.Default) {
            WeatherGridBitmapRenderer.render(target, style)
        }
        quantitativeFrame = target to bitmap
    }
    val tileWeights = tileBlendWeights(frontTileSlot, tileBlend.value)
    val timelineMinute = if (state.isPlaying) {
        timelineFromMinute + (timelineToMinute - timelineFromMinute) * tileBlend.value
    } else {
        state.selectedMinute.toFloat()
    }
    var lastCameraTarget by remember { mutableStateOf(state.target) }
    var lastRegionSelectionCount by remember { mutableIntStateOf(state.regionSelectionCount) }
    var cameraRequest by remember { mutableStateOf<MapCameraRequest?>(null) }
    var initialPositionSettled by remember { mutableStateOf(false) }
    LaunchedEffect(state.target, state.regionSelectionCount, recenterRequest) {
        val selectedRegionPoint = state.target.coordinate.takeIf {
            state.regionSelectionCount != lastRegionSelectionCount && state.target.forecastRegion != null
        }
        val request = resolveCameraRequest(
            target = state.target,
            lastCameraTarget = lastCameraTarget,
            recenterRequest = selectedRegionPoint ?: recenterRequest,
            currentPosition = mapCamera.position,
            mapLoaded = mapLoaded,
            userInitiatedLocate = userInitiatedLocate,
            initialPositionSettled = initialPositionSettled,
        )
        lastCameraTarget = state.target
        lastRegionSelectionCount = state.regionSelectionCount
        if (request != null) {
            cameraRequest = request
        }
        if (mapLoaded || state.target.isDeviceLocation) {
            initialPositionSettled = true
        }
        userInitiatedLocate = false
        recenterRequest = null
    }
    var mapSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val density = LocalDensity.current
    val setTyphoonEnabled: (Boolean) -> Unit = { enabled ->
        viewModel.setTyphoonEnabled(enabled)
        if (enabled && mapSize.width > 0) {
            nearestCyclone(state.tropicalCyclones, state.target.coordinate)?.let { cyclone ->
                cameraRequest = with(density) {
                    typhoonFocusCamera(
                        cyclone = cyclone,
                        target = state.target.coordinate,
                        widthDp = mapSize.width.toDp().value,
                        heightDp = mapSize.height.toDp().value - mapCenterBottomInset.value,
                    )
                }
            }
        }
    }
    val focusNearestTyphoon: () -> Unit = {
        if (!state.layers.typhoonEnabled) viewModel.setTyphoonEnabled(true)
        nearestCyclone(state.tropicalCyclones, state.target.coordinate)?.let { cyclone ->
            if (mapSize.width > 0) cameraRequest = with(density) {
                typhoonCenterCamera(
                    cyclone = cyclone,
                    widthDp = mapSize.width.toDp().value,
                    heightDp = mapSize.height.toDp().value - mapCenterBottomInset.value,
                )
            }
        }
    }
    // Written by onSizeChanged and read only during layout, so neither recomposes the map.
    val topControlsHeight = remember { mutableIntStateOf(0) }
    val bottomControlsHeight = remember { mutableIntStateOf(0) }
    val groundOverlays = buildList {
        if (state.destination == AppDestination.NOW) {
            val nowOverlayOpacity = if (state.layers.primary == PrimaryLayer.CLOUD) {
                maxOf(state.layers.opacity, 0.88f)
            } else {
                state.layers.opacity
            }
            slot0Frame?.let { (frameGrid, frameBitmap) ->
                add(
                    WeatherGroundOverlay(
                        key = "now-0-${frameGrid.bounds}",
                        bitmap = frameBitmap,
                        bounds = frameGrid.bounds,
                        transparency = (1f - nowOverlayOpacity * tileWeights.first).coerceIn(0f, 1f),
                        zIndex = 2f,
                        visible = frontTileSlot == 0 || backBufferVisible,
                    ),
                )
            }
            slot1Frame?.let { (frameGrid, frameBitmap) ->
                add(
                    WeatherGroundOverlay(
                        key = "now-1-${frameGrid.bounds}",
                        bitmap = frameBitmap,
                        bounds = frameGrid.bounds,
                        transparency = (1f - nowOverlayOpacity * tileWeights.second).coerceIn(0f, 1f),
                        zIndex = 2.1f,
                        visible = frontTileSlot == 1 || backBufferVisible,
                    ),
                )
            }
        } else if (state.destination == AppDestination.PRECIPITATION) {
            quantitativeFrame?.let { (frameGrid, frameBitmap) ->
                add(
                    WeatherGroundOverlay(
                        key = "precipitation-${frameGrid.bounds}",
                        bitmap = frameBitmap,
                        bounds = frameGrid.bounds,
                        transparency = (1f - QUANTITATIVE_FORECAST_OPACITY).coerceIn(0f, 1f),
                        zIndex = 2f,
                        visible = true,
                    ),
                )
            }
        }
    }

    val mapCoverAlpha by animateFloatAsState(
        targetValue = if (mapLoaded) 0f else 1f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "persistentMapCoverAlpha",
    )

    Box(modifier.onSizeChanged { mapSize = it }) {
        val showTyphoon = state.destination == AppDestination.NOW &&
            state.layers.typhoonEnabled && state.tropicalCyclones.isNotEmpty()
        WeatherBaseMap(
            camera = mapCamera,
            darkMap = darkMap,
            target = state.target,
            cameraRequest = cameraRequest,
            onCameraRequestHandled = { cameraRequest = null },
            weatherLayers = emptyList(),
            bottomContentPadding = mapBottomContentPadding,
            onLongPress = { viewModel.selectTarget(it) },
            onTap = { viewModel.selectTarget(it) },
            onMapLoaded = {
                if (!mapLoaded) StartupDiagnostics.end("map.visibleLoad", mapLoadStarted)
                mapLoaded = true
                StartupDiagnostics.event("map.loaded.spinnerHidden")
            },
            onCameraIdle = { viewModel.setMapViewport(center = it.center, zoom = it.zoom) },
            modifier = Modifier.fillMaxSize(),
            typhoon = if (showTyphoon) TyphoonMapLayer(state.tropicalCyclones, darkMap) else null,
            groundOverlays = groundOverlays,
        )
        // Cover the map SurfaceView with the theme background until the first styled
        // frame finishes loading so switching back to a map tab never flashes light.
        if (mapCoverAlpha > 0.001f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = mapCoverAlpha }
                    .background(MaterialTheme.colorScheme.background),
            )
        }
        if (state.destination == AppDestination.NOW && state.layers.windEnabled) {
            WindParticleOverlay(
                windGrid = state.windGrid,
                winds = state.winds,
                camera = windCamera,
                darkMap = darkMap,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (state.destination == AppDestination.NOW && (state.layers.windEnabled || showTyphoon)) {
            Column(
                modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.layers.windEnabled) {
                    WindLegend(provenance = state.windProvenance, darkMap = darkMap)
                }
                if (showTyphoon) {
                    nearestCyclone(state.tropicalCyclones, state.target.coordinate)?.let { cyclone ->
                        TyphoonLegend(
                            cyclone = cyclone,
                            otherCount = state.tropicalCyclones.size - 1,
                            darkMap = darkMap,
                        )
                    }
                }
            }
        }
        if (state.destination == AppDestination.NOW) {
            MapOverlayToolbar(
                state,
                viewModel,
                setTyphoonEnabled,
                Modifier
                    .align(Alignment.TopEnd)
                    .onSizeChanged { topControlsHeight.intValue = it.height }
                    .padding(top = MAP_ACTION_MARGIN, end = MAP_ACTION_MARGIN),
            )
            val bottomTouchOverhangPx = if (state.layers.primary == PrimaryLayer.CLOUD) 0 else
                with(density) { TIMELINE_TOUCH_OVERHANG.roundToPx() }
            val measureBottomControls = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged {
                    bottomControlsHeight.intValue = (it.height - bottomTouchOverhangPx).coerceAtLeast(0)
                }
            if (state.layers.primary == PrimaryLayer.ONE_HOUR_RAIN) {
                OneHourRainControls(state, measureBottomControls)
            } else if (state.layers.primary == PrimaryLayer.CLOUD) {
                if (state.legendExpanded) {
                    DockedMapBottomBar(modifier = measureBottomControls, topTouchOverhang = 0.dp) {
                        WeatherLegend(
                            unit = WeatherUnit.LUMINANCE,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            } else {
                TimelineControls(
                    state = state,
                    viewModel = viewModel,
                    timelineMinute = timelineMinute,
                    modifier = measureBottomControls,
                )
            }
        } else if (state.destination == AppDestination.PRECIPITATION) {
            QuantitativePrecipitationControls(
                state = state,
                viewModel = viewModel,
                locating = locating,
                onLocate = locateOrRequestPermission,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (state.destination == AppDestination.NOW) MapEndActions(
            topControlsHeightPx = { topControlsHeight.intValue },
            bottomControlsHeightPx = {
                if (state.layers.primary == PrimaryLayer.CLOUD && !state.legendExpanded) 0
                else bottomControlsHeight.intValue
            },
            locating = locating,
            onLocate = locateOrRequestPermission,
            secondaryAction = if (state.tropicalCyclones.isNotEmpty()) {
                { TyphoonCenterButton(onClick = focusNearestTyphoon) }
            } else null,
        )
        if (!mapLoaded) {
            Surface(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = .94f),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!mapLoadTimedOut) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.Map, null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (mapLoadTimedOut) {
                            when (configuredMapProvider) {
                                MapProvider.GOOGLE -> "Google 地圖載入較久\n請確認網路；若持續空白，檢查 Maps SDK、計費與金鑰限制"
                                MapProvider.OSM -> "OpenStreetMap 圖磚無法載入\n請確認網路連線與 local.properties 的圖磚網址"
                            }
                        } else {
                            "正在載入 ${configuredMapProvider.displayName}…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

internal fun resolveCameraRequest(
    target: TargetLocation,
    lastCameraTarget: TargetLocation,
    recenterRequest: GeoPoint?,
    currentPosition: MapCameraPosition,
    mapLoaded: Boolean,
    userInitiatedLocate: Boolean = false,
    initialPositionSettled: Boolean = true,
    durationMs: Int = DEFAULT_CAMERA_ANIMATION_DURATION_MS,
): MapCameraRequest? {
    val targetChanged = target.copy(displayName = lastCameraTarget.displayName) != lastCameraTarget
    val requestedPoint = recenterRequest ?: target.coordinate.takeIf { targetChanged }
    if (requestedPoint == null) return null
    val targetZoom = if (recenterRequest != null || target.isDeviceLocation) {
        DEFAULT_MAP_ZOOM
    } else currentPosition.zoom.coerceAtLeast(10f)
    val needsMove = abs(currentPosition.center.latitude - requestedPoint.latitude) > .00001 ||
        abs(currentPosition.center.longitude - requestedPoint.longitude) > .00001 ||
        abs(currentPosition.zoom - targetZoom) > .01f
    if (!needsMove) return null

    val isUserLocate = userInitiatedLocate || recenterRequest != null
    val shouldAnimate = mapLoaded && (isUserLocate || initialPositionSettled || !target.isDeviceLocation)
    return MapCameraRequest(
        point = requestedPoint,
        zoom = targetZoom,
        animate = shouldAnimate,
        durationMs = durationMs,
    )
}

internal fun shouldRefreshDeviceTarget(
    current: TargetLocation,
    candidate: GeoPoint,
    thresholdMeters: Double = DEVICE_LOCATION_REFRESH_THRESHOLD_METERS,
): Boolean {
    if (!current.isDeviceLocation) return true
    val latitudeDelta = Math.toRadians(candidate.latitude - current.coordinate.latitude)
    val longitudeDelta = Math.toRadians(candidate.longitude - current.coordinate.longitude)
    val firstLatitude = Math.toRadians(current.coordinate.latitude)
    val secondLatitude = Math.toRadians(candidate.latitude)
    val haversine = kotlin.math.sin(latitudeDelta / 2).let { it * it } +
        kotlin.math.cos(firstLatitude) * kotlin.math.cos(secondLatitude) *
        kotlin.math.sin(longitudeDelta / 2).let { it * it }
    val angularDistance = 2 * kotlin.math.atan2(
        kotlin.math.sqrt(haversine),
        kotlin.math.sqrt((1 - haversine).coerceAtLeast(0.0)),
    )
    return EARTH_RADIUS_METERS * angularDistance >= thresholdMeters
}

@SuppressLint("MissingPermission")
internal fun requestBestLocation(
    client: FusedLocationProviderClient,
    onSuccess: (Location) -> Unit,
    onFailure: (String) -> Unit,
) {
    client.lastLocation
        .addOnSuccessListener { cached ->
            val cacheAgeMillis = cached?.let { System.currentTimeMillis() - it.time } ?: Long.MAX_VALUE
            if (cached != null && cacheAgeMillis in 0..LOCATION_CACHE_MAX_AGE_MILLIS) {
                onSuccess(cached)
                return@addOnSuccessListener
            }
            val fallback = cached?.takeIf { cacheAgeMillis in 0..LOCATION_FALLBACK_MAX_AGE_MILLIS }
            val request = CurrentLocationRequest.Builder()
                // A weather target does not need a slow GPS-only fix. Android can
                // still use a recent high-accuracy fix when one is available.
                .setPriority(Priority.PRIORITY_BALANCED_POWER_ACCURACY)
                .setMaxUpdateAgeMillis(LOCATION_CACHE_MAX_AGE_MILLIS)
                .setDurationMillis(LOCATION_REQUEST_TIMEOUT_MILLIS)
                .build()
            val cancellation = CancellationTokenSource()
            client.getCurrentLocation(request, cancellation.token)
                .addOnSuccessListener { current ->
                    when {
                        current != null -> onSuccess(current)
                        fallback != null -> onSuccess(fallback)
                        else -> onFailure("暫時無法取得位置，請開啟裝置定位後再試")
                    }
                }
                .addOnFailureListener {
                    if (fallback != null) onSuccess(fallback)
                    else onFailure("定位失敗：${it.message ?: "請確認裝置定位已開啟"}")
                }
        }
        .addOnFailureListener { onFailure("定位失敗：${it.message ?: "無法讀取快取位置"}") }
}

private const val LOCATION_CACHE_MAX_AGE_MILLIS = 2 * 60 * 1_000L
private const val LOCATION_FALLBACK_MAX_AGE_MILLIS = 30 * 60 * 1_000L
private const val LOCATION_REQUEST_TIMEOUT_MILLIS = 5_000L
private const val TILE_BACK_BUFFER_SETTLE_MILLIS = 32L
private const val TILE_COVERAGE_BACK_BUFFER_SETTLE_MILLIS = 96L
private const val TILE_BLEND_DURATION_MILLIS = 650
private const val TILE_COVERAGE_BLEND_DURATION_MILLIS = 420
private const val DEVICE_LOCATION_REFRESH_THRESHOLD_METERS = 100.0
private const val EARTH_RADIUS_METERS = 6_371_000.0

internal data class TileBlendWeights(val first: Float, val second: Float)

/**
 * True when two grids render identical tiles. Mirrors the identity used by the
 * tile cache key and the view model's presented-frame key.
 */
internal fun WeatherGrid.rendersSameFrameAs(other: WeatherGrid): Boolean =
    sourceId == other.sourceId &&
        validAt == other.validAt &&
        unit == other.unit &&
        width == other.width &&
        height == other.height &&
        bounds == other.bounds

/**
 * True when switching between two coverage products of the same physical layer
 * (such as wide vs. regional radar), which should crossfade smoothly instead of
 * snapping abruptly.
 */
internal fun WeatherGrid.isCoverageTransitionTo(other: WeatherGrid): Boolean =
    unit == other.unit && (sourceId != other.sourceId || bounds != other.bounds)

internal fun tileBlendWeights(frontSlot: Int, progress: Float): TileBlendWeights {
    require(frontSlot == 0 || frontSlot == 1)
    val blend = progress.coerceIn(0f, 1f)
    val first = if (frontSlot == 0) 1f - blend else blend
    return TileBlendWeights(first = first, second = 1f - first)
}

@Composable
private fun WindLegend(provenance: WindProvenance, darkMap: Boolean, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = .92f),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(
                    windColor(0f, darkMap) to "弱",
                    windColor(3f, darkMap) to "3",
                    windColor(7f, darkMap) to "7",
                    windColor(11f, darkMap) to "11+ m/s",
                ).forEach { (color, label) ->
                    Box(Modifier.size(9.dp).background(color, RoundedCornerShape(99.dp)))
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
            if (provenance == WindProvenance.UNAVAILABLE) {
                Text(
                    "風場資料尚不可用",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TyphoonLegend(
    cyclone: TropicalCyclone,
    otherCount: Int,
    darkMap: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = remember(darkMap) { typhoonPalette(darkMap) }
    val latest = cyclone.latest
    val time = remember(latest.time) {
        DateTimeFormatter.ofPattern("M/d HH:mm", Locale.TAIWAN)
            .withZone(ZoneId.of("Asia/Taipei"))
            .format(latest.time)
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = .92f),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                buildString {
                    append(cyclone.displayName)
                    if (otherCount > 0) append(" 等 ${otherCount + 1} 個")
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                listOfNotNull(
                    "$time 定位",
                    latest.maxWindMetersPerSecond?.let { "${it.roundToInt()} m/s" },
                    latest.pressureHectopascals?.let { "${it.roundToInt()} hPa" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(
                    palette.galeEdge to "7 級風",
                    palette.stormEdge to "10 級風",
                    palette.probabilityEdge to "70% 路徑",
                ).forEach { (color, label) ->
                    Box(Modifier.size(9.dp).background(color, RoundedCornerShape(99.dp)))
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

/**
 * Map buttons stacked at the bottom end, just above the bottom controls and below
 * the top controls. Both heights are read only during layout so panel drags and
 * legend toggles move the buttons without recomposition. When the map is too short
 * for every button, the upper ones are skipped and the last button always stays.
 */
@Composable
internal fun MapEndActions(
    topControlsHeightPx: () -> Int,
    bottomControlsHeightPx: () -> Int,
    locating: Boolean,
    onLocate: () -> Unit,
    modifier: Modifier = Modifier,
    secondaryAction: (@Composable () -> Unit)? = null,
) {
    val bottomInset = remember { Animatable(0f) }
    val currentBottom by rememberUpdatedState(bottomControlsHeightPx)
    LaunchedEffect(Unit) {
        var settled = false
        snapshotFlow { currentBottom() }.collectLatest { target ->
            if (settled) bottomInset.animateTo(target.toFloat()) else bottomInset.snapTo(target.toFloat())
            settled = target > 0
        }
    }
    Layout(
        content = {
            secondaryAction?.invoke()
            MapLocateButton(locating, onLocate)
        },
        modifier = modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            val margin = MAP_ACTION_MARGIN.roundToPx()
            val top = topControlsHeightPx() + margin
            var bottom = constraints.maxHeight - bottomInset.value.roundToInt() - margin
            placeables.asReversed().forEachIndexed { index, placeable ->
                if (index > 0 && bottom - placeable.height < top) return@layout
                bottom -= placeable.height
                placeable.place(constraints.maxWidth - margin - placeable.width, bottom)
                bottom -= margin
            }
        }
    }
}

@Composable
internal fun MapLocateButton(locating: Boolean, onLocate: () -> Unit) {
    FloatingActionButton(
        onClick = onLocate,
        modifier = Modifier
            .size(48.dp)
            .semantics { contentDescription = if (locating) "正在取得目前位置" else "回到目前位置" },
    ) {
        if (locating) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        else Icon(Icons.Default.MyLocation, "回到目前位置")
    }
}

@Composable
private fun TyphoonCenterButton(onClick: () -> Unit) {
    FloatingActionButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(Icons.Default.Cyclone, "移到颱風中心")
    }
}

private val MAP_ACTION_MARGIN = 12.dp
internal const val OVERLAY_TOOLBAR_AUTO_COLLAPSE_MILLIS = 3_000L

internal class AutoCollapseState {
    var expanded by mutableStateOf(false)
        private set
    var interactionGeneration by mutableIntStateOf(0)
        private set
    var pointerPressed by mutableStateOf(false)
        private set

    val shouldRunAutoCollapseTimer: Boolean
        get() = expanded && !pointerPressed

    fun expand() {
        expanded = true
        pointerPressed = false
        interactionGeneration++
    }

    fun collapse() {
        expanded = false
        pointerPressed = false
    }

    fun onPointerActivity(pressed: Boolean) {
        if (!expanded) return
        pointerPressed = pressed
        interactionGeneration++
    }

    fun onAction() {
        if (!expanded) return
        interactionGeneration++
    }

    fun onTimeout() {
        if (!pointerPressed) {
            collapse()
        }
    }
}

@Composable
internal fun rememberAutoCollapseState(timeoutMillis: Long): AutoCollapseState {
    val state = remember { AutoCollapseState() }
    val generation = state.interactionGeneration
    LaunchedEffect(state.expanded, generation, state.pointerPressed, timeoutMillis) {
        if (state.shouldRunAutoCollapseTimer) {
            delay(timeoutMillis)
            if (state.interactionGeneration == generation) {
                state.onTimeout()
            }
        }
    }
    return state
}

internal fun Modifier.trackAutoCollapseInteraction(state: AutoCollapseState): Modifier = pointerInput(state) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            state.onPointerActivity(pressed = event.changes.any { it.pressed })
        }
    }
}

/**
 * Independent overlay toggles at the top end of the map. Stays collapsed as a
 * single 48 dp circle until tapped, then auto-collapses after inactivity inside
 * the toolbar region. Primary layers live in [MapLayerRail].
 */
@Composable
private fun MapOverlayToolbar(
    state: HomeUiState,
    viewModel: HomeViewModel,
    onTyphoonToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val toolbarState = rememberAutoCollapseState(OVERLAY_TOOLBAR_AUTO_COLLAPSE_MILLIS)
    val hasActiveOverlay = state.layers.windEnabled ||
        (state.tropicalCyclones.isNotEmpty() && state.layers.typhoonEnabled) ||
        state.legendExpanded
    val colors = IconButtonDefaults.iconToggleButtonColors(
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        checkedContentColor = MaterialTheme.colorScheme.primary,
    )
    val expandProgress by animateFloatAsState(
        targetValue = if (toolbarState.expanded) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 360f),
        label = "overlay-toolbar-expand",
    )
    Surface(
        modifier = modifier.trackAutoCollapseInteraction(toolbarState),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = .94f),
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
    ) {
        Layout(
            modifier = Modifier.clipToBounds(),
            content = {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clickable(
                            enabled = !toolbarState.expanded,
                            onClick = { toolbarState.expand() },
                        )
                        .graphicsLayer {
                            val collapsedAlpha = (1f - expandProgress / 0.45f).coerceIn(0f, 1f)
                            alpha = collapsedAlpha
                            val scale = 0.84f + 0.16f * collapsedAlpha
                            scaleX = scale
                            scaleY = scale
                        }
                        .semantics {
                            role = Role.Button
                            contentDescription = "展開風場、颱風與圖例開關"
                        }
                        .then(if (toolbarState.expanded) Modifier.clearAndSetSemantics { } else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Layers,
                        contentDescription = null,
                        tint = if (hasActiveOverlay) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Column(
                    modifier = Modifier
                        .graphicsLayer {
                            val expandedAlpha = ((expandProgress - 0.15f) / 0.85f).coerceIn(0f, 1f)
                            alpha = expandedAlpha
                            translationY = -(1f - expandProgress) * 10.dp.toPx()
                        }
                        .then(if (!toolbarState.expanded) Modifier.clearAndSetSemantics { } else Modifier),
                ) {
                    IconToggleButton(
                        checked = state.layers.windEnabled,
                        onCheckedChange = {
                            if (toolbarState.expanded) {
                                toolbarState.onAction()
                                viewModel.setWindEnabled(it)
                            }
                        },
                        colors = colors,
                    ) {
                        Icon(Icons.Default.Air, "風場")
                    }
                    if (state.tropicalCyclones.isNotEmpty()) {
                        IconToggleButton(
                            checked = state.layers.typhoonEnabled,
                            onCheckedChange = {
                                if (toolbarState.expanded) {
                                    toolbarState.onAction()
                                    onTyphoonToggle(it)
                                }
                            },
                            colors = colors,
                        ) {
                            Icon(Icons.Default.Cyclone, "颱風路徑與暴風圈")
                        }
                    }
                    IconToggleButton(
                        checked = state.legendExpanded,
                        onCheckedChange = {
                            if (toolbarState.expanded) {
                                toolbarState.onAction()
                                viewModel.toggleLegend()
                            }
                        },
                        colors = colors,
                    ) {
                        Icon(Icons.Default.Gradient, "圖例")
                    }
                }
            },
        ) { measurables, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val collapsedPlaceable = measurables[0].measure(loose)
            val expandedPlaceable = measurables[1].measure(loose)
            val width = maxOf(collapsedPlaceable.width, expandedPlaceable.width)
            val height = (
                collapsedPlaceable.height +
                    (expandedPlaceable.height - collapsedPlaceable.height) * expandProgress
                ).roundToInt().coerceAtLeast(collapsedPlaceable.height)
            layout(width, height) {
                if (expandProgress < 1f) {
                    collapsedPlaceable.place(0, 0)
                }
                if (expandProgress > 0f) {
                    expandedPlaceable.place(0, 0)
                }
            }
        }
    }
}

/** Visible strip height of the docked map bottom bar (excluding the invisible top touch overhang). */
internal val TIMELINE_BAR_VISIBLE_HEIGHT = 38.dp

/** Invisible touch extension above the top divider so controls keep a 48 dp touch target. */
internal val TIMELINE_TOUCH_OVERHANG = 10.dp

private val TIMELINE_ROW_TOUCH_HEIGHT = TIMELINE_BAR_VISIBLE_HEIGHT + TIMELINE_TOUCH_OVERHANG
private val TIMELINE_TRACK_HORIZONTAL_INSET = 8.dp

@Composable
internal fun DockedMapBottomBar(
    modifier: Modifier = Modifier,
    topTouchOverhang: androidx.compose.ui.unit.Dp = TIMELINE_TOUCH_OVERHANG,
    content: @Composable ColumnScope.() -> Unit,
) {
    val surfaceColor = MaterialTheme.colorScheme.surface.copy(alpha = .94f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .padding(bottom = 5.dp)
            .drawBehind {
                val topY = topTouchOverhang.toPx().coerceIn(0f, size.height)
                val visibleHeight = (size.height - topY).coerceAtLeast(0f)
                val corner = 19.dp.toPx().coerceAtMost(visibleHeight / 2f)
                drawRoundRect(
                    color = surfaceColor,
                    topLeft = Offset(0f, topY),
                    size = Size(size.width, visibleHeight),
                    cornerRadius = CornerRadius(corner, corner),
                )
            },
        content = content,
    )
}

@Composable
private fun OneHourRainControls(state: HomeUiState, modifier: Modifier = Modifier) {
    val grid = state.quantitativeRainGrid
    val amount = grid?.sample(state.target.coordinate)
    DockedMapBottomBar(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(TIMELINE_ROW_TOUCH_HEIGHT)
                .padding(top = TIMELINE_TOUCH_OVERHANG, start = 14.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.WaterDrop,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "未來 1 小時累積雨量",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                grid?.sourceId ?: "等待 F-B0046-001 數值格點",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                amount?.let { "%.1f mm".format(it) } ?: "此點無有效值",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (state.legendExpanded) {
            WeatherLegend(
                unit = WeatherUnit.MILLIMETERS_ONE_HOUR,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun TimelineControls(
    state: HomeUiState,
    viewModel: HomeViewModel,
    timelineMinute: Float,
    modifier: Modifier = Modifier,
) {
    val stepCount = OBSERVATION_HISTORY_MINUTES / OBSERVATION_FRAME_INTERVAL_MINUTES
    val timeLabel = if (state.selectedMinute < 0) "${-state.selectedMinute} 分前" else "現在"
    DockedMapBottomBar(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(TIMELINE_ROW_TOUCH_HEIGHT)
                .padding(start = 4.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TimelinePlayButton(
                isPlaying = state.isPlaying,
                isPending = state.isPlaybackPending,
                onClick = viewModel::togglePlayback,
            )
            Box(
                modifier = Modifier
                    .padding(top = TIMELINE_TOUCH_OVERHANG)
                    .width(52.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
            TimelineScrubber(
                value = timelineMinute,
                valueRange = -OBSERVATION_HISTORY_MINUTES.toFloat()..0f,
                stepCount = stepCount,
                majorStepEvery = 3,
                visualTopInset = TIMELINE_TOUCH_OVERHANG,
                onValueChange = { raw ->
                    viewModel.setMinute(
                        (raw / OBSERVATION_FRAME_INTERVAL_MINUTES).roundToInt() *
                            OBSERVATION_FRAME_INTERVAL_MINUTES,
                    )
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics {
                        contentDescription = "過去 ${OBSERVATION_HISTORY_MINUTES} 分鐘至現在的觀測時間軸"
                        stateDescription = timeLabel
                    },
            )
        }
        if (state.legendExpanded) {
            WeatherLegend(
                unit = state.activeGrid?.unit ?: WeatherUnit.MILLIMETERS_PER_HOUR,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun TimelinePlayButton(
    isPlaying: Boolean,
    isPending: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val pillColor by animateColorAsState(
        targetValue = if (isPlaying) colors.primaryContainer else colors.surfaceVariant.copy(alpha = .75f),
        label = "timeline-play-pill",
    )
    Box(
        modifier = modifier
            .size(48.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics {
                contentDescription = if (isPlaying) "暫停" else "播放"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .padding(top = TIMELINE_TOUCH_OVERHANG)
                .size(28.dp)
                .clip(CircleShape)
                .background(pillColor)
                .indication(interactionSource, ripple(color = colors.primary)),
            contentAlignment = Alignment.Center,
        ) {
            if (isPending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.8.dp,
                    color = colors.primary,
                )
            } else {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = colors.primary,
                )
            }
        }
    }
}

internal fun snapTimelineValue(
    rawValue: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    stepCount: Int,
): Float {
    val clamped = rawValue.coerceIn(valueRange.start, valueRange.endInclusive)
    if (stepCount <= 0) return clamped
    val span = valueRange.endInclusive - valueRange.start
    if (span <= 0f) return valueRange.start
    val stepIndex = (((clamped - valueRange.start) / span) * stepCount)
        .roundToInt()
        .coerceIn(0, stepCount)
    return valueRange.start + (span * stepIndex) / stepCount
}

internal fun timelineValueForX(
    x: Float,
    widthPx: Int,
    horizontalInsetPx: Float,
    valueRange: ClosedFloatingPointRange<Float>,
): Float {
    val trackWidth = (widthPx - 2f * horizontalInsetPx).coerceAtLeast(1f)
    val fraction = ((x - horizontalInsetPx) / trackWidth).coerceIn(0f, 1f)
    return valueRange.start + fraction * (valueRange.endInclusive - valueRange.start)
}

@Composable
internal fun TimelineScrubber(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    stepCount: Int,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    majorStepEvery: Int = 3,
    enabled: Boolean = true,
    visualTopInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val haptics = LocalHapticFeedback.current
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    var dragging by remember { mutableStateOf(false) }
    val activeScale by animateFloatAsState(
        targetValue = if (dragging) 1.24f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "scrubber-thumb-scale",
    )
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val inactiveTrackColor = colors.onSurfaceVariant.copy(alpha = if (dark) .26f else .20f)
    val activeTrackColor = colors.primary.copy(alpha = if (dark) .78f else .70f)
    val inactiveTickColor = colors.onSurfaceVariant.copy(alpha = if (dark) .46f else .38f)
    val activeTickColor = colors.primary
    val surfaceCutoutColor = colors.surface
    val thumbColor = if (enabled) colors.primary else colors.onSurfaceVariant.copy(alpha = .45f)

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = value.coerceIn(valueRange.start, valueRange.endInclusive),
                    range = valueRange,
                    steps = (stepCount - 1).coerceAtLeast(0),
                )
                if (enabled) {
                    setProgress { target ->
                        currentOnValueChange(snapTimelineValue(target, valueRange, stepCount))
                        true
                    }
                }
            }
            .pointerInput(enabled, valueRange, stepCount) {
                if (!enabled) return@pointerInput
                val insetPx = TIMELINE_TRACK_HORIZONTAL_INSET.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    dragging = true
                    val initial = snapTimelineValue(
                        rawValue = timelineValueForX(down.position.x, size.width, insetPx, valueRange),
                        valueRange = valueRange,
                        stepCount = stepCount,
                    )
                    var lastSnapped = initial
                    currentOnValueChange(initial)
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: event.changes.firstOrNull()
                            if (change == null || !change.pressed) break
                            change.consume()
                            val next = snapTimelineValue(
                                rawValue = timelineValueForX(change.position.x, size.width, insetPx, valueRange),
                                valueRange = valueRange,
                                stepCount = stepCount,
                            )
                            if (abs(next - lastSnapped) > 1e-4f) {
                                lastSnapped = next
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                                currentOnValueChange(next)
                            }
                        }
                    } finally {
                        dragging = false
                    }
                }
            },
    ) {
        val insetPx = TIMELINE_TRACK_HORIZONTAL_INSET.toPx()
        val startX = insetPx
        val endX = (size.width - insetPx).coerceAtLeast(startX + 1f)
        val trackWidth = endX - startX
        val topInsetPx = visualTopInset.toPx().coerceIn(0f, size.height)
        val centerY = topInsetPx + (size.height - topInsetPx) / 2f
        val thumbX = startX + fraction * trackWidth
        val trackStroke = 3.dp.toPx()

        // Base track
        drawLine(
            color = inactiveTrackColor,
            start = Offset(startX, centerY),
            end = Offset(endX, centerY),
            strokeWidth = trackStroke,
            cap = StrokeCap.Round,
        )
        // Active progress fill
        if (enabled && thumbX > startX + 0.5f) {
            drawLine(
                color = activeTrackColor,
                start = Offset(startX, centerY),
                end = Offset(thumbX, centerY),
                strokeWidth = trackStroke,
                cap = StrokeCap.Round,
            )
        }

        // Frame step dots (no vertical dividing lines)
        if (stepCount > 0) {
            for (i in 0..stepCount) {
                val stepFraction = i.toFloat() / stepCount
                val tickX = startX + stepFraction * trackWidth
                val reached = enabled && stepFraction <= fraction + 0.001f
                val isMajor = majorStepEvery > 0 && (i % majorStepEvery == 0 || i == stepCount)
                val color = if (reached) activeTickColor else inactiveTickColor
                drawCircle(
                    color = color,
                    radius = if (isMajor) 2.dp.toPx() else 1.2.dp.toPx(),
                    center = Offset(tickX, centerY),
                )
            }
        }

        // Layered circular thumb (halo + surface cutout + primary core)
        val thumbCenter = Offset(thumbX, centerY)
        if (enabled) {
            drawCircle(
                color = thumbColor.copy(alpha = if (dragging) (if (dark) .32f else .24f) else (if (dark) .20f else .14f)),
                radius = 7.5.dp.toPx() * activeScale,
                center = thumbCenter,
            )
        }
        drawCircle(
            color = surfaceCutoutColor,
            radius = 5.dp.toPx() * activeScale,
            center = thumbCenter,
        )
        drawCircle(
            color = thumbColor,
            radius = 3.5.dp.toPx() * activeScale,
            center = thumbCenter,
        )
    }
}

@Composable
internal fun WeatherLegend(
    unit: WeatherUnit,
    modifier: Modifier = Modifier,
) {
    val renderTheme = if (MaterialTheme.colorScheme.background.luminance() < .35f) RenderTheme.DARK else RenderTheme.LIGHT
    val style = remember(unit, renderTheme) { weatherRenderStyle(unit, renderTheme) }
    val start = style.normalize(style.valueStops.first())
    val gradient = remember(style) {
        // The LUT entries below the first visible value are transparent.
        val firstColor = ceil(start * style.colorLut.lastIndex).toInt()
        Brush.horizontalGradient(style.colorLut.drop(firstColor).map { Color(it) })
    }
    val ticks = remember(style) {
        val end = style.normalize(style.valueStops.last())
        val cloudLabels = listOf("低亮", null, null, "雲頂", null, null, "高亮")
        style.valueStops.asList().mapIndexedNotNull { index, value ->
            val number = value.toString().removeSuffix(".0")
            val label = when {
                unit == WeatherUnit.LUMINANCE -> cloudLabels[index]
                unit == WeatherUnit.MILLIMETERS_TWELVE_HOURS && index == style.valueStops.lastIndex -> "$number+"
                else -> number
            }
            label?.let { (style.normalize(value) - start) / (end - start) to it }
        }
    }
    val unitLabel = when (unit) {
        WeatherUnit.DBZ -> "dBZ"
        WeatherUnit.MILLIMETERS_PER_HOUR -> "mm/h"
        WeatherUnit.MILLIMETERS_ONE_HOUR -> "mm/1h"
        WeatherUnit.MILLIMETERS_TWELVE_HOURS -> "mm/12h"
        WeatherUnit.LUMINANCE -> null
        WeatherUnit.AQI -> "AQI"
    }
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val outline = MaterialTheme.colorScheme.outline
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    Row(
        modifier = modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Layout(
            modifier = Modifier.weight(1f),
            content = {
                Column {
                    Box(
                        Modifier.fillMaxWidth().height(6.dp)
                            .background(gradient, CircleShape)
                            .border(0.5.dp, outline.copy(alpha = .45f), CircleShape),
                    )
                    Canvas(Modifier.fillMaxWidth().height(3.dp)) {
                        ticks.forEach { (fraction, _) ->
                            val x = (size.width - 1f).coerceAtLeast(0f) * fraction + .5f
                            drawLine(outline, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                        }
                    }
                }
                ticks.forEach { (_, label) ->
                    Text(label, color = labelColor, style = labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val labels = measurables.drop(1).map { it.measure(Constraints(maxWidth = width / 2)) }
            val startInset = labels.first().width / 2
            val endInset = (labels.last().width + 1) / 2
            val scale = measurables.first().measure(Constraints.fixedWidth(width - startInset - endInset))
            val labelTop = scale.height + 1.dp.roundToPx()
            val labelGap = 4.dp.roundToPx()
            layout(width, constraints.constrainHeight(labelTop + labels.maxOf { it.height })) {
                scale.place(startInset, 0)
                labels.first().place(0, labelTop)
                var previousEnd = labels.first().width
                val lastStart = width - labels.last().width
                // Keep the endpoints readable when larger text leaves less room between ticks.
                for (index in 1 until labels.lastIndex) {
                    val label = labels[index]
                    val x = startInset + (ticks[index].first * scale.width).roundToInt() - label.width / 2
                    if (x >= previousEnd + labelGap && x + label.width + labelGap <= lastStart) {
                        label.place(x, labelTop)
                        previousEnd = x + label.width
                    }
                }
                labels.last().place(lastStart, labelTop)
            }
        }
        unitLabel?.let { Text(it, color = labelColor, style = labelStyle, maxLines = 1) }
    }
}

private fun weatherRenderStyle(unit: WeatherUnit, theme: RenderTheme): WeatherRenderStyle = when (unit) {
    WeatherUnit.DBZ -> WeatherRenderStyle.radar(theme, 1f)
    WeatherUnit.MILLIMETERS_PER_HOUR -> WeatherRenderStyle.rain(theme, 1f)
    WeatherUnit.MILLIMETERS_ONE_HOUR -> WeatherRenderStyle.hourlyRain(theme, 1f)
    WeatherUnit.MILLIMETERS_TWELVE_HOURS -> WeatherRenderStyle.twelveHourRain(theme, 1f)
    WeatherUnit.LUMINANCE -> WeatherRenderStyle.cloud(theme, 1f)
    WeatherUnit.AQI -> WeatherRenderStyle.aqi(theme, 1f)
}
