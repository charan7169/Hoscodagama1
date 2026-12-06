package com.hoscodagama.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hoscodagama.BuildConfig
import com.hoscodagama.ui.theme.CitizenAmethyst
import com.hoscodagama.ui.theme.ClinicalCyan
import com.hoscodagama.ui.theme.ClinicalTeal
import com.hoscodagama.ui.theme.GridBorderStructural
import com.hoscodagama.ui.theme.GridOnSurface
import com.hoscodagama.ui.theme.GridOnSurfaceMuted
import com.hoscodagama.ui.theme.GridPrimaryContainer
import com.hoscodagama.ui.theme.GridSurfaceContainer
import com.hoscodagama.ui.theme.GridSurfaceLow
import com.hoscodagama.ui.theme.ParamedicAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

data class MapTilerPin(
    val id: String,
    val title: String,
    val latitude: Double,
    val longitude: Double,
    val color: Color,
    val isNavigationPointer: Boolean = false,
    val bearingDegrees: Float = 0f
)

data class MapTilerRoute(
    val points: List<Pair<Double, Double>>,
    val color: Color = ClinicalTeal,
    val dashed: Boolean = false
)

private object MapTilerTileStore {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    val cache = LruCache<String, ImageBitmap>(96)
}

@Composable
fun MapTilerMapView(
    centerLat: Double,
    centerLng: Double,
    pins: List<MapTilerPin>,
    routes: List<MapTilerRoute> = emptyList(),
    initialZoom: Int = 14,
    followPinId: String? = null,
    onRecenter: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val apiKey = BuildConfig.MAPTILER_API_KEY
    val hasValidKey = apiKey.isNotBlank() && apiKey != "YOUR_MAPTILER_API_KEY"

    var viewCenterLat by remember { mutableDoubleStateOf(centerLat) }
    var viewCenterLng by remember { mutableDoubleStateOf(centerLng) }
    var zoom by remember { mutableIntStateOf(initialZoom.coerceIn(3, 18)) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var tileAuthError by remember { mutableStateOf<String?>(null) }
    var tileGeneration by remember { mutableIntStateOf(0) }
    var isFollowingTarget by remember(followPinId) { mutableStateOf(followPinId != null) }

    val followedPin = remember(pins, followPinId) {
        if (followPinId != null) pins.firstOrNull { it.id == followPinId } else null
    }

    LaunchedEffect(centerLat, centerLng, followedPin?.latitude, followedPin?.longitude, isFollowingTarget) {
        if (isFollowingTarget && followedPin != null) {
            viewCenterLat = followedPin.latitude
            viewCenterLng = followedPin.longitude
        } else if (followPinId == null) {
            viewCenterLat = centerLat
            viewCenterLng = centerLng
        }
    }

    // Smooth Google Maps-style pulsing halo & continuous bearing animation for navigation pointer
    val pulseTransition = rememberInfiniteTransition(label = "nav_pointer_pulse")
    val pulseFraction by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_fraction"
    )

    val primaryNavPin = remember(pins) { pins.firstOrNull { it.isNavigationPointer } }
    var unwrappedBearingTarget by remember { mutableFloatStateOf(primaryNavPin?.bearingDegrees ?: 0f) }
    LaunchedEffect(primaryNavPin?.bearingDegrees) {
        val raw = primaryNavPin?.bearingDegrees ?: return@LaunchedEffect
        val delta = ((raw - unwrappedBearingTarget + 540f) % 360f) - 180f
        unwrappedBearingTarget += delta
    }
    val animatedBearing by animateFloatAsState(
        targetValue = unwrappedBearingTarget,
        animationSpec = spring(stiffness = 280f, dampingRatio = 0.85f),
        label = "nav_bearing"
    )

    val tilePx = 512
    val maxTileIndex = (1 shl zoom) - 1

    val centerWorld = remember(viewCenterLat, viewCenterLng, zoom) {
        latLngToWorldPx(viewCenterLat, viewCenterLng, zoom, tilePx)
    }

    val visibleTiles = remember(centerWorld, viewportSize, zoom) {
        if (viewportSize.width <= 0 || viewportSize.height <= 0) {
            emptyList()
        } else {
            val leftWorld = centerWorld.first - viewportSize.width / 2.0
            val topWorld = centerWorld.second - viewportSize.height / 2.0
            val rightWorld = centerWorld.first + viewportSize.width / 2.0
            val bottomWorld = centerWorld.second + viewportSize.height / 2.0

            val startTileX = floor(leftWorld / tilePx).toInt().coerceIn(0, maxTileIndex)
            val endTileX = floor(rightWorld / tilePx).toInt().coerceIn(0, maxTileIndex)
            val startTileY = floor(topWorld / tilePx).toInt().coerceIn(0, maxTileIndex)
            val endTileY = floor(bottomWorld / tilePx).toInt().coerceIn(0, maxTileIndex)

            buildList {
                for (tx in startTileX..endTileX) {
                    for (ty in startTileY..endTileY) {
                        add(Triple(zoom, tx, ty))
                    }
                }
            }
        }
    }

    LaunchedEffect(visibleTiles, hasValidKey) {
        if (!hasValidKey || visibleTiles.isEmpty()) return@LaunchedEffect
        val missing = visibleTiles.filter { (z, x, y) ->
            MapTilerTileStore.cache.get("hybrid-v4-en/$z/$x/$y") == null
        }
        if (missing.isEmpty()) return@LaunchedEffect

        var authErrorDetected: String? = null
        coroutineScope {
            missing.map { (z, x, y) ->
                async(Dispatchers.IO) {
                    val key = "hybrid-v4-en/$z/$x/$y"
                    val url = "https://api.maptiler.com/maps/hybrid-v4/256/$z/$x/$y.jpg?key=$apiKey&language=en"
                    try {
                        val req = Request.Builder().url(url).build()
                        MapTilerTileStore.client.newCall(req).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val bytes = resp.body?.bytes()
                                if (bytes != null) {
                                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    if (bmp != null) {
                                        MapTilerTileStore.cache.put(key, bmp.asImageBitmap())
                                    }
                                }
                            } else if (resp.code == 401 || resp.code == 403) {
                                authErrorDetected = "MapTiler API key unauthorized (HTTP ${resp.code}). Verify key in AI Studio Secrets."
                            }
                        }
                    } catch (_: Exception) {
                        // Network offline or transient timeout: preserve vector grid fallback
                    }
                }
            }.awaitAll()
        }
        tileAuthError = authErrorDetected
        tileGeneration += 1
    }

    Box(
        modifier = modifier
            .background(Color(0xFF030E20))
            .clipToBounds()
            .onSizeChanged { viewportSize = it }
            .pointerInput(zoom, tilePx) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    isFollowingTarget = false
                    val currentWorld = latLngToWorldPx(viewCenterLat, viewCenterLng, zoom, tilePx)
                    val nextWorldX = currentWorld.first - dragAmount.x
                    val nextWorldY = currentWorld.second - dragAmount.y
                    val nextLatLng = worldPxToLatLng(nextWorldX, nextWorldY, zoom, tilePx)
                    viewCenterLat = nextLatLng.first.coerceIn(-85.0, 85.0)
                    viewCenterLng = nextLatLng.second.coerceIn(-180.0, 180.0)
                }
            }
            .testTag("maptiler_map_view")
    ) {
        // Render MapTiler Hybrid v4 tiles + Google Maps-style routes & directional navigation pointer
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gridStep = 64f
            var gx = 0f
            while (gx < size.width) {
                drawLine(
                    color = GridBorderStructural.copy(alpha = 0.35f),
                    start = Offset(gx, 0f),
                    end = Offset(gx, size.height),
                    strokeWidth = 1f
                )
                gx += gridStep
            }
            var gy = 0f
            while (gy < size.height) {
                drawLine(
                    color = GridBorderStructural.copy(alpha = 0.35f),
                    start = Offset(0f, gy),
                    end = Offset(size.width, gy),
                    strokeWidth = 1f
                )
                gy += gridStep
            }

            val gen = tileGeneration
            if (gen >= 0 && hasValidKey) {
                val leftWorld = centerWorld.first - size.width / 2.0
                val topWorld = centerWorld.second - size.height / 2.0
                visibleTiles.forEach { (z, tx, ty) ->
                    val img = MapTilerTileStore.cache.get("hybrid-v4-en/$z/$tx/$ty")
                    if (img != null) {
                        val dx = (tx * tilePx - leftWorld).roundToInt()
                        val dy = (ty * tilePx - topWorld).roundToInt()
                        drawImage(
                            image = img,
                            dstOffset = IntOffset(dx, dy),
                            dstSize = IntSize(tilePx, tilePx)
                        )
                    }
                }
            }

            // Draw Google Maps-style layered route polylines (dark outer casing + bright core)
            routes.forEach { route ->
                if (route.points.size >= 2) {
                    val pathEffect = if (route.dashed) {
                        PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f)
                    } else {
                        null
                    }
                    for (i in 0 until route.points.lastIndex) {
                        val p1 = projectToScreen(route.points[i].first, route.points[i].second, centerWorld, size.width, size.height, zoom, tilePx)
                        val p2 = projectToScreen(route.points[i + 1].first, route.points[i + 1].second, centerWorld, size.width, size.height, zoom, tilePx)
                        drawLine(
                            color = Color(0xBB020A16),
                            start = p1,
                            end = p2,
                            strokeWidth = 14f,
                            cap = StrokeCap.Round,
                            pathEffect = pathEffect
                        )
                        drawLine(
                            color = route.color,
                            start = p1,
                            end = p2,
                            strokeWidth = 8f,
                            cap = StrokeCap.Round,
                            pathEffect = pathEffect
                        )
                    }
                }
            }

            // Draw standard pins first, then Google Maps-style navigation pointer on top
            pins.filter { !it.isNavigationPointer }.forEach { pin ->
                val screenPos = projectToScreen(pin.latitude, pin.longitude, centerWorld, size.width, size.height, zoom, tilePx)
                if (screenPos.x in -40f..(size.width + 40f) && screenPos.y in -40f..(size.height + 40f)) {
                    drawCircle(
                        color = pin.color.copy(alpha = 0.28f),
                        radius = 22f,
                        center = screenPos
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 10f,
                        center = screenPos
                    )
                    drawCircle(
                        color = pin.color,
                        radius = 7f,
                        center = screenPos
                    )
                }
            }

            pins.filter { it.isNavigationPointer }.forEach { navPin ->
                val screenPos = projectToScreen(navPin.latitude, navPin.longitude, centerWorld, size.width, size.height, zoom, tilePx)
                if (screenPos.x in -90f..(size.width + 90f) && screenPos.y in -90f..(size.height + 90f)) {
                    val heading = if (navPin.id == primaryNavPin?.id) animatedBearing else navPin.bearingDegrees
                    val navBlue = Color(0xFF1A73E8)

                    // 1. Pulsing GPS accuracy halo
                    val pulseRadius = 26f + (pulseFraction * 36f)
                    val pulseAlpha = (1f - pulseFraction) * 0.42f
                    drawCircle(
                        color = navPin.color.copy(alpha = pulseAlpha),
                        radius = pulseRadius,
                        center = screenPos
                    )

                    // 2. Forward directional heading cone (Google Maps style beam)
                    val coneRadius = 74f
                    drawArc(
                        color = navBlue.copy(alpha = 0.28f),
                        startAngle = heading - 116f,
                        sweepAngle = 52f,
                        useCenter = true,
                        topLeft = Offset(screenPos.x - coneRadius, screenPos.y - coneRadius),
                        size = Size(coneRadius * 2f, coneRadius * 2f)
                    )

                    // 3. Drop shadow + crisp white navigation puck
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.38f),
                        radius = 24f,
                        center = Offset(screenPos.x, screenPos.y + 3f)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 22f,
                        center = screenPos
                    )
                    drawCircle(
                        color = navPin.color,
                        radius = 22f,
                        center = screenPos,
                        style = Stroke(width = 3.5f)
                    )

                    // 4. Rotated directional navigation chevron arrow pointing along bearing
                    rotate(degrees = heading, pivot = screenPos) {
                        val arrowPath = Path().apply {
                            moveTo(screenPos.x, screenPos.y - 14f)
                            lineTo(screenPos.x + 10.5f, screenPos.y + 10f)
                            lineTo(screenPos.x, screenPos.y + 4.5f)
                            lineTo(screenPos.x - 10.5f, screenPos.y + 10f)
                            close()
                        }
                        drawPath(path = arrowPath, color = navBlue)
                    }
                }
            }
        }

        // Pin Labels positioned cleanly
        if (viewportSize.width > 0 && viewportSize.height > 0) {
            pins.forEach { pin ->
                val screenPos = projectToScreen(
                    pin.latitude,
                    pin.longitude,
                    centerWorld,
                    viewportSize.width.toFloat(),
                    viewportSize.height.toFloat(),
                    zoom,
                    tilePx
                )
                if (screenPos.x in 0f..viewportSize.width.toFloat() &&
                    screenPos.y in 0f..viewportSize.height.toFloat()
                ) {
                    val labelYOffset = if (pin.isNavigationPointer) 26 else 14
                    Surface(
                        modifier = Modifier.offset {
                            IntOffset(
                                x = (screenPos.x - 46).roundToInt(),
                                y = (screenPos.y + labelYOffset).roundToInt()
                            )
                        },
                        shape = MaterialTheme.shapes.extraSmall,
                        color = Color(0xCC041329),
                        border = BorderStroke(1.dp, pin.color.copy(alpha = 0.9f))
                    ) {
                        Text(
                            text = pin.title.take(20),
                            style = MaterialTheme.typography.labelSmall,
                            color = GridOnSurface,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        // Top-Left MapTiler Hybrid Status Badge
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RoleStatusBadge(
                text = if (hasValidKey && tileAuthError == null) "MAPTILER HYBRID-V4 · Z$zoom" else "TACTICAL VECTOR FALLBACK · Z$zoom",
                accentColor = if (hasValidKey && tileAuthError == null) ClinicalTeal else ParamedicAmber
            )
            if (!hasValidKey) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = Color(0xDD112036),
                    border = BorderStroke(1.dp, ParamedicAmber)
                ) {
                    Text(
                        text = "Set MAPTILER_API_KEY in AI Studio Secrets for satellite tiles.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ParamedicAmber,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else if (tileAuthError != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = Color(0xDD112036),
                    border = BorderStroke(1.dp, GridPrimaryContainer)
                ) {
                    Text(
                        text = tileAuthError.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = GridPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Top-Right Zoom & Re-center Controls
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MapControlIconButton(
                icon = Icons.Filled.Add,
                contentDescription = "Zoom in MapTiler map",
                testTag = "maptiler_zoom_in",
                onClick = { zoom = (zoom + 1).coerceAtMost(18) }
            )
            MapControlIconButton(
                icon = Icons.Filled.Remove,
                contentDescription = "Zoom out MapTiler map",
                testTag = "maptiler_zoom_out",
                onClick = { zoom = (zoom - 1).coerceAtLeast(3) }
            )
            MapControlIconButton(
                icon = Icons.Filled.MyLocation,
                contentDescription = "Re-center map",
                testTag = "maptiler_recenter",
                tint = if (isFollowingTarget) ClinicalTeal else ClinicalCyan,
                onClick = {
                    isFollowingTarget = followPinId != null
                    val snapPin = followedPin
                    if (snapPin != null) {
                        viewCenterLat = snapPin.latitude
                        viewCenterLng = snapPin.longitude
                    } else {
                        viewCenterLat = centerLat
                        viewCenterLng = centerLng
                    }
                    onRecenter?.invoke()
                }
            )
        }

        // Bottom-Left Attribution
        Surface(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp),
            shape = MaterialTheme.shapes.extraSmall,
            color = Color(0xBB041329)
        ) {
            Text(
                text = "© MapTiler © OpenStreetMap",
                style = MaterialTheme.typography.labelSmall,
                color = GridOnSurfaceMuted,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun MapControlIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    testTag: String,
    tint: Color = GridOnSurface,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .size(48.dp)
            .testTag(testTag),
        shape = MaterialTheme.shapes.small,
        color = GridSurfaceContainer.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, GridBorderStructural)
    ) {
        IconButton(onClick = onClick) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private fun projectToScreen(
    lat: Double,
    lng: Double,
    centerWorld: Pair<Double, Double>,
    viewWidth: Float,
    viewHeight: Float,
    zoom: Int,
    tilePx: Int
): Offset {
    val world = latLngToWorldPx(lat, lng, zoom, tilePx)
    val sx = (world.first - centerWorld.first + viewWidth / 2.0).toFloat()
    val sy = (world.second - centerWorld.second + viewHeight / 2.0).toFloat()
    return Offset(sx, sy)
}

private fun latLngToWorldPx(lat: Double, lng: Double, zoom: Int, tilePx: Int): Pair<Double, Double> {
    val clampedLat = lat.coerceIn(-85.0511, 85.0511)
    val scale = tilePx * 2.0.pow(zoom)
    val x = (lng + 180.0) / 360.0 * scale
    val latRad = Math.toRadians(clampedLat)
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * scale
    return x to y
}

private fun worldPxToLatLng(worldX: Double, worldY: Double, zoom: Int, tilePx: Int): Pair<Double, Double> {
    val scale = tilePx * 2.0.pow(zoom)
    val lng = worldX / scale * 360.0 - 180.0
    val n = PI - 2.0 * PI * worldY / scale
    val lat = Math.toDegrees(atan(sinh(n)))
    return lat to lng
}
