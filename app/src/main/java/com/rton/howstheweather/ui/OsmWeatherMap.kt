package com.rton.howstheweather.ui

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rton.howstheweather.BuildConfig
import com.rton.howstheweather.domain.GeoPoint
import com.rton.howstheweather.domain.TargetLocation
import com.rton.howstheweather.render.WeatherTileProvider
import java.io.File
import java.io.InputStream
import kotlin.math.abs
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.MapTileProviderArray
import org.osmdroid.tileprovider.MapTileProviderBase
import org.osmdroid.tileprovider.modules.MapTileModuleProviderBase
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.TilesOverlay
import org.osmdroid.util.GeoPoint as OsmGeoPoint

@OptIn(FlowPreview::class)
@Composable
internal fun OsmWeatherMap(
    camera: WeatherMapCameraState,
    darkMap: Boolean,
    target: TargetLocation,
    cameraRequest: MapCameraRequest?,
    onCameraRequestHandled: () -> Unit,
    weatherLayers: List<WeatherTileLayer>,
    bottomContentPadding: Dp,
    onLongPress: (GeoPoint) -> Unit,
    onTap: ((GeoPoint) -> Unit)?,
    onMapLoaded: () -> Unit,
    onCameraIdle: (MapCameraPosition) -> Unit,
    typhoon: TyphoonMapLayer?,
    airQualityStations: AirQualityStationLayer? = null,
    groundOverlays: List<WeatherGroundOverlay> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnMapLoaded by rememberUpdatedState(onMapLoaded)
    val currentOnCameraIdle by rememberUpdatedState(onCameraIdle)
    val loadingColor = MaterialTheme.colorScheme.background.toArgb()

    val resources = LocalResources.current
    val lightSource = remember { TemplateTileSource("osm-light", BuildConfig.OSM_TILE_URL_LIGHT, resources) }
    val darkSource = remember { TemplateTileSource("osm-dark", BuildConfig.OSM_TILE_URL_DARK, resources) }
    val mapView = remember {
        configureOsmdroid(context)
        MapView(context).apply {
            setBackgroundColor(loadingColor)
            setTileSource(if (darkMap) darkSource else lightSource)
            overlayManager.tilesOverlay.apply {
                loadingBackgroundColor = loadingColor
                loadingLineColor = loadingColor
            }
            // Matches the Google Maps convention of a 256 dp world at zoom 0,
            // so zoom thresholds and the wind overlay stay provider-neutral.
            isTilesScaledToDpi = true
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isVerticalMapRepetitionEnabled = false
            setScrollableAreaLimitLatitude(
                MapView.getTileSystem().maxLatitude,
                MapView.getTileSystem().minLatitude,
                0,
            )
            setMinZoomLevel(OSM_MIN_ZOOM)
            setMaxZoomLevel(OSM_MAX_ZOOM)
            val initial = camera.position
            controller.setZoom(initial.zoom.toDouble())
            controller.setCenter(OsmGeoPoint(initial.center.latitude, initial.center.longitude))
        }
    }
    val marker = remember {
        Marker(mapView).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM) }
    }
    val weatherOverlays = remember { OsmWeatherOverlays(context, mapView) }
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val typhoonOverlay = remember(density) { OsmTyphoonOverlay(density, textMeasurer) }
    val groundBitmapOverlay = remember { OsmGroundBitmapOverlay() }
    val aqiStationsOverlay = remember(density, mapView) { OsmAirQualityStationsOverlay(density, textMeasurer, mapView) }
    val typhoonGeometries = remember(typhoon?.cyclones) {
        typhoon?.cyclones?.map(::cycloneGeometry).orEmpty()
    }
    val typhoonDarkMap = typhoon?.darkMap ?: darkMap
    val typhoonPalette = remember(typhoonDarkMap) { typhoonPalette(typhoonDarkMap) }
    val typhoonStyles = remember(typhoonPalette) { typhoonLabelStyles(typhoonPalette) }
    if (typhoonGeometries.isNotEmpty()) {
        LaunchedEffect(typhoonOverlay) {
            runTyphoonAnimation { seconds ->
                typhoonOverlay.seconds = seconds
                mapView.invalidate()
            }
        }
    }

    DisposableEffect(mapView) {
        val eventsOverlay = MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(point: OsmGeoPoint): Boolean {
                val select = currentOnTap ?: return false
                select(GeoPoint(point.latitude, point.longitude))
                return true
            }
            override fun longPressHelper(point: OsmGeoPoint): Boolean {
                currentOnLongPress(GeoPoint(point.latitude, point.longitude))
                return true
            }
        })
        mapView.overlays.add(0, eventsOverlay)
        mapView.overlays.add(marker)
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                camera.update(mapView.cameraPosition())
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                camera.update(mapView.cameraPosition())
                return false
            }
        }
        mapView.addMapListener(listener)
        var loaded = false
        val loadedHandler = Handler(Looper.getMainLooper()) { message ->
            if (!loaded && message.what == MapTileProviderBase.MAPTILE_SUCCESS_ID) {
                loaded = true
                currentOnMapLoaded()
            }
            false
        }
        mapView.tileProvider.tileRequestCompleteHandlers.add(loadedHandler)
        onDispose {
            mapView.tileProvider.tileRequestCompleteHandlers.remove(loadedHandler)
            mapView.removeMapListener(listener)
            weatherOverlays.detachAll()
            mapView.onDetach()
        }
    }
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        // A newly added observer receives ON_RESUME immediately when already resumed.
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(camera) {
        snapshotFlow { camera.position }
            .drop(1)
            .debounce(OSM_CAMERA_IDLE_MILLIS)
            .collect { currentOnCameraIdle(it) }
    }
    LaunchedEffect(cameraRequest) {
        val request = cameraRequest ?: return@LaunchedEffect
        if (!request.animate) {
            mapView.controller.setZoom(request.zoom.toDouble())
            mapView.controller.setCenter(OsmGeoPoint(request.point.latitude, request.point.longitude))
        } else {
            mapView.controller.animateTo(
                OsmGeoPoint(request.point.latitude, request.point.longitude),
                request.zoom.toDouble(),
                request.durationMs.toLong(),
            )
        }
        onCameraRequestHandled()
    }
    SideEffect {
        val source = if (darkMap) darkSource else lightSource
        if (mapView.tileProvider.tileSource !== source) mapView.setTileSource(source)
        mapView.setBackgroundColor(loadingColor)
        mapView.overlayManager.tilesOverlay.apply {
            if (loadingBackgroundColor != loadingColor) {
                loadingBackgroundColor = loadingColor
                loadingLineColor = loadingColor
            }
        }
        val markerPosition = OsmGeoPoint(target.coordinate.latitude, target.coordinate.longitude)
        if (marker.position != markerPosition || marker.title != target.displayName) {
            marker.position = markerPosition
            marker.title = target.displayName
            mapView.invalidate()
        }
        weatherOverlays.sync(weatherLayers, insertBefore = marker)
        if (groundBitmapOverlay.update(groundOverlays)) mapView.invalidate()
        syncOverlayBeforeMarker(
            mapView = mapView,
            overlay = groundBitmapOverlay,
            attached = groundOverlays.isNotEmpty(),
            insertBefore = marker,
        )
        if (typhoonOverlay.update(typhoonGeometries, typhoonPalette, typhoonStyles)) mapView.invalidate()
        syncTyphoonOverlay(mapView, typhoonOverlay, attached = typhoonGeometries.isNotEmpty(), insertBefore = marker)
        if (aqiStationsOverlay.update(airQualityStations)) mapView.invalidate()
        syncOverlayBeforeMarker(
            mapView = mapView,
            overlay = aqiStationsOverlay,
            attached = airQualityStations != null && airQualityStations.stations.isNotEmpty(),
            insertBefore = marker,
        )
    }

    Box(modifier) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        Text(
            BuildConfig.OSM_TILE_ATTRIBUTION,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = bottomContentPadding + 4.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = .8f), RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun MapView.cameraPosition(): MapCameraPosition {
    val center = mapCenter
    return MapCameraPosition(GeoPoint(center.latitude, center.longitude), zoomLevelDouble.toFloat())
}

