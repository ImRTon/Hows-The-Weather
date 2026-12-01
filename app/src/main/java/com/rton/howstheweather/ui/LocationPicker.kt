package com.rton.howstheweather.ui

import android.content.res.Resources
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rton.howstheweather.R
import com.rton.howstheweather.domain.ForecastRegion
import com.rton.howstheweather.domain.GeoPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberRegionAtlas(): State<Result<Map<String, CountyBoundaries>>?> {
    val resources = LocalResources.current
    return produceState<Result<Map<String, CountyBoundaries>>?>(null, resources) {
        value = try {
            Result.success(withContext(Dispatchers.IO) {
                readRegionBoundaries(resources.openRawResource(R.raw.taiwan_region_boundaries))
            })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
}

@Composable
internal fun LocationPicker(
    atlas: State<Result<Map<String, CountyBoundaries>>?>,
    currentLocationName: String,
    onSelect: (ForecastRegion, GeoPoint) -> Unit,
    modifier: Modifier = Modifier,
    anchor: @Composable (Modifier) -> Unit,
) {
    val resources = LocalResources.current
    val regions by remember(resources) { lazy { resources.readForecastRegions() } }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var countyName by rememberSaveable { mutableStateOf<String?>(null) }
    var showList by rememberSaveable { mutableStateOf(false) }

    Box(modifier) {
        anchor(Modifier.clickable(role = Role.Button, onClickLabel = "切換地區") {
            countyName = null
            showList = false
            expanded = true
        })
    }
    if (expanded) {
        val backProgress = remember { Animatable(0f) }
        var backEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
        var gestureReturnedToOverview by remember { mutableStateOf(false) }
        var previewName by remember { mutableStateOf<String?>(null) }
        val county = countyName
        val currentCounty = regions.keys.firstOrNull(currentLocationName::startsWith)
        val currentDistrict = currentCounty?.let { currentLocationName.removePrefix(it) }
        val pick: (String) -> Unit = pick@{ name ->
            if (backProgress.value > 0f) return@pick
            if (county == null) {
                gestureReturnedToOverview = false
                countyName = name
            } else {
                regions[county]?.firstOrNull { (region) -> region.districtName == name }?.let { (region, point) ->
                    expanded = false
                    onSelect(region, point)
                }
            }
        }
        val atlasResult = atlas.value
        val atlasUnavailable = atlasResult?.isFailure == true
        val readyAtlas = atlasResult?.getOrNull()
        val listing = showList || atlasUnavailable
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false),
        ) {
            PredictiveBackHandler { progress ->
                var swiped = false
                try {
                    progress.collect { event ->
                        swiped = true
                        backEdge = event.swipeEdge
                        backProgress.snapTo(event.progress)
                    }
                    if (swiped) backProgress.animateTo(1f, tween(140, easing = FastOutSlowInEasing))
                    previewName = null
                    if (countyName == null) {
                        expanded = false
                    } else {
                        gestureReturnedToOverview = swiped && !listing
                        countyName = null
                        backProgress.snapTo(0f)
                    }
                } catch (_: CancellationException) {
                    backProgress.animateTo(0f, tween(180, easing = FastOutSlowInEasing))
                }
            }
            Surface(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
                    .graphicsLayer {
                        if (county == null) {
                            val reveal = backProgress.value
                            scaleX = 1f - .10f * reveal
                            scaleY = scaleX
                            translationX = (if (backEdge == BackEventCompat.EDGE_RIGHT) -14.dp else 14.dp).toPx() * reveal
                            alpha = 1f - .85f * reveal
                        }
                    },
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.heightIn(max = 608.dp).fillMaxHeight().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (county != null) {
                            IconButton(onClick = {
                                previewName = null
                                countyName = null
                            }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回台灣縣市")
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = if (county == null) 8.dp else 0.dp, top = 4.dp, bottom = 8.dp)) {
                            Text(
                                county ?: "選擇縣市",
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                previewName ?: if (county == null) "目前查詢 · $currentLocationName" else "選擇鄉鎮市區",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (previewName != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { expanded = false }) { Icon(Icons.Default.Close, "關閉地區選單") }
                    }
                    val contentModifier = Modifier.weight(1f).fillMaxWidth()
                    when {
                        listing -> key(county) {
                            RegionList(
                                names = if (county == null) regions.keys.toList() else regions.getValue(county).map { (region) -> region.districtName },
                                active = if (county == null) currentCounty else currentDistrict.takeIf { county == currentCounty },
                                hasNextStep = county == null,
                                onSelect = pick,
                                modifier = contentModifier.graphicsLayer {
                                    if (county != null) alpha = 1f - .85f * backProgress.value
                                },
                            )
                        }
                        readyAtlas != null -> RegionMap(
                            atlas = readyAtlas,
                            countyName = county,
                            currentCounty = currentCounty,
                            currentDistrict = currentDistrict,
                            backProgress = backProgress.asState(),
                            gestureReturnedToOverview = gestureReturnedToOverview,
                            onPreview = { previewName = it },
                            onSelect = pick,
                            modifier = contentModifier,
                        )
                        else -> Box(contentModifier, contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.semantics { contentDescription = "載入地圖" })
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(start = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (atlasUnavailable) {
                            Text(
                                "地圖暫時無法顯示",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (!atlasUnavailable) {
                            TextButton(onClick = {
                                previewName = null
                                showList = !showList
                            }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Icon(if (listing) Icons.Default.Map else Icons.AutoMirrored.Filled.List, contentDescription = null)
                                Text(if (listing) "地圖選取" else "列表選取", modifier = Modifier.padding(start = 6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RegionList(
    names: List<String>,
    active: String?,
    hasNextStep: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(names, key = { it }) { name ->
            ListItem(
                headlineContent = { Text(name) },
                trailingContent = {
                    if (name == active) Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary)
                    else if (hasNextStep) Icon(Icons.Default.ChevronRight, null)
                },
                modifier = Modifier.clickable(role = Role.Button) { onSelect(name) }
                    .semantics { selected = name == active },
            )
        }
    }
}

private fun Resources.readForecastRegions(): Map<String, List<Pair<ForecastRegion, GeoPoint>>> =
    openRawResource(R.raw.cwa_forecast_regions).bufferedReader().useLines { lines ->
        lines.filter { it.isNotBlank() && !it.startsWith('#') }.map { line ->
            val (county, district, latitude, longitude) = line.split('\t')
            ForecastRegion(county, district) to GeoPoint(latitude.toDouble(), longitude.toDouble())
        }.groupBy { (region) -> region.countyName }
    }
