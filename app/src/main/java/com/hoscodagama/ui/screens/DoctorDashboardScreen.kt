package com.hoscodagama.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hoscodagama.core.UiState
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.DispatchStatus
import com.hoscodagama.data.model.DoctorChatMessage
import com.hoscodagama.data.model.DutyStatus
import com.hoscodagama.data.model.HealthDocument
import com.hoscodagama.data.model.StaffMember
import com.hoscodagama.ui.components.RoleStatusBadge
import com.hoscodagama.ui.components.TacticalSectionHeader
import com.hoscodagama.ui.components.TriageSpineCard
import com.hoscodagama.ui.theme.CitizenAmethyst
import com.hoscodagama.ui.theme.ClinicalCyan
import com.hoscodagama.ui.theme.ClinicalTeal
import com.hoscodagama.ui.theme.DoctorTeal
import com.hoscodagama.ui.theme.GridBorderStructural
import com.hoscodagama.ui.theme.GridError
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

private val TRAUMA_BAY_OPTIONS = listOf("Bay 1", "Bay 2", "Bay 3", "Resus A")
private val DOCTOR_COPILOT_PROMPTS = listOf(
    "Differential diagnosis & stat ER workup",
    "Allergy, med interaction & contraindication check",
    "Interpret vitals & trauma bay readiness",
    "Review patient shared insurance & records"
)