/**
 * Draws the typhoon layer inside osmdroid's own draw pass with that frame's
 * projection, so it moves exactly with the base map during gestures.
 */
private class OsmTyphoonOverlay(
    private val density: Density,
    private val textMeasurer: TextMeasurer,
) : Overlay() {
    private var geometries: List<CycloneGeometry> = emptyList()
    private var palette: TyphoonPalette? = null
    private var styles: TyphoonLabelStyles? = null
    private val drawScope = CanvasDrawScope()
    private val pixel = android.graphics.Point()
    var seconds = 0f

    /** Returns true when the next frame must redraw. */
    fun update(geometries: List<CycloneGeometry>, palette: TyphoonPalette, styles: TyphoonLabelStyles): Boolean {
        if (geometries === this.geometries && palette == this.palette && styles === this.styles) return false
        this.geometries = geometries
        this.palette = palette
        this.styles = styles
        return true
    }

    override fun draw(canvas: android.graphics.Canvas, projection: Projection) {
        val palette = palette ?: return
        val styles = styles ?: return
        if (geometries.isEmpty()) return
        val project = { point: GeoPoint ->
            projection.toPixels(OsmGeoPoint(point.latitude, point.longitude), pixel)
            Offset(pixel.x.toFloat(), pixel.y.toFloat())
        }
        drawScope.draw(
            density,
            LayoutDirection.Ltr,
            Canvas(canvas),
            Size(canvas.width.toFloat(), canvas.height.toFloat()),
        ) {
            geometries.forEach { geometry ->
                drawTyphoon(geometry, geometry.project(project), palette, styles, textMeasurer, seconds)
            }
        }
    }
}

