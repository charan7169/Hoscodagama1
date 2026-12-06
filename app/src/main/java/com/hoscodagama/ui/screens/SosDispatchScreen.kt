package com.hoscodagama.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hoscodagama.core.AiTaskState
import com.hoscodagama.core.UiState
import com.hoscodagama.data.model.AiTriageAssessment
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.Hospital
import com.hoscodagama.data.model.IncidentCategory
import com.hoscodagama.data.model.TriageLevel
import com.hoscodagama.ui.components.EmergencyHoldButton
import com.hoscodagama.ui.components.MedGridTextField
import com.hoscodagama.ui.components.RoleStatusBadge
import com.hoscodagama.ui.components.TacticalSectionHeader
import com.hoscodagama.ui.components.TriageSpineCard
import com.hoscodagama.ui.theme.ClinicalCyan
import com.hoscodagama.ui.theme.ClinicalTeal
import com.hoscodagama.ui.theme.GridBorderStructural
import com.hoscodagama.ui.theme.GridError
import com.hoscodagama.ui.theme.GridErrorContainer
import com.hoscodagama.ui.theme.GridOnErrorContainer
import com.hoscodagama.ui.theme.GridOnSurface
import com.hoscodagama.ui.theme.GridOnSurfaceMuted
import com.hoscodagama.ui.theme.GridPrimaryContainer
import com.hoscodagama.ui.theme.GridSurfaceContainer
import com.hoscodagama.ui.theme.GridSurfaceContainerHigh
import com.hoscodagama.ui.theme.GridSurfaceLow
import com.hoscodagama.ui.theme.ParamedicAmber
import com.hoscodagama.ui.theme.TelemetryLargeStyle
import com.hoscodagama.ui.theme.TelemetryMediumStyle
import com.hoscodagama.ui.theme.TelemetryTabularLabelStyle
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun SosDispatchScreen(
    dispatchesState: UiState<List<DispatchRecord>>,
    hospitals: List<Hospital>,
    selectedHospitalId: String?,
    selectedCategory: IncidentCategory,
    selectedTriageLevel: TriageLevel,
    dispatchNotes: String,
    liveHeartRate: Long,
    liveSpo2: Long,
    isDispatching: Boolean,
    aiAssessmentState: AiTaskState<AiTriageAssessment>,
    hospitalAlertState: AiTaskState<String>,
    currentLocation: Pair<Double, Double>,
    isLiveGps: Boolean,
    onSelectHospital: (String) -> Unit,
    onSelectCategory: (IncidentCategory) -> Unit,
    onSelectTriageLevel: (TriageLevel) -> Unit,
    onNotesChange: (String) -> Unit,
    onAdjustVitals: (hrDelta: Long, spo2Delta: Long) -> Unit,
    onSyncVitalsToDispatch: (DispatchRecord) -> Unit,
    onRunAiTriage: () -> Unit,
    onSendAssessmentToHospital: (AiTriageAssessment) -> Unit,
    onConfirmSosHold: () -> Unit,
    onCancelDispatch: (DispatchRecord) -> Unit,
    onOpenMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        val dispatches = (dispatchesState as? UiState.Success)?.data ?: emptyList()
        val activeDispatch = dispatches.firstOrNull { !it.statusEnum.isTerminal }

        LazyColumn(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item { Spacer(modifier = Modifier.height(4.dp)) }

            // Active Dispatch Card
            if (activeDispatch != null) {
                item(key = "active_${activeDispatch.id}") {
                    ActiveDispatchCard(
                        dispatch = activeDispatch,
                        onSyncVitals = { onSyncVitalsToDispatch(activeDispatch) },
                        onCancel = { onCancelDispatch(activeDispatch) },
                        onOpenMap = onOpenMap
                    )
                }
            }

            // Emergency Dispatch Control Card
            item {
                TriageSpineCard(
                    spineColor = triageColor(selectedTriageLevel),
                    containerColor = GridSurfaceContainer
                ) {
                    TacticalSectionHeader(
                        title = "Emergency Dispatch Console",
                        trailingTag = selectedTriageLevel.priorityCode,
                        trailingColor = triageColor(selectedTriageLevel)
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    // GPS Coordinate Readout
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.LocationOn,
                                contentDescription = "GPS Coordinates",
                                tint = if (isLiveGps) ClinicalTeal else ParamedicAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%s: %.4f, %.4f",
                                    if (isLiveGps) "LIVE GPS" else "SECTOR FIX",
                                    currentLocation.first,
                                    currentLocation.second
                                ),
                                style = TelemetryTabularLabelStyle,
                                color = if (isLiveGps) ClinicalTeal else GridOnSurfaceMuted
                            )
                        }
                        RoleStatusBadge(
                            text = selectedCategory.defaultUnit,
                            accentColor = ClinicalCyan
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Registered Hospital Target Selector
                    Text(
                        text = "DESTINATION HOSPITAL (SHARED WEB REGISTRY)",
                        style = MaterialTheme.typography.labelMedium,
                        color = GridOnSurfaceMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (hospitals.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = GridSurfaceLow,
                            border = BorderStroke(1.dp, GridBorderStructural)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocalHospital,
                                    contentDescription = "Default ER Routing",
                                    tint = ClinicalTeal,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Nearest Grid ER (Auto-routes once hospitals are added in Web Admin)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = GridOnSurfaceMuted
                                )
                            }
                        }
                    } else {
                        val effectiveSelected = selectedHospitalId ?: (hospitals.first().hospitalId.ifBlank { hospitals.first().id })
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            hospitals.forEach { hospital ->
                                val hId = hospital.hospitalId.ifBlank { hospital.id }
                                val selected = hId == effectiveSelected
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectHospital(hId) },
                                    label = {
                                        Text(
                                            text = "${hospital.name} (ER ${hospital.erWaitMinutes}m)",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    modifier = Modifier.testTag("hospital_chip_$hId"),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = ClinicalTeal.copy(alpha = 0.25f),
                                        selectedLabelColor = GridOnSurface,
                                        containerColor = GridSurfaceLow,
                                        labelColor = GridOnSurfaceMuted
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = GridBorderStructural,
                                        selectedBorderColor = ClinicalTeal
                                    )
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "INCIDENT CATEGORY",
                        style = MaterialTheme.typography.labelMedium,
                        color = GridOnSurfaceMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IncidentCategory.entries.forEach { cat ->
                            val selected = cat == selectedCategory
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectCategory(cat) },
                                label = { Text(cat.label, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.testTag("category_chip_${cat.name.lowercase()}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ClinicalCyan.copy(alpha = 0.25f),
                                    selectedLabelColor = GridOnSurface,
                                    containerColor = GridSurfaceLow,
                                    labelColor = GridOnSurfaceMuted
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = GridBorderStructural,
                                    selectedBorderColor = ClinicalCyan
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "TRIAGE PRIORITY",
                        style = MaterialTheme.typography.labelMedium,
                        color = GridOnSurfaceMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TriageLevel.entries.forEach { level ->
                            val selected = level == selectedTriageLevel
                            val levelColor = triageColor(level)
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectTriageLevel(level) },
                                label = {
                                    Text(
                                        text = level.priorityCode,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("triage_chip_${level.name.lowercase()}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = levelColor.copy(alpha = 0.25f),
                                    selectedLabelColor = GridOnSurface,
                                    containerColor = GridSurfaceLow,
                                    labelColor = GridOnSurfaceMuted
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = GridBorderStructural,
                                    selectedBorderColor = levelColor
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Live Citizen Vitals Transmitter for Hospital Doctors
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = GridSurfaceLow,
                        border = BorderStroke(1.dp, GridBorderStructural)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Filled.Favorite,
                                    contentDescription = "Heart Rate Telemetry",
                                    tint = GridPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "$liveHeartRate BPM",
                                    style = TelemetryMediumStyle,
                                    color = GridOnSurface
                                )
                                IconButton(onClick = { onAdjustVitals(-5L, 0L) }) {
                                    Icon(Icons.Filled.Remove, contentDescription = "Decrease HR", tint = GridOnSurfaceMuted)
                                }
                                IconButton(onClick = { onAdjustVitals(5L, 0L) }) {
                                    Icon(Icons.Filled.Add, contentDescription = "Increase HR", tint = ClinicalTeal)
                                }
                            }
                            Text(
                                text = "SpO2 $liveSpo2%",
                                style = TelemetryTabularLabelStyle,
                                color = ClinicalCyan
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    MedGridTextField(
                        value = dispatchNotes,
                        onValueChange = onNotesChange,
                        label = "Symptoms / Scene Telemetry",
                        placeholder = "Describe symptoms, consciousness, breathing, or hazards...",
                        singleLine = false,
                        minLines = 3,
                        testTagName = "dispatch_notes_input"
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    OutlinedButton(
                        onClick = onRunAiTriage,
                        enabled = aiAssessmentState !is AiTaskState.Loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("gemini_triage_button"),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, ClinicalCyan),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = ClinicalCyan.copy(alpha = 0.12f),
                            contentColor = GridOnSurface
                        )
                    ) {
                        if (aiAssessmentState is AiTaskState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = ClinicalCyan,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "GEMINI ANALYZING WITH RAG...",
                                style = MaterialTheme.typography.labelLarge
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = "Gemini AI Triage",
                                tint = ClinicalCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "AI SYMPTOM TRIAGE & FIRST AID",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    when (aiAssessmentState) {
                        is AiTaskState.Success -> {
                            Spacer(modifier = Modifier.height(12.dp))
                            AiAssessmentPanel(
                                assessment = aiAssessmentState.data,
                                hospitalAlertState = hospitalAlertState,
                                onSendToHospital = { onSendAssessmentToHospital(aiAssessmentState.data) }
                            )
                        }
                        is AiTaskState.Error -> {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = GridErrorContainer,
                                border = BorderStroke(1.dp, GridError)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ErrorOutline,
                                        contentDescription = "Triage Error",
                                        tint = GridOnErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = aiAssessmentState.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = GridOnErrorContainer
                                    )
                                }
                            }
                        }
                        else -> Unit
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = onConfirmSosHold,
                        enabled = !isDispatching,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("request_ambulance_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = GridPrimaryContainer,
                            contentColor = Color.White,
                            disabledContainerColor = GridPrimaryContainer.copy(alpha = 0.5f),
                            disabledContentColor = Color.White.copy(alpha = 0.7f)
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LocalShipping,
                            contentDescription = "Request Emergency Ambulance",
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isDispatching) "DISPATCHING AMBULANCE..." else "REQUEST EMERGENCY AMBULANCE",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    EmergencyHoldButton(
                        isDispatching = isDispatching,
                        onConfirmedHold = onConfirmSosHold
                    )
                }
            }

            item {
                TacticalSectionHeader(
                    title = "Dispatch Log",
                    trailingTag = "${dispatches.size} RECORDED",
                    trailingColor = GridOnSurfaceMuted
                )
            }

            when (dispatchesState) {
                is UiState.Loading -> {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = ClinicalCyan)
                        }
                    }
                }
                is UiState.Error -> {
                    item {
                        TriageSpineCard(spineColor = GridPrimaryContainer) {
                            Text(
                                text = "Dispatch Log Error",
                                style = MaterialTheme.typography.titleMedium,
                                color = GridError
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = dispatchesState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = GridOnSurfaceMuted
                            )
                        }
                    }
                }
                is UiState.Success -> {
                    if (dispatches.isEmpty()) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                                color = GridSurfaceLow,
                                border = BorderStroke(1.dp, GridBorderStructural)
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = "No active dispatches",
                                        tint = ClinicalTeal,
                                        modifier = Modifier.size(28.dp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "Grid Standby — No Active Dispatches",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = GridOnSurface
                                    )
                                    Text(
                                        text = "Use AI Triage above or hold the SOS button for 2 seconds during an emergency.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = GridOnSurfaceMuted
                                    )
                                }
                            }
                        }
                    } else {
                        items(dispatches, key = { it.id }) { dispatch ->
                            DispatchHistoryRow(dispatch = dispatch)
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun ActiveDispatchCard(
    dispatch: DispatchRecord,
    onSyncVitals: () -> Unit,
    onCancel: () -> Unit,
    onOpenMap: () -> Unit
) {
    var elapsedSeconds by remember(dispatch.id, dispatch.createdAt) {
        val startMs = dispatch.createdAt?.toDate()?.time ?: System.currentTimeMillis()
        mutableLongStateOf(((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L))
    }

    LaunchedEffect(dispatch.id) {
        while (true) {
            delay(1000L)
            val startMs = dispatch.createdAt?.toDate()?.time ?: System.currentTimeMillis()
            elapsedSeconds = ((System.currentTimeMillis() - startMs) / 1000L).coerceAtLeast(0L)
        }
    }

    val minutes = elapsedSeconds / 60L
    val seconds = elapsedSeconds % 60L
    val elapsedFormatted = String.format(Locale.US, "%02d:%02d", minutes, seconds)

    TriageSpineCard(
        spineColor = GridPrimaryContainer,
        containerColor = GridSurfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoleStatusBadge(
                    text = dispatch.statusEnum.label,
                    accentColor = GridPrimaryContainer
                )
                Spacer(modifier = Modifier.width(8.dp))
                RoleStatusBadge(
                    text = dispatch.triageEnum.priorityCode,
                    accentColor = triageColor(dispatch.triageEnum)
                )
            }
            Text(
                text = "T+$elapsedFormatted",
                style = TelemetryMediumStyle,
                color = GridPrimaryContainer
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "${dispatch.categoryEnum.label} -> ${dispatch.hospitalName}",
            style = MaterialTheme.typography.titleLarge,
            color = GridOnSurface
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "LIVE CAD UNIT TRACKING · VITALS",
                    style = MaterialTheme.typography.labelSmall,
                    color = GridOnSurfaceMuted
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.LocalShipping,
                        contentDescription = "Assigned Ambulance Unit",
                        tint = ParamedicAmber,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${dispatch.assignedUnit} · ${dispatch.heartRateBpm} BPM",
                        style = MaterialTheme.typography.titleMedium,
                        color = ParamedicAmber
                    )
                }
                Text(
                    text = String.format(
                        Locale.US,
                        "CAD GPS %.4f, %.4f · Pickup: %s",
                        dispatch.driverLat,
                        dispatch.driverLng,
                        dispatch.displayPickupAddress
                    ),
                    style = TelemetryTabularLabelStyle,
                    color = ClinicalCyan
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "EST. ARRIVAL",
                    style = MaterialTheme.typography.labelSmall,
                    color = GridOnSurfaceMuted
                )
                Text(
                    text = if (dispatch.etaMinutes <= 0L) "ARRIVED" else "${dispatch.etaMinutes} MIN",
                    style = TelemetryLargeStyle,
                    color = ClinicalTeal
                )
            }
        }

        if (dispatch.traumaBay.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Assigned ER Bay: ${dispatch.traumaBay}",
                style = MaterialTheme.typography.labelMedium,
                color = ClinicalTeal
            )
        }

        if (dispatch.notes.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = dispatch.notes,
                style = MaterialTheme.typography.bodyMedium,
                color = GridOnSurface
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        HorizontalDivider(color = GridBorderStructural)
        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onSyncVitals,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("sync_vitals_button"),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClinicalTeal,
                    contentColor = Color.White
                )
            ) {
                Text("Transmit Heartbeat", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onOpenMap,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("track_unit_map_button"),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ClinicalCyan)
            ) {
                Text("Map", style = MaterialTheme.typography.labelMedium, color = ClinicalCyan)
            }
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("cancel_dispatch_button"),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, Color(0xFF5C403C))
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Cancel dispatch",
                    tint = GridOnSurfaceMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun AiAssessmentPanel(
    assessment: AiTriageAssessment,
    hospitalAlertState: AiTaskState<String>,
    onSendToHospital: () -> Unit
) {
    val accent = triageColor(assessment.triageLevel)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_assessment_panel"),
        shape = MaterialTheme.shapes.medium,
        color = GridSurfaceLow,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.7f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "GEMINI RAG TRIAGE RECOMMENDATION",
                    style = MaterialTheme.typography.labelSmall,
                    color = ClinicalCyan
                )
                RoleStatusBadge(
                    text = assessment.triageLevel.label,
                    accentColor = accent
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = assessment.headline,
                style = MaterialTheme.typography.titleMedium,
                color = GridOnSurface
            )
            Spacer(modifier = Modifier.height(6.dp))
            assessment.immediateSteps.forEachIndexed { idx, step ->
                Text(
                    text = "${idx + 1}. $step",
                    style = MaterialTheme.typography.bodyMedium,
                    color = GridOnSurfaceMuted,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "EMS Note: ${assessment.responderSummary}",
                style = MaterialTheme.typography.labelMedium,
                color = ClinicalTeal
            )
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onSendToHospital,
                enabled = hospitalAlertState !is AiTaskState.Loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("send_assessment_to_hospital_button"),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ClinicalTeal)
            ) {
                Icon(
                    imageVector = Icons.Filled.LocalHospital,
                    contentDescription = "Send Triage to Hospital Web App",
                    tint = ClinicalTeal,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (hospitalAlertState is AiTaskState.Loading) {
                        "TRANSMITTING TO HOSPITAL WEB APP..."
                    } else {
                        "SEND TRIAGE TO HOSPITAL WEB APP"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = ClinicalTeal,
                    fontWeight = FontWeight.Bold
                )
            }
            if (hospitalAlertState is AiTaskState.Success) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = hospitalAlertState.data,
                    style = MaterialTheme.typography.labelSmall,
                    color = ClinicalTeal
                )
            } else if (hospitalAlertState is AiTaskState.Error) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = hospitalAlertState.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = GridError
                )
            }
        }
    }
}

@Composable
private fun DispatchHistoryRow(dispatch: DispatchRecord) {
    val accent = when {
        dispatch.statusEnum.isTerminal -> ClinicalTeal
        else -> triageColor(dispatch.triageEnum)
    }
    TriageSpineCard(spineColor = accent, containerColor = GridSurfaceLow) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${dispatch.categoryEnum.label} · ${dispatch.hospitalName}",
                style = MaterialTheme.typography.titleMedium,
                color = GridOnSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            RoleStatusBadge(
                text = dispatch.statusEnum.label,
                accentColor = accent
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${dispatch.assignedUnit} · HR ${dispatch.heartRateBpm} BPM · ETA ${dispatch.etaMinutes}m",
            style = TelemetryTabularLabelStyle,
            color = GridOnSurfaceMuted
        )
    }
}

fun triageColor(level: TriageLevel): Color = when (level) {
    TriageLevel.IMMEDIATE -> GridPrimaryContainer
    TriageLevel.URGENT -> ParamedicAmber
    TriageLevel.MINIMAL -> ClinicalTeal
}