@Composable
fun DoctorDashboardScreen(
    staffProfile: StaffMember,
    dispatchesState: UiState<List<DispatchRecord>>,
    onSetDutyStatus: (DutyStatus) -> Unit,
    onSaveClinicalRecord: (DispatchRecord, traumaBay: String, diagnosis: String, notes: String, verified: Boolean) -> Unit,
    onResolveDispatch: (DispatchRecord) -> Unit,
    doctorChatsByDispatch: Map<String, List<DoctorChatMessage>> = emptyMap(),
    doctorCopilotStreaming: Map<String, String> = emptyMap(),
    doctorCopilotBusyDispatchId: String? = null,
    sharedPortfolioByPatient: Map<String, List<HealthDocument>> = emptyMap(),
    onLoadPatientPortfolio: (patientUid: String) -> Unit = {},
    onSendDoctorAiMessage: (DispatchRecord, String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val allDispatches = (dispatchesState as? UiState.Success)?.data ?: emptyList()
    val activeDispatches = allDispatches.filter { !it.statusEnum.isTerminal }
    val incomingOnboarded = activeDispatches.filter {
        it.statusEnum.isOnboardedInTransit || it.statusEnum == DispatchStatus.ARRIVED_AT_ER
    }
    val awaitingPickup = activeDispatches.filter {
        !it.statusEnum.isOnboardedInTransit && it.statusEnum != DispatchStatus.ARRIVED_AT_ER
    }

    val pulseTransition = rememberInfiniteTransition(label = "ecgPulse")
    val heartScale by pulseTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "heartBeatScale"
    )

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
                .testTag("doctor_dashboard_list"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { Spacer(modifier = Modifier.height(4.dp)) }

            // Hospital Affiliation & Doctor Duty Banner
            item {
                TriageSpineCard(
                    spineColor = DoctorTeal,
                    containerColor = GridSurfaceContainer
                ) {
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
                                imageVector = Icons.Filled.LocalHospital,
                                contentDescription = "Affiliated Hospital",
                                tint = DoctorTeal,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = staffProfile.hospitalName.ifBlank { "Registered Hospital" },
                                    style = MaterialTheme.typography.titleLarge,
                                    color = GridOnSurface
                                )
                                Text(
                                    text = "Dr. ${staffProfile.displayName} · ${staffProfile.department.ifBlank { "Emergency Medicine" }}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ClinicalTeal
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

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DutyStatus.entries.forEach { status ->
                            val selected = staffProfile.dutyEnum == status
                            val color = when (status) {
                                DutyStatus.ON_DUTY -> ClinicalTeal
                                DutyStatus.PAUSED -> ParamedicAmber
                                DutyStatus.OFF_DUTY -> GridOnSurfaceMuted
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { onSetDutyStatus(status) },
                                label = { Text(status.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("doctor_duty_${status.name.lowercase()}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = color.copy(alpha = 0.24f),
                                    selectedLabelColor = GridOnSurface,
                                    containerColor = GridSurfaceLow,
                                    labelColor = GridOnSurfaceMuted
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = GridBorderStructural,
                                    selectedBorderColor = color
                                )
                            )
                        }
                    }
                }
            }

            // Summary KPI Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DoctorStatTile(
                        label = "INBOUND AMBULANCE",
                        value = "${incomingOnboarded.size}",
                        accent = ParamedicAmber,
                        modifier = Modifier.weight(1f)
                    )
                    DoctorStatTile(
                        label = "ACTIVE PATIENTS",
                        value = "${activeDispatches.size}",
                        accent = ClinicalTeal,
                        modifier = Modifier.weight(1f)
                    )
                    DoctorStatTile(
                        label = "CODE RED (P1)",
                        value = "${activeDispatches.count { it.triageLevel == "IMMEDIATE" }}",
                        accent = GridPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Section 1: Incoming Patients Onboarded to Ambulance with Live ETA
            item {
                TacticalSectionHeader(
                    title = "Incoming Ambulance-Onboarded Patients",
                    trailingTag = "${incomingOnboarded.size} IN TRANSIT",
                    trailingColor = ParamedicAmber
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
                            CircularProgressIndicator(color = ClinicalTeal)
                        }
                    }
                }
                is UiState.Error -> {
                    item {
                        TriageSpineCard(spineColor = GridPrimaryContainer) {
                            Text(
                                text = "Hospital Telemetry Error",
                                style = MaterialTheme.typography.titleMedium,
                                color = GridError
                            )
                            Text(
                                text = dispatchesState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = GridOnSurfaceMuted
                            )
                        }
                    }
                }
                is UiState.Success -> {
                    if (incomingOnboarded.isEmpty()) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                                color = GridSurfaceLow,
                                border = BorderStroke(1.dp, GridBorderStructural)
                            ) {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.LocalShipping,
                                        contentDescription = "No incoming onboarded ambulances",
                                        tint = GridOnSurfaceMuted,
                                        modifier = Modifier.size(26.dp)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "No Patients Currently Onboarded in Ambulance",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = GridOnSurface
                                    )
                                    Text(
                                        text = "When an ambulance driver at ${staffProfile.hospitalName} onboards a patient, their live heartbeat and estimated arrival time appear here.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = GridOnSurfaceMuted
                                    )
                                }
                            }
                        }
                    } else {
                        items(incomingOnboarded, key = { "in_${it.id}" }) { dispatch ->
                            DoctorPatientTelemetryCard(
                                dispatch = dispatch,
                                heartScale = heartScale,
                                isIncomingPriority = true,
                                sharedDocs = sharedPortfolioByPatient[dispatch.citizenUid],
                                chatMessages = doctorChatsByDispatch[dispatch.id].orEmpty(),
                                streamingReply = doctorCopilotStreaming[dispatch.id],
                                isCopilotBusy = doctorCopilotBusyDispatchId == dispatch.id,
                                onLoadPortfolio = { onLoadPatientPortfolio(dispatch.citizenUid) },
                                onSendDoctorAiMessage = { prompt -> onSendDoctorAiMessage(dispatch, prompt) },
                                onSaveClinicalRecord = { bay, diag, notes, verified ->
                                    onSaveClinicalRecord(dispatch, bay, diag, notes, verified)
                                },
                                onResolve = { onResolveDispatch(dispatch) }
                            )
                        }
                    }

                    // Section 2: All Other Hospital Dispatches & Patient Vitals
                    item {
                        TacticalSectionHeader(
                            title = "Hospital Patient Vitals & Dispatch Queue",
                            trailingTag = "${awaitingPickup.size} ACTIVE",
                            trailingColor = ClinicalCyan
                        )
                    }

                    if (awaitingPickup.isEmpty() && incomingOnboarded.isEmpty()) {
                        item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                                color = GridSurfaceLow,
                                border = BorderStroke(1.dp, GridBorderStructural)
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = "ER Clear",
                                        tint = ClinicalTeal,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "No active citizen dispatches assigned to ${staffProfile.hospitalName}.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = GridOnSurfaceMuted
                                    )
                                }
                            }
                        }
                    } else {
                        items(awaitingPickup, key = { "q_${it.id}" }) { dispatch ->
                            DoctorPatientTelemetryCard(
                                dispatch = dispatch,
                                heartScale = heartScale,
                                isIncomingPriority = false,
                                sharedDocs = sharedPortfolioByPatient[dispatch.citizenUid],
                                chatMessages = doctorChatsByDispatch[dispatch.id].orEmpty(),
                                streamingReply = doctorCopilotStreaming[dispatch.id],
                                isCopilotBusy = doctorCopilotBusyDispatchId == dispatch.id,
                                onLoadPortfolio = { onLoadPatientPortfolio(dispatch.citizenUid) },
                                onSendDoctorAiMessage = { prompt -> onSendDoctorAiMessage(dispatch, prompt) },
                                onSaveClinicalRecord = { bay, diag, notes, verified ->
                                    onSaveClinicalRecord(dispatch, bay, diag, notes, verified)
                                },
                                onResolve = { onResolveDispatch(dispatch) }
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun DoctorStatTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = GridSurfaceLow,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = GridOnSurfaceMuted
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = TelemetryLargeStyle,
                color = accent
            )
        }
    }
}