/**
 * Draws a single Web Mercator-aligned [Bitmap] directly inside osmdroid's draw pass so
 * zooming and panning scale smoothly on the GPU without re-rendering tiles.
 */
private class OsmGroundBitmapOverlay : Overlay() {
    private var overlays: List<WeatherGroundOverlay> = emptyList()
    private val nwPixel = android.graphics.Point()
    private val sePixel = android.graphics.Point()
    private val dstRect = android.graphics.RectF()
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

    fun update(overlays: List<WeatherGroundOverlay>): Boolean {
        if (this.overlays == overlays) return false
        this.overlays = overlays
        return true
    }

    override fun draw(canvas: android.graphics.Canvas, projection: Projection) {
        if (overlays.isEmpty()) return
        overlays.forEach { current ->
            if (!current.visible || current.transparency >= 0.999f) return@forEach
            val bounds = current.bounds
            projection.toPixels(OsmGeoPoint(bounds.north, bounds.west), nwPixel)
            projection.toPixels(OsmGeoPoint(bounds.south, bounds.east), sePixel)
            dstRect.set(
                nwPixel.x.toFloat(),
                nwPixel.y.toFloat(),
                sePixel.x.toFloat(),
                sePixel.y.toFloat(),
            )
            paint.alpha = ((1f - current.transparency.coerceIn(0f, 1f)) * 255f).toInt().coerceIn(0, 255)
            canvas.drawBitmap(current.bitmap, null, dstRect, paint)
        }
    }
}

/**
 * Draws tappable, zoom-clustered MOENV AQI station pills inside osmdroid's own draw pass
 * with smooth glide animation when clusters merge or split on zoom.
 */
