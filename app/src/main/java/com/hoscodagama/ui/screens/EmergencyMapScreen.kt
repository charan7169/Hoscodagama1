package com.hoscodagama.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.GridEmergencyNode
import com.hoscodagama.data.model.GridNodeType
import com.hoscodagama.ui.components.MapTilerMapView
import com.hoscodagama.ui.components.MapTilerPin
import com.hoscodagama.ui.components.MapTilerRoute
import com.hoscodagama.ui.components.RoleStatusBadge
import com.hoscodagama.ui.components.TacticalSectionHeader
import com.hoscodagama.ui.components.TriageSpineCard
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
import com.hoscodagama.ui.theme.TelemetryTabularLabelStyle
import java.util.Locale

@Composable
fun EmergencyMapScreen(
    currentLocation: Pair<Double, Double>,
    isLiveGps: Boolean,
    nearbyNodes: List<GridEmergencyNode>,
    onRefreshLocation: () -> Unit,
    activeDispatch: DispatchRecord? = null,
    onStartLocationStream: (() -> Unit)? = null,
    onStopLocationStream: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = (perms[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        hasLocationPermission = granted
        if (granted) {
            onRefreshLocation()
        }
    }

    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission) {
            onRefreshLocation()
        }
    }

    DisposableEffect(hasLocationPermission) {
        if (hasLocationPermission) {
            onStartLocationStream?.invoke()
        }
        onDispose {
            onStopLocationStream?.invoke()
        }
    }

    var useRadarHud by remember { mutableStateOf(false) }
    val activeAmbulance = remember(nearbyNodes) {
        nearbyNodes.firstOrNull { it.nodeType == GridNodeType.AMBULANCE_UNIT }
    }
    var followActiveDriver by remember(activeAmbulance?.id) {
        mutableStateOf(activeAmbulance != null)
    }

    val mapPins = remember(currentLocation, nearbyNodes, activeDispatch) {
        buildList {
            val homeLat = activeDispatch?.latitude ?: currentLocation.first
            val homeLng = activeDispatch?.longitude ?: currentLocation.second
            add(
                MapTilerPin(
                    id = "citizen",
                    title = if (activeDispatch != null) "Home Pickup" else "You (Citizen)",
                    latitude = homeLat,
                    longitude = homeLng,
                    color = CitizenAmethyst
                )
            )
            if (activeDispatch != null) {
                add(
                    MapTilerPin(
                        id = "dispatch_hospital",
                        title = "Origin ER: ${activeDispatch.hospitalName}",
                        latitude = activeDispatch.hospitalLat,
                        longitude = activeDispatch.hospitalLng,
                        color = GridPrimaryContainer
                    )
                )
            }
            nearbyNodes.forEach { node ->
                val pinColor = when (node.nodeType) {
                    GridNodeType.TRAUMA_CENTER -> GridPrimaryContainer
                    GridNodeType.AMBULANCE_UNIT -> ParamedicAmber
                    GridNodeType.AED_STATION -> ClinicalCyan
                }
                add(
                    MapTilerPin(
                        id = node.id,
                        title = node.title,
                        latitude = node.latitude,
                        longitude = node.longitude,
                        color = pinColor,
                        isNavigationPointer = node.nodeType == GridNodeType.AMBULANCE_UNIT,
                        bearingDegrees = node.bearingDegrees
                    )
                )
            }
        }
    }

    val mapRoutes = remember(currentLocation, nearbyNodes, activeDispatch) {
        val activeUnit = nearbyNodes.firstOrNull { it.nodeType == GridNodeType.AMBULANCE_UNIT }
        when {
            activeDispatch != null -> {
                val hospitalCoord = activeDispatch.hospitalLat to activeDispatch.hospitalLng
                val driverCoord = activeDispatch.driverLat to activeDispatch.driverLng
                val homeCoord = activeDispatch.latitude to activeDispatch.longitude
                if (activeDispatch.statusEnum.isOnboardedInTransit) {
                    listOf(
                        MapTilerRoute(
                            points = listOf(driverCoord, hospitalCoord),
                            color = ParamedicAmber,
                            dashed = false
                        )
                    )
                } else {
                    listOf(
                        MapTilerRoute(
                            points = listOf(hospitalCoord, driverCoord),
                            color = ParamedicAmber,
                            dashed = true
                        ),
                        MapTilerRoute(
                            points = listOf(driverCoord, homeCoord),
                            color = ClinicalTeal,
                            dashed = false
                        )
                    )
                }
            }
            activeUnit != null -> {
                listOf(
                    MapTilerRoute(
                        points = listOf(
                            activeUnit.latitude to activeUnit.longitude,
                            currentLocation
                        ),
                        color = ClinicalTeal,
                        dashed = false
                    )
                )
            }
            else -> emptyList()
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(modifier = Modifier.height(4.dp)) }

            // GPS Permission & Coordinate Bar
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = GridSurfaceContainer,
                    border = BorderStroke(1.dp, GridBorderStructural)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isLiveGps) "LIVE GPS TELEMETRY" else "SECTOR TELEMETRY COORDINATES",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isLiveGps) ClinicalTeal else ParamedicAmber
                            )
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "LAT %.5f  ·  LNG %.5f",
                                    currentLocation.first,
                                    currentLocation.second
                                ),
                                style = TelemetryTabularLabelStyle,
                                color = GridOnSurface
                            )
                        }
                        if (!hasLocationPermission) {
                            Button(
                                onClick = {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("grant_location_button"),
                                shape = MaterialTheme.shapes.small,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ClinicalCyan,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MyLocation,
                                    contentDescription = "Enable GPS",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Enable GPS", style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onRefreshLocation,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("refresh_gps_button"),
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, ClinicalTeal)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MyLocation,
                                    contentDescription = "Center on GPS",
                                    tint = ClinicalTeal,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Re-center", style = MaterialTheme.typography.labelMedium, color = ClinicalTeal)
                            }
                        }
                    }
                }
            }

            // Mode Selector: MapTiler Hybrid-v4 vs Tactical Radar HUD
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !useRadarHud,
                        onClick = { useRadarHud = false },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Map,
                                contentDescription = "MapTiler Hybrid-v4 View",
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("MapTiler Hybrid-v4", style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_maptiler_chip"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ClinicalCyan.copy(alpha = 0.25f),
                            selectedLabelColor = GridOnSurface,
                            containerColor = GridSurfaceLow,
                            labelColor = GridOnSurfaceMuted
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = !useRadarHud,
                            borderColor = GridBorderStructural,
                            selectedBorderColor = ClinicalCyan
                        )
                    )
                    FilterChip(
                        selected = useRadarHud,
                        onClick = { useRadarHud = true },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Radar,
                                contentDescription = "Tactical Radar HUD",
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Tactical Radar HUD", style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("mode_radar_hud_chip"),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ClinicalTeal.copy(alpha = 0.25f),
                            selectedLabelColor = GridOnSurface,
                            containerColor = GridSurfaceLow,
                            labelColor = GridOnSurfaceMuted
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = useRadarHud,
                            borderColor = GridBorderStructural,
                            selectedBorderColor = ClinicalTeal
                        )
                    )
                }
            }

            // Live Dispatched Ambulance Telemetry & Follow Pointer Strip
            if (activeAmbulance != null) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("live_ambulance_tracking_hud"),
                        shape = MaterialTheme.shapes.medium,
                        color = ParamedicAmber.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, ParamedicAmber)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Filled.Navigation,
                                    contentDescription = "Live Ambulance Pointer",
                                    tint = ParamedicAmber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "${activeAmbulance.title} · ${activeAmbulance.etaMinutes} MIN ETA",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = GridOnSurface
                                    )
                                    val routeHeadline = if (activeDispatch?.statusEnum?.isOnboardedInTransit == true) {
                                        "ONBOARD ROUTE: ${activeAmbulance.title} -> ${activeDispatch.hospitalName} ER"
                                    } else if (activeDispatch != null) {
                                        "DISPATCH ROUTE: ${activeDispatch.hospitalName} -> ${activeDispatch.assignedUnit} -> Home"
                                    } else {
                                        "LIVE DRIVER POINTER STREAMING (${activeAmbulance.subtitle})"
                                    }
                                    Text(
                                        text = routeHeadline,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ParamedicAmber
                                    )
                                }
                            }
                            FilterChip(
                                selected = followActiveDriver,
                                onClick = { followActiveDriver = !followActiveDriver },
                                label = {
                                    Text(
                                        text = if (followActiveDriver) "Following" else "Follow Unit",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                modifier = Modifier.testTag("follow_driver_chip"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ParamedicAmber.copy(alpha = 0.3f),
                                    selectedLabelColor = GridOnSurface,
                                    containerColor = GridSurfaceLow,
                                    labelColor = GridOnSurfaceMuted
                                )
                            )
                        }
                    }
                }
            }

            // MapTiler Hybrid-v4 Viewport or Tactical Radar HUD
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                        .clip(MaterialTheme.shapes.large)
                        .testTag("maptiler_map_container"),
                    shape = MaterialTheme.shapes.large,
                    color = GridSurfaceLow,
                    border = BorderStroke(1.dp, GridBorderStructural)
                ) {
                    if (useRadarHud) {
                        TacticalRadarHud(
                            citizenLocation = currentLocation,
                            nearbyNodes = nearbyNodes,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        MapTilerMapView(
                            centerLat = if (followActiveDriver && activeAmbulance != null) {
                                activeAmbulance.latitude
                            } else {
                                currentLocation.first
                            },
                            centerLng = if (followActiveDriver && activeAmbulance != null) {
                                activeAmbulance.longitude
                            } else {
                                currentLocation.second
                            },
                            pins = mapPins,
                            routes = mapRoutes,
                            initialZoom = if (activeAmbulance != null) 15 else 14,
                            followPinId = if (followActiveDriver && activeAmbulance != null) activeAmbulance.id else null,
                            onRecenter = onRefreshLocation,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            item {
                TacticalSectionHeader(
                    title = "Registered Hospitals & Active Units",
                    trailingTag = "${nearbyNodes.size} ACTIVE NODES",
                    trailingColor = ClinicalTeal
                )
            }

            if (nearbyNodes.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = GridSurfaceLow,
                        border = BorderStroke(1.dp, GridBorderStructural)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Awaiting Hospital Registry Nodes",
                                style = MaterialTheme.typography.titleMedium,
                                color = GridOnSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Hospitals registered from your Hospital Web Portal under /hospitals will appear automatically on this MapTiler grid.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = GridOnSurfaceMuted
                            )
                        }
                    }
                }
            } else {
                items(nearbyNodes, key = { it.id }) { node ->
                    val accent = when (node.nodeType) {
                        GridNodeType.TRAUMA_CENTER -> GridPrimaryContainer
                        GridNodeType.AMBULANCE_UNIT -> ParamedicAmber
                        GridNodeType.AED_STATION -> ClinicalCyan
                    }
                    val icon = when (node.nodeType) {
                        GridNodeType.TRAUMA_CENTER -> Icons.Filled.LocalHospital
                        GridNodeType.AMBULANCE_UNIT -> Icons.Filled.LocalShipping
                        GridNodeType.AED_STATION -> Icons.Filled.MedicalServices
                    }
                    TriageSpineCard(spineColor = accent) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = node.title,
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = node.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = GridOnSurface
                                    )
                                    Text(
                                        text = node.subtitle,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = GridOnSurfaceMuted
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                RoleStatusBadge(
                                    text = "${node.etaMinutes} MIN ETA",
                                    accentColor = accent
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        val uri = Uri.parse(
                                            "geo:${node.latitude},${node.longitude}?q=${node.latitude},${node.longitude}(${Uri.encode(node.title)})"
                                        )
                                        val mapIntent = Intent(Intent.ACTION_VIEW, uri)
                                        runCatching { context.startActivity(mapIntent) }
                                    },
                                    modifier = Modifier
                                        .height(36.dp)
                                        .testTag("open_external_map_${node.id}"),
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, GridBorderStructural)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.OpenInNew,
                                        contentDescription = "Navigate externally",
                                        tint = CitizenAmethyst,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Route", style = MaterialTheme.typography.labelSmall, color = GridOnSurface)
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun TacticalRadarHud(
    citizenLocation: Pair<Double, Double>,
    nearbyNodes: List<GridEmergencyNode>,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(Color(0xFF030E20))
            .testTag("tactical_radar_hud")
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = (minOf(size.width, size.height) * 0.44f).coerceAtLeast(40f)
            val ringColor = GridBorderStructural.copy(alpha = 0.7f)

            drawLine(
                color = ringColor,
                start = Offset(0f, center.y),
                end = Offset(size.width, center.y),
                strokeWidth = 1.5f
            )
            drawLine(
                color = ringColor,
                start = Offset(center.x, 0f),
                end = Offset(center.x, size.height),
                strokeWidth = 1.5f
            )

            listOf(0.35f, 0.68f, 1.0f).forEach { factor ->
                drawCircle(
                    color = ClinicalTeal.copy(alpha = 0.35f),
                    radius = maxRadius * factor,
                    center = center,
                    style = Stroke(
                        width = 1.5f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                )
            }

            val scale = maxRadius / 0.025f
            nearbyNodes.forEach { node ->
                val dx = ((node.longitude - citizenLocation.second).toFloat() * scale)
                    .coerceIn(-maxRadius * 0.9f, maxRadius * 0.9f)
                val dy = (-(node.latitude - citizenLocation.first).toFloat() * scale)
                    .coerceIn(-maxRadius * 0.9f, maxRadius * 0.9f)
                val nodePos = Offset(center.x + dx, center.y + dy)
                val nodeColor = when (node.nodeType) {
                    GridNodeType.TRAUMA_CENTER -> GridPrimaryContainer
                    GridNodeType.AMBULANCE_UNIT -> ParamedicAmber
                    GridNodeType.AED_STATION -> ClinicalCyan
                }

                if (node.nodeType == GridNodeType.AMBULANCE_UNIT) {
                    drawLine(
                        color = ClinicalTeal.copy(alpha = 0.75f),
                        start = nodePos,
                        end = center,
                        strokeWidth = 3f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                    )
                    drawCircle(color = nodeColor.copy(alpha = 0.28f), radius = 22f, center = nodePos)
                    drawCircle(color = Color.White, radius = 13f, center = nodePos)
                    rotate(degrees = node.bearingDegrees, pivot = nodePos) {
                        val arrowPath = Path().apply {
                            moveTo(nodePos.x, nodePos.y - 10f)
                            lineTo(nodePos.x + 7.5f, nodePos.y + 7f)
                            lineTo(nodePos.x, nodePos.y + 3f)
                            lineTo(nodePos.x - 7.5f, nodePos.y + 7f)
                            close()
                        }
                        drawPath(path = arrowPath, color = Color(0xFF1A73E8))
                    }
                } else {
                    drawCircle(color = nodeColor.copy(alpha = 0.25f), radius = 18f, center = nodePos)
                    drawCircle(color = nodeColor, radius = 8f, center = nodePos)
                }
            }

            drawCircle(color = CitizenAmethyst.copy(alpha = 0.28f), radius = 22f, center = center)
            drawCircle(color = CitizenAmethyst, radius = 9f, center = center)
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp)
        ) {
            RoleStatusBadge(text = "GRID RADAR ACTIVE", accentColor = ClinicalTeal)
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RoleStatusBadge(text = "CITIZEN", accentColor = CitizenAmethyst)
            RoleStatusBadge(text = "UNIT", accentColor = ParamedicAmber)
            RoleStatusBadge(text = "ER", accentColor = GridPrimaryContainer)
        }
    }
}