@Composable
private fun DoctorPatientTelemetryCard(
    dispatch: DispatchRecord,
    heartScale: Float,
    isIncomingPriority: Boolean,
    sharedDocs: List<HealthDocument>?,
    chatMessages: List<DoctorChatMessage>,
    streamingReply: String?,
    isCopilotBusy: Boolean,
    onLoadPortfolio: () -> Unit,
    onSendDoctorAiMessage: (String) -> Unit,
    onSaveClinicalRecord: (traumaBay: String, admittingDiagnosis: String, treatmentNotes: String, verified: Boolean) -> Unit,
    onResolve: () -> Unit
) {
    val spineColor = if (isIncomingPriority) ParamedicAmber else triageColor(dispatch.triageEnum)

    var selectedBay by remember(dispatch.id, dispatch.traumaBay) {
        mutableStateOf(dispatch.traumaBay.ifBlank { "Bay 1" })
    }
    var diagnosisText by remember(dispatch.id, dispatch.admittingDiagnosis) {
        mutableStateOf(dispatch.admittingDiagnosis.ifBlank { dispatch.categoryEnum.label })
    }
    var treatmentNotesText by remember(dispatch.id, dispatch.treatmentNotes) {
        mutableStateOf(dispatch.treatmentNotes)
    }
    var doctorPromptInput by remember(dispatch.id) { mutableStateOf("") }
    var copilotExpanded by remember(dispatch.id) { mutableStateOf(false) }

    TriageSpineCard(
        spineColor = spineColor,
        containerColor = if (isIncomingPriority) GridSurfaceContainerHigh else GridSurfaceContainer
    ) {
        // Header: Patient Name + Trauma Bay + Status + ETA
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = dispatch.citizenName,
                        style = MaterialTheme.typography.titleLarge,
                        color = GridOnSurface
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    RoleStatusBadge(
                        text = dispatch.bloodType,
                        accentColor = GridPrimaryContainer
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RoleStatusBadge(
                        text = selectedBay,
                        accentColor = ClinicalCyan
                    )
                    if (dispatch.treatmentNotesVerified) {
                        RoleStatusBadge(
                            text = "NOTES VERIFIED",
                            accentColor = ClinicalTeal
                        )
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${dispatch.categoryEnum.label} · ${dispatch.assignedUnit}",
                    style = MaterialTheme.typography.labelMedium,
                    color = GridOnSurfaceMuted
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                RoleStatusBadge(
                    text = dispatch.statusEnum.label,
                    accentColor = spineColor
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (dispatch.etaMinutes <= 0L) "AT ER" else "ETA ${dispatch.etaMinutes} MIN",
                    style = TelemetryLargeStyle,
                    color = if (isIncomingPriority) ParamedicAmber else ClinicalTeal
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Live Heartbeat & Vitals Telemetry Row
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = GridSurfaceLow,
            border = BorderStroke(1.dp, GridBorderStructural)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Favorite,
                        contentDescription = "Live Heartbeat BPM",
                        tint = GridPrimaryContainer,
                        modifier = Modifier
                            .size(22.dp)
                            .scale(heartScale)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "${dispatch.heartRateBpm} BPM",
                            style = TelemetryMediumStyle,
                            color = GridOnSurface
                        )
                        Text(
                            text = dispatch.rhythmStatus.ifBlank { "Sinus Rhythm" },
                            style = MaterialTheme.typography.labelSmall,
                            color = ClinicalTeal
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("SpO2", style = MaterialTheme.typography.labelSmall, color = GridOnSurfaceMuted)
                    Text(
                        text = "${dispatch.spo2Percent}%",
                        style = TelemetryMediumStyle,
                        color = ClinicalCyan
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("BP", style = MaterialTheme.typography.labelSmall, color = GridOnSurfaceMuted)
                    Text(
                        text = dispatch.bpText.ifBlank { "120/80" },
                        style = TelemetryTabularLabelStyle,
                        color = GridOnSurface
                    )
                }
            }
        }

        if (dispatch.allergies.isNotBlank() || dispatch.conditions.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Allergies: ${dispatch.allergies.ifBlank { "NKDA" }} · Conditions: ${dispatch.conditions.ifBlank { "None" }}",
                style = MaterialTheme.typography.labelMedium,
                color = CitizenAmethyst
            )
        }

        val physicianBrief = dispatch.doctorBrief.ifBlank { dispatch.handoffBrief }.ifBlank { dispatch.notes }
        if (physicianBrief.isNotBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.small,
                color = DoctorTeal.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, DoctorTeal.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "CLINICAL INTAKE BRIEF (ER PHYSICIAN)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = ClinicalTeal
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = physicianBrief,
                        style = MaterialTheme.typography.bodyMedium,
                        color = GridOnSurface
                    )
                }
            }
        }

        // Patient Shared Health Portfolio & Insurance Viewer
        Spacer(modifier = Modifier.height(8.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.small,
            color = GridSurfaceLow,
            border = BorderStroke(1.dp, GridBorderStructural)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Filled.FolderShared,
                            contentDescription = "Shared Health Portfolio",
                            tint = CitizenAmethyst,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(
                                text = "HEALTH PORTFOLIO (${dispatch.healthDocumentsCount} SHARED)",
                                style = MaterialTheme.typography.labelSmall,
                                color = CitizenAmethyst
                            )
                            if (dispatch.insuranceSummary.isNotBlank()) {
                                Text(
                                    text = "Insurance: ${dispatch.insuranceSummary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GridOnSurface
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = onLoadPortfolio,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("doctor_load_portfolio_${dispatch.id}"),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, CitizenAmethyst)
                    ) {
                        Text(
                            text = if (sharedDocs == null) "View Records" else "Refresh",
                            style = MaterialTheme.typography.labelSmall,
                            color = CitizenAmethyst
                        )
                    }
                }
                if (sharedDocs != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    if (sharedDocs.isEmpty()) {
                        Text(
                            text = "No shared documents uploaded by citizen yet.",
                            style = MaterialTheme.typography.labelSmall,
                            color = GridOnSurfaceMuted
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            sharedDocs.forEach { doc ->
                                val bmp = remember(doc.id, doc.thumbnailBase64) {
                                    if (doc.thumbnailBase64.isBlank()) null
                                    else runCatching {
                                        val b = Base64.decode(doc.thumbnailBase64, Base64.DEFAULT)
                                        BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()
                                    }.getOrNull()
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp,
                                            contentDescription = doc.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(MaterialTheme.shapes.extraSmall)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.Description,
                                            contentDescription = doc.categoryEnum.label,
                                            tint = CitizenAmethyst,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = "${doc.categoryEnum.label}: ${doc.title}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = GridOnSurface
                                        )
                                        if (doc.extractedNote.isNotBlank()) {
                                            Text(
                                                text = doc.extractedNote,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = GridOnSurfaceMuted
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Trauma Bay Assignment Selector
        Text(
            text = "TRAUMA BAY ASSIGNMENT",
            style = MaterialTheme.typography.labelSmall,
            color = GridOnSurfaceMuted
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TRAUMA_BAY_OPTIONS.forEach { bay ->
                val isSelected = selectedBay == bay
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        selectedBay = bay
                        onSaveClinicalRecord(bay, diagnosisText, treatmentNotesText, dispatch.treatmentNotesVerified)
                    },
                    label = { Text(bay, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("doctor_bay_${dispatch.id}_${bay.replace(" ", "_").lowercase()}"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ClinicalCyan.copy(alpha = 0.24f),
                        selectedLabelColor = GridOnSurface,
                        containerColor = GridSurfaceLow,
                        labelColor = GridOnSurfaceMuted
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = GridBorderStructural,
                        selectedBorderColor = ClinicalCyan
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Admitting Diagnosis & Treatment Notes Verification
        OutlinedTextField(
            value = diagnosisText,
            onValueChange = { diagnosisText = it },
            label = { Text("Admitting Diagnosis") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ClinicalTeal,
                unfocusedBorderColor = GridBorderStructural,
                focusedLabelColor = ClinicalTeal,
                unfocusedLabelColor = GridOnSurfaceMuted,
                focusedTextColor = GridOnSurface,
                unfocusedTextColor = GridOnSurface,
                focusedContainerColor = GridSurfaceLow,
                unfocusedContainerColor = GridSurfaceLow
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("doctor_diagnosis_${dispatch.id}")
        )

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = treatmentNotesText,
            onValueChange = { treatmentNotesText = it },
            label = { Text("Patient Treatment Notes") },
            placeholder = { Text("Enter clinical interventions, medications, and verification notes...") },
            minLines = 2,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ClinicalTeal,
                unfocusedBorderColor = GridBorderStructural,
                focusedLabelColor = ClinicalTeal,
                unfocusedLabelColor = GridOnSurfaceMuted,
                focusedTextColor = GridOnSurface,
                unfocusedTextColor = GridOnSurface,
                focusedContainerColor = GridSurfaceLow,
                unfocusedContainerColor = GridSurfaceLow
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("doctor_treatment_notes_${dispatch.id}")
        )

        if (dispatch.treatmentNotesVerified && dispatch.verifiedByDoctorName.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Verified by ${dispatch.verifiedByDoctorName}",
                style = MaterialTheme.typography.labelMedium,
                color = ClinicalTeal
            )
        }

        // ER Physician AI Clinical Copilot (Separate Physician-Only AI Context)
        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("doctor_copilot_panel_${dispatch.id}"),
            shape = MaterialTheme.shapes.small,
            color = GridSurfaceLow,
            border = BorderStroke(1.dp, ClinicalCyan.copy(alpha = 0.6f))
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = "ER Physician AI Copilot",
                            tint = ClinicalCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "ER PHYSICIAN AI COPILOT",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = ClinicalCyan
                        )
                    }
                    OutlinedButton(
                        onClick = { copilotExpanded = !copilotExpanded },
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("toggle_doctor_copilot_${dispatch.id}"),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, ClinicalCyan)
                    ) {
                        Text(
                            text = if (copilotExpanded) "Hide AI" else "Consult AI",
                            style = MaterialTheme.typography.labelSmall,
                            color = ClinicalCyan
                        )
                    }
                }

                if (copilotExpanded) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DOCTOR_COPILOT_PROMPTS.forEachIndexed { idx, quickPrompt ->
                            AssistChip(
                                onClick = { if (!isCopilotBusy) onSendDoctorAiMessage(quickPrompt) },
                                label = { Text(quickPrompt, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("doctor_quick_ai_${dispatch.id}_$idx"),
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = GridSurfaceContainer,
                                    labelColor = GridOnSurface
                                ),
                                border = AssistChipDefaults.assistChipBorder(
                                    enabled = true,
                                    borderColor = GridBorderStructural
                                )
                            )
                        }
                    }

                    if (chatMessages.isNotEmpty() || streamingReply != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            chatMessages.forEach { msg ->
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.small,
                                    color = if (msg.isDoctor) ClinicalCyan.copy(alpha = 0.14f) else GridSurfaceContainer,
                                    border = BorderStroke(1.dp, GridBorderStructural)
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(
                                            text = if (msg.isDoctor) "ATTENDING PHYSICIAN" else "CLINICAL COPILOT",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (msg.isDoctor) ClinicalCyan else ClinicalTeal
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = msg.text,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = GridOnSurface
                                        )
                                    }
                                }
                            }
                            if (!streamingReply.isNullOrBlank()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.small,
                                    color = GridSurfaceContainer,
                                    border = BorderStroke(1.dp, ClinicalTeal)
                                ) {
                                    Column(modifier = Modifier.padding(8.dp)) {
                                        Text(
                                            text = "CLINICAL COPILOT (STREAMING)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ClinicalTeal
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = streamingReply,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = GridOnSurface
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = doctorPromptInput,
                            onValueChange = { doctorPromptInput = it.take(600) },
                            placeholder = { Text("Ask AI about labs, differential, meds, records...") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ClinicalCyan,
                                unfocusedBorderColor = GridBorderStructural,
                                focusedTextColor = GridOnSurface,
                                unfocusedTextColor = GridOnSurface,
                                focusedContainerColor = GridSurfaceContainer,
                                unfocusedContainerColor = GridSurfaceContainer
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("doctor_copilot_input_${dispatch.id}")
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = {
                                val text = doctorPromptInput.trim()
                                if (text.isNotEmpty() && !isCopilotBusy) {
                                    doctorPromptInput = ""
                                    onSendDoctorAiMessage(text)
                                }
                            },
                            enabled = doctorPromptInput.isNotBlank() && !isCopilotBusy,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("doctor_copilot_send_${dispatch.id}")
                        ) {
                            if (isCopilotBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = ClinicalCyan,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Ask Clinical Copilot",
                                    tint = ClinicalCyan
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = GridBorderStructural)
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    onSaveClinicalRecord(selectedBay, diagnosisText, treatmentNotesText, true)
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("doctor_verify_notes_${dispatch.id}"),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClinicalTeal,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.Verified,
                    contentDescription = "Verify Treatment Notes",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (dispatch.treatmentNotesVerified) "Update Verified" else "Verify Notes",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedButton(
                onClick = onResolve,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("doctor_resolve_${dispatch.id}"),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, ClinicalCyan)
            ) {
                Icon(
                    imageVector = Icons.Filled.MonitorHeart,
                    contentDescription = "Complete ER Intake",
                    tint = ClinicalCyan,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Complete Intake",
                    style = MaterialTheme.typography.labelMedium,
                    color = ClinicalCyan,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