private class OsmAirQualityStationsOverlay(
    private val density: Density,
    private val textMeasurer: TextMeasurer,
    private val mapView: MapView,
) : Overlay() {
    private var layer: AirQualityStationLayer? = null
    private var cachedZoom = Float.NaN
    private var cachedClusters: List<AirQualityStationCluster> = emptyList()
    private var clusterOrigins: Map<String, GeoPoint> = emptyMap()
    private val lastStationPos = mutableMapOf<String, GeoPoint>()
    private var animStartMillis = 0L
    private val drawScope = CanvasDrawScope()
    private val pixel = android.graphics.Point()

    fun update(layer: AirQualityStationLayer?): Boolean {
        if (this.layer == layer) return false
        this.layer = layer
        this.cachedZoom = Float.NaN
        return true
    }

    private fun clustersFor(current: AirQualityStationLayer, zoomLevel: Double): List<AirQualityStationCluster> {
        val quantized = (zoomLevel * 2.0).toInt() / 2f
        if (quantized != cachedZoom) {
            cachedZoom = quantized
            val next = clusterAqiStations(
                stations = current.stations,
                zoom = quantized,
                selectedStationName = current.selectedStationName,
            )
            val origins = mutableMapOf<String, GeoPoint>()
            var anyMoved = false
            next.forEach { cluster ->
                val prevCoords = cluster.stations.mapNotNull { lastStationPos[it.stationName] }
                val origin = if (prevCoords.isEmpty()) {
                    cluster.center
                } else {
                    GeoPoint(
                        prevCoords.map(GeoPoint::latitude).average(),
                        prevCoords.map(GeoPoint::longitude).average(),
                    )
                }
                if (origin != cluster.center) anyMoved = true
                origins[cluster.key] = origin
            }
            next.forEach { cluster ->
                cluster.stations.forEach { station ->
                    lastStationPos[station.stationName] = cluster.center
                }
            }
            clusterOrigins = origins
            cachedClusters = next
            animStartMillis = if (anyMoved) android.os.SystemClock.uptimeMillis() else 0L
        }
        return cachedClusters
    }

    override fun draw(canvas: android.graphics.Canvas, projection: Projection) {
        val current = layer ?: return
        if (current.stations.isEmpty()) return
        val clusters = clustersFor(current, projection.zoomLevel)
        val rawT = if (animStartMillis == 0L) {
            1f
        } else {
            ((android.os.SystemClock.uptimeMillis() - animStartMillis) / 240f).coerceIn(0f, 1f)
        }
        // Smooth ease-out cubic
        val easedT = 1f - (1f - rawT) * (1f - rawT) * (1f - rawT)
        if (rawT < 1f) mapView.postInvalidateOnAnimation()

        drawScope.draw(
            density,
            LayoutDirection.Ltr,
            Canvas(canvas),
            Size(canvas.width.toFloat(), canvas.height.toFloat()),
        ) {
            var selectedCluster: AirQualityStationCluster? = null
            clusters.forEach { cluster ->
                val isSelected = cluster.stations.size == 1 && cluster.containsSelected
                if (isSelected) {
                    selectedCluster = cluster
                } else {
                    val origin = clusterOrigins[cluster.key] ?: cluster.center
                    val lat = origin.latitude + (cluster.center.latitude - origin.latitude) * easedT
                    val lon = origin.longitude + (cluster.center.longitude - origin.longitude) * easedT
                    projection.toPixels(OsmGeoPoint(lat, lon), pixel)
                    drawAqiStationPill(
                        center = Offset(pixel.x.toFloat(), pixel.y.toFloat()),
                        aqi = cluster.representativeAqi,
                        clusterCount = cluster.stations.size,
                        selected = false,
                        darkMap = current.darkMap,
                        textMeasurer = textMeasurer,
                    )
                }
            }
            selectedCluster?.let { cluster ->
                val origin = clusterOrigins[cluster.key] ?: cluster.center
                val lat = origin.latitude + (cluster.center.latitude - origin.latitude) * easedT
                val lon = origin.longitude + (cluster.center.longitude - origin.longitude) * easedT
                projection.toPixels(OsmGeoPoint(lat, lon), pixel)
                drawAqiStationPill(
                    center = Offset(pixel.x.toFloat(), pixel.y.toFloat()),
                    aqi = cluster.representativeAqi,
                    clusterCount = 1,
                    selected = true,
                    darkMap = current.darkMap,
                    textMeasurer = textMeasurer,
                )
            }
        }
    }

    override fun onSingleTapConfirmed(e: android.view.MotionEvent, mapView: MapView): Boolean {
        val current = layer ?: return false
        if (current.stations.isEmpty()) return false
        val projection = mapView.projection
        val clusters = clustersFor(current, mapView.zoomLevelDouble)
        val hitRadiusPx = 24f * density.density
        val hitRadiusSq = hitRadiusPx * hitRadiusPx
        var nearest: AirQualityStationCluster? = null
        var bestDistSq = Float.MAX_VALUE
        clusters.forEach { cluster ->
            projection.toPixels(
                OsmGeoPoint(cluster.center.latitude, cluster.center.longitude),
                pixel,
            )
            val dx = e.x - pixel.x
            val dy = e.y - pixel.y
            val distSq = dx * dx + dy * dy
            if (distSq <= hitRadiusSq && distSq < bestDistSq) {
                bestDistSq = distSq
                nearest = cluster
            }
        }
        val tapped = nearest ?: return false
        if (tapped.stations.size == 1) {
            current.onSelectStation(tapped.stations.first())
        } else {
            val nextZoom = (mapView.zoomLevelDouble.toFloat() + 1.8f).coerceAtMost(13.5f)
            current.onSelectCluster(tapped.center, nextZoom)
        }
        return true
    }
}

