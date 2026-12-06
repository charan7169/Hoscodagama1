package com.hoscodagama.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.hoscodagama.core.UiState
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.DispatchStatus
import com.hoscodagama.data.model.DutyStatus
import com.hoscodagama.data.model.StaffMember
import com.hoscodagama.ui.components.MapTilerMapView
import com.hoscodagama.ui.components.MapTilerPin
import com.hoscodagama.ui.components.MapTilerRoute
import com.hoscodagama.ui.components.RoleStatusBadge
import com.hoscodagama.ui.components.TriageSpineCard
import com.hoscodagama.ui.theme.CitizenAmethyst
import com.hoscodagama.ui.theme.ClinicalCyan
import com.hoscodagama.ui.theme.ClinicalTeal
import com.hoscodagama.ui.theme.GridBorderStructural
import com.hoscodagama.ui.theme.GridOnSurface
import com.hoscodagama.ui.theme.GridOnSurfaceMuted
import com.hoscodagama.ui.theme.GridPrimaryContainer
import com.hoscodagama.ui.theme.GridSurfaceContainer
import com.hoscodagama.ui.theme.GridSurfaceContainerHigh
import com.hoscodagama.ui.theme.GridSurfaceLow
import com.hoscodagama.ui.theme.ParamedicAmber
import com.hoscodagama.ui.theme.TelemetryLargeStyle
import com.hoscodagama.ui.theme.TelemetryTabularLabelStyle
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun DriverDashboardScreen(
    staffProfile: StaffMember,
    driverLocation: Pair<Double, Double>,
    driverBearing: Float = 0f,
    driverSpeedKmh: Double = 0.0,
    isStreamingLocation: Boolean = false,
    dispatchesState: UiState<List<DispatchRecord>>,
    isUpdating: Boolean,
    onSetDutyStatus: (DutyStatus) -> Unit,
    onRefreshGps: (DispatchRecord?) -> Unit,
    onStartLocationStream: () -> Unit = {},
    onStopLocationStream: () -> Unit = {},
    onAdvanceTrip: (DispatchRecord, DispatchStatus) -> Unit,
    onAdjustEta: (DispatchRecord, Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val allDispatches = (dispatchesState as? UiState.Success)?.data ?: emptyList()
    val activeDispatch = allDispatches.firstOrNull { !it.statusEnum.isTerminal }

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }
    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = (perms[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
            (perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        hasLocationPermission = granted
        if (granted) onRefreshGps(activeDispatch)
    }

    val isOnDuty = staffProfile.dutyEnum == DutyStatus.ON_DUTY

    DisposableEffect(hasLocationPermission) {
        if (hasLocationPermission) {
            onStartLocationStream()
        }
        onDispose {
            onStopLocationStream()
        }
    }

    val navPins = remember(driverLocation, driverBearing, activeDispatch) {
        buildList {
            add(
                MapTilerPin(
                    id = "driver_unit",
                    title = staffProfile.unitCallsign.ifBlank { "My Unit" },
                    latitude = driverLocation.first,
                    longitude = driverLocation.second,
                    color = ParamedicAmber,
                    isNavigationPointer = true,
                    bearingDegrees = driverBearing
                )
            )
            if (activeDispatch != null) {
                add(
                    MapTilerPin(
                        id = "patient_pickup",
                        title = "Patient: ${activeDispatch.citizenName}",
                        latitude = activeDispatch.latitude,
                        longitude = activeDispatch.longitude,
                        color = CitizenAmethyst
                    )
                )
                add(
                    MapTilerPin(
                        id = "target_hospital",
                        title = activeDispatch.hospitalName,
                        latitude = activeDispatch.hospitalLat,
                        longitude = activeDispatch.hospitalLng,
                        color = GridPrimaryContainer
                    )
                )
            }
        }
    }

    val navRoutes = remember(driverLocation, activeDispatch) {
        if (activeDispatch == null) {
            emptyList()
        } else {
            val patientCoords = activeDispatch.latitude to activeDispatch.longitude
            val hospitalCoords = activeDispatch.hospitalLat to activeDispatch.hospitalLng
            if (activeDispatch.statusEnum.isOnboardedInTransit) {
                listOf(
                    MapTilerRoute(
                        points = listOf(driverLocation, hospitalCoords),
                        color = ParamedicAmber,
                        dashed = false
                    )
                )
            } else {
                listOf(
                    MapTilerRoute(
                        points = listOf(patientCoords, hospitalCoords),
                        color = ParamedicAmber.copy(alpha = 0.7f),
                        dashed = true
                    ),
                    MapTilerRoute(
                        points = listOf(driverLocation, patientCoords),
                        color = ClinicalTeal,
                        dashed = false
                    )
                )
            }
        }
    }

    val compassCardinal = remember(driverBearing) {
        val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        dirs[((driverBearing + 22.5f) / 45f).toInt() % 8]
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 840.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .testTag("driver_dashboard_list"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(modifier = Modifier.height(4.dp)) }

            // Duty Status & Hospital Unit Strip (Driver Exclusive Duty Control)
            item {
                TriageSpineCard(
                    spineColor = if (isOnDuty) ClinicalTeal else ParamedicAmber,
                    containerColor = GridSurfaceContainer
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = Icons.Filled.LocalShipping,
                                contentDescription = "Ambulance Unit",
                                tint = ParamedicAmber,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = staffProfile.hospitalName.ifBlank { "Hospital Fleet" },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = GridOnSurface
                                )
                                Text(
                                    text = "Unit ${staffProfile.unitCallsign.ifBlank { "EMS-UNIT" }} · ${staffProfile.displayName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ParamedicAmber
                                )
                            }
                        }
                        RoleStatusBadge(
                            text = staffProfile.dutyEnum.label,
                            accentColor = when (staffProfile.dutyEnum) {
                                DutyStatus.ON_DUTY -> ClinicalTeal
                                DutyStatus.PAUSED -> ParamedicAmber
                                DutyStatus.OFF_DUTY -> GridOnSurfaceMuted
                            }
                        )
                    }

                    // Driver Live Navigation Telemetry & Streaming Bar
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = GridSurfaceLow,
                        border = BorderStroke(1.dp, GridBorderStructural)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    imageVector = Icons.Filled.GpsFixed,
                                    contentDescription = "Driver GPS Streaming",
                                    tint = if (hasLocationPermission && isStreamingLocation) ClinicalTeal else ParamedicAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Column {
                                    Text(
                                        text = if (hasLocationPermission && isStreamingLocation) {
                                            "LIVE STREAMING · ${driverSpeedKmh.roundToInt()} km/h · $compassCardinal (${driverBearing.roundToInt()}°)"
                                        } else if (hasLocationPermission) {
                                            "GPS LOCK READY · ${driverBearing.roundToInt()}°"
                                        } else {
                                            "GPS STANDBY — TAP TO ENABLE"
                                        },
                                        style = TelemetryTabularLabelStyle,
                                        color = if (hasLocationPermission) ClinicalTeal else ParamedicAmber
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "%.5f, %.5f",
                                            driverLocation.first,
                                            driverLocation.second
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = GridOnSurfaceMuted
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (hasLocationPermission) {
                                        onRefreshGps(activeDispatch)
                                    } else {
                                        locationLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("driver_sync_gps_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MyLocation,
                                    contentDescription = "Sync Driver GPS",
                                    tint = ClinicalCyan
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Tactile 48dp+ Duty Control Buttons: Available / Duty Pause / Off Duty
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DutyToggleButton(
                            label = "Available",
                            icon = Icons.Filled.PlayCircle,
                            selected = staffProfile.dutyEnum == DutyStatus.ON_DUTY,
                            accentColor = ClinicalTeal,
                            enabled = !isUpdating,
                            testTag = "driver_duty_on_duty",
                            onClick = { onSetDutyStatus(DutyStatus.ON_DUTY) },
                            modifier = Modifier.weight(1f)
                        )
                        DutyToggleButton(
                            label = "Duty Pause",
                            icon = Icons.Filled.PauseCircle,
                            selected = staffProfile.dutyEnum == DutyStatus.PAUSED,
                            accentColor = ParamedicAmber,
                            enabled = !isUpdating,
                            testTag = "driver_duty_paused",
                            onClick = { onSetDutyStatus(DutyStatus.PAUSED) },
                            modifier = Modifier.weight(1f)
                        )
                        DutyToggleButton(
                            label = "Off Duty",
                            icon = Icons.Filled.PowerSettingsNew,
                            selected = staffProfile.dutyEnum == DutyStatus.OFF_DUTY,
                            accentColor = GridOnSurfaceMuted,
                            enabled = !isUpdating,
                            testTag = "driver_duty_off_duty",
                            onClick = { onSetDutyStatus(DutyStatus.OFF_DUTY) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (!isOnDuty) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("driver_duty_pause_banner"),
                        shape = MaterialTheme.shapes.medium,
                        color = ParamedicAmber.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, ParamedicAmber)
                    ) {
                        Text(
                            text = "${staffProfile.dutyEnum.label} — Dispatch intake paused. Switch back to ON DUTY to accept or advance emergency navigation.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ParamedicAmber,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Full MapTiler Hybrid-v4 Live Navigation Pointer Viewport
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(350.dp)
                        .clip(MaterialTheme.shapes.large)
                        .testTag("driver_navigation_map"),
                    shape = MaterialTheme.shapes.large,
                    color = GridSurfaceLow,
                    border = BorderStroke(1.dp, GridBorderStructural)
                ) {
                    MapTilerMapView(
                        centerLat = driverLocation.first,
                        centerLng = driverLocation.second,
                        pins = navPins,
                        routes = navRoutes,
                        initialZoom = 16,
                        followPinId = "driver_unit",
                        onRecenter = {
                            if (hasLocationPermission) {
                                onRefreshGps(activeDispatch)
                            } else {
                                locationLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            // Active Navigation & Onboarding Controls
            item {
                if (dispatchesState is UiState.Loading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = ParamedicAmber)
                    }
                } else if (activeDispatch == null) {
                    TriageSpineCard(spineColor = GridBorderStructural, containerColor = GridSurfaceLow) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Navigation Standby — No Active Dispatch",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = GridOnSurface
                                )
                                Text(
                                    text = "Waiting for incoming citizen SOS routed to ${staffProfile.hospitalName}.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = GridOnSurfaceMuted
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (hasLocationPermission) onRefreshGps(null)
                                    else locationLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                            ) {
                                Icon(Icons.Filled.MyLocation, contentDescription = "Refresh GPS", tint = ClinicalCyan)
                            }
                        }
                    }
                } else {
                    val isAtSceneOnboarded = activeDispatch.statusEnum == DispatchStatus.PATIENT_ONBOARDED
                    val isOnboarded = activeDispatch.statusEnum.isOnboardedInTransit
                    val destLat = if (isOnboarded) activeDispatch.hospitalLat else activeDispatch.latitude
                    val destLng = if (isOnboarded) activeDispatch.hospitalLng else activeDispatch.longitude
                    val destLabel = if (isOnboarded) activeDispatch.hospitalName else "Patient Pickup (${activeDispatch.citizenName})"
                    val distToHospitalKm = computeDriverDistanceKm(
                        driverLocation.first,
                        driverLocation.second,
                        activeDispatch.hospitalLat,
                        activeDispatch.hospitalLng
                    )
                    val bearingToHospital = computeBearingToDest(
                        driverLocation.first,
                        driverLocation.second,
                        activeDispatch.hospitalLat,
                        activeDispatch.hospitalLng
                    )
                    val hospitalCompass = cardinalFromBearing(bearingToHospital)

                    TriageSpineCard(
                        spineColor = if (isOnboarded) ParamedicAmber else ClinicalTeal,
                        containerColor = GridSurfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                RoleStatusBadge(
                                    text = when (activeDispatch.statusEnum) {
                                        DispatchStatus.PATIENT_ONBOARDED -> "AT SCENE — READY FOR HOSPITAL ROUTE"
                                        DispatchStatus.EN_ROUTE_TO_HOSPITAL -> "TRANSPORTING TO HOSPITAL ER"
                                        DispatchStatus.ARRIVED_AT_ER -> "ARRIVED AT HOSPITAL ER"
                                        else -> "NAVIGATING TO PATIENT PICKUP"
                                    },
                                    accentColor = if (isOnboarded) ParamedicAmber else ClinicalCyan
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = destLabel,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = GridOnSurface
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Filled.LocationOn,
                                        contentDescription = "Pickup Address",
                                        tint = ClinicalCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Pickup: ${activeDispatch.displayPickupAddress}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = GridOnSurface
                                    )
                                }
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "DEST %.4f, %.4f -> %s",
                                        destLat,
                                        destLng,
                                        activeDispatch.hospitalName
                                    ),
                                    style = TelemetryTabularLabelStyle,
                                    color = GridOnSurfaceMuted
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("ETA", style = MaterialTheme.typography.labelSmall, color = GridOnSurfaceMuted)
                                Text(
                                    text = "${activeDispatch.etaMinutes} MIN",
                                    style = TelemetryLargeStyle,
                                    color = ClinicalTeal
                                )
                                Row {
                                    IconButton(onClick = { onAdjustEta(activeDispatch, -2L) }) {
                                        Icon(Icons.Filled.Remove, contentDescription = "Decrease ETA", tint = ClinicalTeal)
                                    }
                                    IconButton(onClick = { onAdjustEta(activeDispatch, 2L) }) {
                                        Icon(Icons.Filled.Add, contentDescription = "Increase ETA", tint = ParamedicAmber)
                                    }
                                }
                            }
                        }

                        if (isAtSceneOnboarded || activeDispatch.statusEnum == DispatchStatus.EN_ROUTE_TO_HOSPITAL) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("driver_hospital_guidance_card"),
                                shape = MaterialTheme.shapes.small,
                                color = ParamedicAmber.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, ParamedicAmber)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = if (isAtSceneOnboarded) {
                                            "PATIENT AT SCENE — NEXT: NAVIGATE TO HOSPITAL ER"
                                        } else {
                                            "ACTIVE TRANSPORT ROUTE TO HOSPITAL ER"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = ParamedicAmber
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "%s · %.1f km %s (%d°)",
                                            activeDispatch.hospitalName,
                                            distToHospitalKm,
                                            hospitalCompass,
                                            bearingToHospital.roundToInt()
                                        ),
                                        style = TelemetryTabularLabelStyle,
                                        color = GridOnSurface
                                    )
                                    Text(
                                        text = String.format(
                                            Locale.US,
                                            "Hospital GPS: %.5f, %.5f",
                                            activeDispatch.hospitalLat,
                                            activeDispatch.hospitalLng
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = GridOnSurfaceMuted
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Direct Driver Dispatch Status Controls: En Route / At Scene / Transporting / Arrived ER
                        Text(
                            text = "UPDATE DISPATCH STATUS",
                            style = MaterialTheme.typography.labelSmall,
                            color = GridOnSurfaceMuted
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DriverStageButton(
                                label = "En Route",
                                selected = activeDispatch.statusEnum == DispatchStatus.EN_ROUTE_TO_PATIENT,
                                accent = ClinicalCyan,
                                enabled = isOnDuty && !isUpdating,
                                testTag = "driver_status_en_route",
                                onClick = { onAdvanceTrip(activeDispatch, DispatchStatus.EN_ROUTE_TO_PATIENT) },
                                modifier = Modifier.weight(1f)
                            )
                            DriverStageButton(
                                label = "At Scene",
                                selected = activeDispatch.statusEnum == DispatchStatus.PATIENT_ONBOARDED,
                                accent = ParamedicAmber,
                                enabled = isOnDuty && !isUpdating,
                                testTag = "driver_status_at_scene",
                                onClick = { onAdvanceTrip(activeDispatch, DispatchStatus.PATIENT_ONBOARDED) },
                                modifier = Modifier.weight(1f)
                            )
                            DriverStageButton(
                                label = "Transporting",
                                selected = activeDispatch.statusEnum == DispatchStatus.EN_ROUTE_TO_HOSPITAL,
                                accent = ClinicalTeal,
                                enabled = isOnDuty && !isUpdating,
                                testTag = "driver_status_transporting",
                                onClick = { onAdvanceTrip(activeDispatch, DispatchStatus.EN_ROUTE_TO_HOSPITAL) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val uri = Uri.parse("google.navigation:q=$destLat,$destLng&hl=en")
                                    val navIntent = Intent(Intent.ACTION_VIEW, uri)
                                    val fallback = Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("geo:$destLat,$destLng?q=$destLat,$destLng(${Uri.encode(destLabel)})&hl=en")
                                    )
                                    runCatching { context.startActivity(navIntent) }
                                        .onFailure { runCatching { context.startActivity(fallback) } }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("driver_turn_by_turn_button"),
                                shape = MaterialTheme.shapes.small,
                                border = BorderStroke(1.dp, ClinicalCyan)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Navigation,
                                    contentDescription = "Launch Turn-by-Turn Navigation",
                                    tint = ClinicalCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isOnboarded) "Navigate to Hospital" else "Navigate to Patient",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ClinicalCyan
                                )
                            }

                            val (nextStatus, nextLabel) = when (activeDispatch.statusEnum) {
                                DispatchStatus.DISPATCHED -> DispatchStatus.EN_ROUTE_TO_PATIENT to "En Route"
                                DispatchStatus.EN_ROUTE_TO_PATIENT -> DispatchStatus.PATIENT_ONBOARDED to "At Scene"
                                DispatchStatus.PATIENT_ONBOARDED -> DispatchStatus.EN_ROUTE_TO_HOSPITAL to "Transporting"
                                DispatchStatus.EN_ROUTE_TO_HOSPITAL -> DispatchStatus.ARRIVED_AT_ER to "Arrived at ER"
                                else -> DispatchStatus.ARRIVED_AT_ER to "Arrived at ER"
                            }

                            Button(
                                onClick = { onAdvanceTrip(activeDispatch, nextStatus) },
                                enabled = isOnDuty && !isUpdating && activeDispatch.statusEnum != DispatchStatus.ARRIVED_AT_ER,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("driver_advance_trip_button"),
                                shape = MaterialTheme.shapes.small,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (nextStatus == DispatchStatus.PATIENT_ONBOARDED) ParamedicAmber else ClinicalTeal,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocalHospital,
                                    contentDescription = nextLabel,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(nextLabel, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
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
private fun DutyToggleButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accentColor: Color,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(48.dp)
            .testTag(testTag),
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) accentColor.copy(alpha = 0.28f) else GridSurfaceLow,
            contentColor = if (selected) GridOnSurface else GridOnSurfaceMuted
        ),
        border = BorderStroke(1.dp, if (selected) accentColor else GridBorderStructural)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) accentColor else GridOnSurfaceMuted,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun DriverStageButton(
    label: String,
    selected: Boolean,
    accent: Color,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(48.dp)
            .testTag(testTag),
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) accent.copy(alpha = 0.28f) else GridSurfaceLow,
            contentColor = if (selected) GridOnSurface else GridOnSurfaceMuted
        ),
        border = BorderStroke(1.dp, if (selected) accent else GridBorderStructural)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

private fun computeDriverDistanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2.0) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
    val c = 2 * atan2(sqrt(a), sqrt(1 - a))
    return r * c
}

private fun computeBearingToDest(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val dLambda = Math.toRadians(lon2 - lon1)
    val y = sin(dLambda) * cos(phi2)
    val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
    val deg = Math.toDegrees(atan2(y, x))
    return ((deg + 360.0) % 360.0).toFloat()
}

private fun cardinalFromBearing(bearing: Float): String {
    val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    return dirs[((bearing + 22.5f) / 45f).toInt() % 8]
}
