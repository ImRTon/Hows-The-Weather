package com.rton.howstheweather.ui

import com.rton.howstheweather.diagnostics.StartupDiagnostics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.rton.howstheweather.BuildConfig
import com.rton.howstheweather.domain.GeoBounds
import com.rton.howstheweather.domain.GeoPoint
import com.rton.howstheweather.domain.TargetLocation
import com.rton.howstheweather.render.WeatherTileProvider

/** Base map SDK chosen at build time through `MAP_PROVIDER` in `.env` or local.properties. */
internal enum class MapProvider(val displayName: String) {
    GOOGLE("Google 地圖"),
    OSM("OpenStreetMap");

    companion object {
        fun fromConfig(value: String): MapProvider = when (value.trim().lowercase()) {
            "osm", "openstreetmap", "open_street_map" -> OSM
            else -> GOOGLE
        }
    }
}

internal val configuredMapProvider: MapProvider = MapProvider.fromConfig(BuildConfig.MAP_PROVIDER)

internal data class MapCameraPosition(val center: GeoPoint, val zoom: Float)

internal const val DEFAULT_CAMERA_ANIMATION_DURATION_MS = 650

internal data class MapCameraRequest(
    val point: GeoPoint,
    val zoom: Float,
    val animate: Boolean = true,
    val durationMs: Int = DEFAULT_CAMERA_ANIMATION_DURATION_MS,
)

/**
 * Provider-neutral camera. Google Maps binds a live reader so draw-phase consumers
 * such as the wind overlay see every camera frame; osmdroid pushes updates.
 */
@Stable
internal class WeatherMapCameraState(initial: MapCameraPosition) {
    private var stored by mutableStateOf(initial)
    private var live by mutableStateOf<(() -> MapCameraPosition)?>(null)

    val position: MapCameraPosition
        get() = live?.invoke() ?: stored

    internal fun bindLive(reader: () -> MapCameraPosition) {
        live = reader
    }

    internal fun unbindLive() {
        stored = position
        live = null
    }

    internal fun update(position: MapCameraPosition) {
        stored = position
    }
}

/** Handle for invalidating one weather tile overlay once it is attached to the map. */
@Stable
internal class WeatherTileLayerState {
    var isAttached by mutableStateOf(false)
        private set
    private var clearAction: (() -> Unit)? = null

    fun clearTileCache() {
        checkNotNull(clearAction) { "Weather tile layer is not attached to a map" }.invoke()
    }

    internal fun bind(clear: () -> Unit) {
        clearAction = clear
        isAttached = true
    }

    internal fun unbind() {
        clearAction = null
        isAttached = false
    }
}

internal data class WeatherTileLayer(
    val key: String,
    val provider: WeatherTileProvider,
    val transparency: Float,
    val fadeIn: Boolean,
    val state: WeatherTileLayerState? = null,
    val zIndex: Float = 2f,
    /** Invisible overlays stay attached but request no tiles from their provider. */
    val visible: Boolean = true,
)

internal data class WeatherGroundOverlay(
    val key: String,
    val bitmap: android.graphics.Bitmap,
    val bounds: GeoBounds,
    val transparency: Float = 0f,
    val zIndex: Float = 2f,
    val visible: Boolean = true,
)

@Composable
internal fun WeatherBaseMap(
    camera: WeatherMapCameraState,
    darkMap: Boolean,
    target: TargetLocation,
    cameraRequest: MapCameraRequest?,
    onCameraRequestHandled: () -> Unit,
    weatherLayers: List<WeatherTileLayer>,
    bottomContentPadding: Dp,
    onLongPress: (GeoPoint) -> Unit,
    onMapLoaded: () -> Unit,
    onCameraIdle: (MapCameraPosition) -> Unit,
    modifier: Modifier = Modifier,
    typhoon: TyphoonMapLayer? = null,
    airQualityStations: AirQualityStationLayer? = null,
    groundOverlays: List<WeatherGroundOverlay> = emptyList(),
    onTap: ((GeoPoint) -> Unit)? = null,
) {
    // Creating the base map is the most expensive step of startup: Google Maps
    // loads its SDK module on the main thread. Let the decision card draw first,
    // then warm up the SDK and create the map view in separate frames so no single
    // frame carries all of that work.
    val context = LocalContext.current
    var deferredCreation by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        StartupDiagnostics.event("map.creation.deferred provider=$configuredMapProvider")
        withFrameNanos { }
        if (configuredMapProvider == MapProvider.GOOGLE) {
            StartupDiagnostics.measure("map.sdk.initialize") { warmUpGoogleMaps(context.applicationContext) }
        }
        withFrameNanos { }
        StartupDiagnostics.event("map.creation.released")
        deferredCreation = false
    }
    if (deferredCreation) {
        Box(modifier.background(MaterialTheme.colorScheme.background))
        return
    }
    when (configuredMapProvider) {
        MapProvider.GOOGLE -> GoogleWeatherMap(
            camera = camera,
            darkMap = darkMap,
            target = target,
            cameraRequest = cameraRequest,
            onCameraRequestHandled = onCameraRequestHandled,
            weatherLayers = weatherLayers,
            bottomContentPadding = bottomContentPadding,
            onLongPress = onLongPress,
            onTap = onTap,
            onMapLoaded = onMapLoaded,
            onCameraIdle = onCameraIdle,
            typhoon = typhoon,
            airQualityStations = airQualityStations,
            groundOverlays = groundOverlays,
            modifier = modifier,
        )
        MapProvider.OSM -> OsmWeatherMap(
            camera = camera,
            darkMap = darkMap,
            target = target,
            cameraRequest = cameraRequest,
            onCameraRequestHandled = onCameraRequestHandled,
            weatherLayers = weatherLayers,
            bottomContentPadding = bottomContentPadding,
            onLongPress = onLongPress,
            onTap = onTap,
            onMapLoaded = onMapLoaded,
            onCameraIdle = onCameraIdle,
            typhoon = typhoon,
            airQualityStations = airQualityStations,
            groundOverlays = groundOverlays,
            modifier = modifier,
        )
    }
}