/** Keeps the typhoon overlay directly below the target marker and above weather tiles. */
private fun syncTyphoonOverlay(mapView: MapView, overlay: OsmTyphoonOverlay, attached: Boolean, insertBefore: Marker) =
    syncOverlayBeforeMarker(mapView, overlay, attached, insertBefore)

private fun syncOverlayBeforeMarker(mapView: MapView, overlay: Overlay, attached: Boolean, insertBefore: Marker) {
    val overlays = mapView.overlays
    val index = overlays.indexOf(overlay)
    if (!attached) {
        if (index >= 0) {
            overlays.removeAt(index)
            mapView.invalidate()
        }
        return
    }
    val markerIndex = overlays.indexOf(insertBefore)
    if (index >= 0 && index == markerIndex - 1) return
    if (index >= 0) overlays.removeAt(index)
    overlays.add(overlays.indexOf(insertBefore).takeIf { it >= 0 } ?: overlays.size, overlay)
    mapView.invalidate()
}

private fun configureOsmdroid(context: Context) {
    Configuration.getInstance().apply {
        // Tile servers such as OSM and CARTO require an identifying User-Agent.
        userAgentValue = BuildConfig.APPLICATION_ID
        osmdroidBasePath = File(context.filesDir, "osmdroid")
        osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
    }
}

/** Keeps one osmdroid [TilesOverlay] per [WeatherTileLayer], mirroring Compose TileOverlay slots. */
private class OsmWeatherOverlays(private val context: Context, private val mapView: MapView) {
    private val overlays = LinkedHashMap<String, OsmWeatherOverlay>()

    fun sync(layers: List<WeatherTileLayer>, insertBefore: Marker) {
        var orderChanged = false
        val wanted = layers.associateBy { it.key }
        overlays.keys.filter { it !in wanted }.forEach { key ->
            overlays.remove(key)?.detach()
            orderChanged = true
        }
        layers.forEach { layer ->
            val existing = overlays[layer.key]
            val overlay = if (existing == null || existing.provider !== layer.provider) {
                existing?.detach()
                OsmWeatherOverlay(context, mapView, layer.provider).also {
                    overlays[layer.key] = it
                    orderChanged = true
                }
            } else existing
            overlay.bindState(layer.state)
            overlay.setAlpha(1f - layer.transparency)
            overlay.setVisible(layer.visible)
        }
        if (orderChanged) {
            val all = mapView.overlays
            all.removeAll { overlay -> overlay is TilesOverlay && overlay !== mapView.overlayManager.tilesOverlay }
            val ordered = layers.sortedBy { it.zIndex }.mapNotNull { overlays[it.key]?.overlay }
            val index = all.indexOf(insertBefore).takeIf { it >= 0 } ?: all.size
            all.addAll(index, ordered)
            mapView.invalidate()
        }
    }

    fun detachAll() {
        mapView.overlays.removeAll(overlays.values.map { it.overlay }.toSet())
        overlays.values.forEach { it.detach() }
        overlays.clear()
    }
}

private class OsmWeatherOverlay(context: Context, private val mapView: MapView, val provider: WeatherTileProvider) {
    private val tileProvider = MapTileProviderArray(
        XYTileSource("weather", 0, OSM_MAX_ZOOM.toInt(), WeatherTileProvider.TILE_SIZE, ".png", arrayOf("")),
        null,
        arrayOf(WeatherTileModule(provider, context.resources)),
    ).apply { tileRequestCompleteHandlers.add(mapView.tileRequestCompleteHandler) }
    val overlay = TilesOverlay(tileProvider, context, true, false).apply {
        loadingBackgroundColor = android.graphics.Color.TRANSPARENT
        loadingLineColor = android.graphics.Color.TRANSPARENT
    }
    private var boundState: WeatherTileLayerState? = null
    private var alpha = -1f

    fun bindState(state: WeatherTileLayerState?) {
        if (state === boundState) return
        boundState?.unbind()
        boundState = state
        state?.bind(::clearTileCache)
    }

    fun setAlpha(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        if (abs(clamped - alpha) < .002f) return
        alpha = clamped
        overlay.setColorFilter(
            ColorMatrixColorFilter(ColorMatrix().apply { setScale(1f, 1f, 1f, clamped) }),
        )
        mapView.invalidate()
    }

    fun setVisible(value: Boolean) {
        if (overlay.isEnabled == value) return
        overlay.isEnabled = value
        mapView.invalidate()
    }

    private fun clearTileCache() {
        tileProvider.clearTileCache()
        mapView.invalidate()
    }

    fun detach() {
        boundState?.unbind()
        boundState = null
        overlay.onDetach(mapView)
    }
}

/** Serves [WeatherTileProvider] PNGs to osmdroid on its background loader threads. */
private class WeatherTileModule(
    private val provider: WeatherTileProvider,
    private val resources: Resources,
) : MapTileModuleProviderBase(WEATHER_TILE_THREADS, WEATHER_TILE_PENDING_QUEUE) {
    override fun getName(): String = "Weather tiles"
    override fun getThreadGroupName(): String = "weather-tiles"
    override fun getTileLoader(): TileLoader = Loader()
    override fun getUsesDataConnection(): Boolean = false
    override fun getMinimumZoomLevel(): Int = 0
    override fun getMaximumZoomLevel(): Int = OSM_MAX_ZOOM.toInt()
    override fun setTileSource(tileSource: ITileSource?) = Unit

    private inner class Loader : TileLoader() {
        override fun loadTile(index: Long): Drawable {
            val bytes = provider.tilePng(
                MapTileIndex.getX(index),
                MapTileIndex.getY(index),
                MapTileIndex.getZoom(index),
            ) ?: return emptyTile
            // A cached empty drawable keeps osmdroid from re-requesting dry tiles every frame.
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return emptyTile
            return BitmapDrawable(resources, bitmap)
        }
    }

    private val emptyTile: Drawable by lazy {
        BitmapDrawable(resources, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
    }
}

/** Raster tile source from a `{z}/{x}/{y}` URL template configured at build time. */
private class TemplateTileSource(
    name: String,
    private val template: String,
    private val resources: Resources,
) : OnlineTileSourceBase(
    "$name-${template.hashCode().toUInt().toString(16)}",
    0,
    OSM_MAX_ZOOM.toInt(),
    256,
    ".png",
    arrayOf(template),
) {
    override fun getTileURLString(index: Long): String = expandTileUrlTemplate(
        template,
        MapTileIndex.getZoom(index),
        MapTileIndex.getX(index),
        MapTileIndex.getY(index),
    )

    // High-DPI (@2x) tiles are larger than the 256 px pooled bitmaps osmdroid
    // would otherwise try to reuse, so decode them without a reusable bitmap.
    override fun getDrawable(stream: InputStream): Drawable? =
        BitmapFactory.decodeStream(stream)?.let { BitmapDrawable(resources, it) }

    override fun getDrawable(filePath: String): Drawable? =
        BitmapFactory.decodeFile(filePath)?.let { BitmapDrawable(resources, it) }
}

internal fun expandTileUrlTemplate(template: String, zoom: Int, x: Int, y: Int): String {
    val subdomain = TILE_SUBDOMAINS[Math.floorMod(x + y, TILE_SUBDOMAINS.length)]
    return template
        .replace("{z}", zoom.toString())
        .replace("{x}", x.toString())
        .replace("{y}", y.toString())
        .replace("{s}", subdomain.toString())
        .replace("{r}", "@2x")
}

private const val TILE_SUBDOMAINS = "abcd"
private const val OSM_MIN_ZOOM = 3.0
private const val OSM_MAX_ZOOM = 20.0
private const val OSM_CAMERA_IDLE_MILLIS = 300L
private const val WEATHER_TILE_THREADS = 3
private const val WEATHER_TILE_PENDING_QUEUE = 64
