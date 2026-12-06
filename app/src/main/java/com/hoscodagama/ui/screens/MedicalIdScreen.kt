package com.hoscodagama.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hoscodagama.core.AiTaskState
import com.hoscodagama.core.UiState
import com.hoscodagama.data.model.BLOOD_TYPE_OPTIONS
import com.hoscodagama.data.model.HealthDocument
import com.hoscodagama.data.model.HealthDocumentCategory
import com.hoscodagama.data.model.UserProfile
import com.hoscodagama.ui.components.MedGridTextField
import com.hoscodagama.ui.components.RoleStatusBadge
import com.hoscodagama.ui.components.TacticalSectionHeader
import com.hoscodagama.ui.components.TriageSpineCard
import com.hoscodagama.ui.theme.CitizenAmethyst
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
import com.hoscodagama.ui.theme.GridSurfaceLow
import com.hoscodagama.ui.theme.ParamedicAmber

@Composable
fun MedicalIdScreen(
    profileState: UiState<UserProfile?>,
    isSavingProfile: Boolean,
    sbarBriefState: AiTaskState<String>,
    onSaveProfile: (
        displayName: String,
        bloodType: String,
        allergies: String,
        medications: String,
        conditions: String,
        emergencyContactName: String,
        emergencyContactPhone: String,
        organDonor: Boolean
    ) -> Unit,
    onGenerateSbarBrief: () -> Unit,
    healthDocumentsState: UiState<List<HealthDocument>> = UiState.Success(emptyList()),
    isUploadingDocuments: Boolean = false,
    onAttachPortfolioUris: (
        uris: List<Uri>,
        category: HealthDocumentCategory,
        note: String,
        sharedWithHospitals: Boolean
    ) -> Unit = { _, _, _, _ -> },
    onToggleDocumentSharing: (HealthDocument) -> Unit = {},
    onDeleteDocument: (HealthDocument) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val profile = (profileState as? UiState.Success)?.data
    val healthDocuments = (healthDocumentsState as? UiState.Success)?.data ?: emptyList()

    var displayName by rememberSaveable { mutableStateOf("") }
    var bloodType by rememberSaveable { mutableStateOf("UNKNOWN") }
    var allergies by rememberSaveable { mutableStateOf("") }
    var medications by rememberSaveable { mutableStateOf("") }
    var conditions by rememberSaveable { mutableStateOf("") }
    var emergencyContactName by rememberSaveable { mutableStateOf("") }
    var emergencyContactPhone by rememberSaveable { mutableStateOf("") }
    var organDonor by rememberSaveable { mutableStateOf(false) }
    var initializedForUid by rememberSaveable { mutableStateOf("") }
    var lastSyncedProfileSeconds by rememberSaveable { mutableStateOf(-1L) }
    var nameError by rememberSaveable { mutableStateOf<String?>(null) }

    val profileUpdatedSeconds = profile?.updatedAt?.seconds ?: 0L
    LaunchedEffect(profile?.userId, profileUpdatedSeconds) {
        if (profile != null && (initializedForUid != profile.userId || profileUpdatedSeconds > lastSyncedProfileSeconds)) {
            initializedForUid = profile.userId
            lastSyncedProfileSeconds = profileUpdatedSeconds
            displayName = profile.displayName
            bloodType = profile.bloodType
            allergies = profile.allergies
            medications = profile.medications
            conditions = profile.conditions
            emergencyContactName = profile.emergencyContactName
            emergencyContactPhone = profile.emergencyContactPhone
            organDonor = profile.organDonor
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (profileState is UiState.Loading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = ClinicalTeal)
                }
            } else if (profileState is UiState.Error) {
                TriageSpineCard(spineColor = GridPrimaryContainer) {
                    Text(
                        text = "Medical ID Sync Error",
                        style = MaterialTheme.typography.titleMedium,
                        color = GridError
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = profileState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = GridOnSurfaceMuted
                    )
                }
            } else {
                // Gemini SBAR Clinical Handoff Brief Card
                TriageSpineCard(
                    spineColor = ClinicalCyan,
                    containerColor = GridSurfaceContainer
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = "Gemini SBAR Brief",
                                tint = ClinicalCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Responder SBAR Handoff Brief",
                                style = MaterialTheme.typography.titleMedium,
                                color = GridOnSurface
                            )
                        }
                        RoleStatusBadge(text = "GEMINI AI", accentColor = ClinicalCyan)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    val displayedBrief = when (sbarBriefState) {
                        is AiTaskState.Success -> sbarBriefState.data
                        else -> profile?.handoffBrief.orEmpty()
                    }

                    if (displayedBrief.isNotBlank()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sbar_brief_card"),
                            shape = MaterialTheme.shapes.small,
                            color = GridSurfaceLow,
                            border = BorderStroke(1.dp, GridBorderStructural)
                        ) {
                            Text(
                                text = displayedBrief,
                                style = MaterialTheme.typography.bodyMedium,
                                color = GridOnSurface,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    } else {
                        Text(
                            text = "Generate a concise Situation-Background-Assessment-Recommendation handoff sheet for paramedics from your Medical ID.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = GridOnSurfaceMuted
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    if (sbarBriefState is AiTaskState.Error) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp),
                            shape = MaterialTheme.shapes.small,
                            color = GridErrorContainer,
                            border = BorderStroke(1.dp, GridError)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ErrorOutline,
                                    contentDescription = "SBAR Error",
                                    tint = GridOnErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = sbarBriefState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = GridOnErrorContainer
                                )
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = onGenerateSbarBrief,
                        enabled = sbarBriefState !is AiTaskState.Loading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("generate_sbar_button"),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, ClinicalCyan)
                    ) {
                        if (sbarBriefState is AiTaskState.Loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = ClinicalCyan,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("GENERATING SBAR BRIEF...", style = MaterialTheme.typography.labelLarge)
                        } else {
                            Text(
                                text = "GENERATE RESPONDER SBAR BRIEF",
                                style = MaterialTheme.typography.labelLarge,
                                color = ClinicalCyan
                            )
                        }
                    }
                }

                // Medical ID Vault Form
                TriageSpineCard(
                    spineColor = ClinicalTeal,
                    containerColor = GridSurfaceContainer
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Badge,
                                contentDescription = "Citizen Medical ID",
                                tint = CitizenAmethyst,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Citizen Medical ID Vault",
                                style = MaterialTheme.typography.titleLarge,
                                color = GridOnSurface
                            )
                        }
                        RoleStatusBadge(text = bloodType, accentColor = GridPrimaryContainer)
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    MedGridTextField(
                        value = displayName,
                        onValueChange = {
                            displayName = it.take(80)
                            nameError = null
                        },
                        label = "Full Legal Name",
                        placeholder = "Jane Doe",
                        errorText = nameError,
                        testTagName = "medical_id_name_input"
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    TacticalSectionHeader(title = "Blood Type")
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BLOOD_TYPE_OPTIONS.forEach { bt ->
                            val selected = bt == bloodType
                            FilterChip(
                                selected = selected,
                                onClick = { bloodType = bt },
                                label = { Text(bt, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.testTag("blood_type_${bt.replace("+", "pos").replace("-", "neg")}"),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = GridPrimaryContainer.copy(alpha = 0.25f),
                                    selectedLabelColor = GridOnSurface,
                                    containerColor = GridSurfaceLow,
                                    labelColor = GridOnSurfaceMuted
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = GridBorderStructural,
                                    selectedBorderColor = GridPrimaryContainer
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    MedGridTextField(
                        value = allergies,
                        onValueChange = { allergies = it.take(300) },
                        label = "Allergies",
                        placeholder = "Penicillin, Peanuts, Latex (or NKDA)",
                        singleLine = false,
                        minLines = 2,
                        testTagName = "medical_id_allergies_input"
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    MedGridTextField(
                        value = medications,
                        onValueChange = { medications = it.take(300) },
                        label = "Active Medications",
                        placeholder = "Epinephrine auto-injector, Albuterol...",
                        singleLine = false,
                        minLines = 2,
                        testTagName = "medical_id_meds_input"
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    MedGridTextField(
                        value = conditions,
                        onValueChange = { conditions = it.take(300) },
                        label = "Chronic Conditions",
                        placeholder = "Asthma, Type 1 Diabetes, Hypertension...",
                        singleLine = false,
                        minLines = 2,
                        testTagName = "medical_id_conditions_input"
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    MedGridTextField(
                        value = emergencyContactName,
                        onValueChange = { emergencyContactName = it.take(80) },
                        label = "Emergency Contact Name",
                        placeholder = "Primary contact person",
                        testTagName = "medical_id_contact_name_input"
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    MedGridTextField(
                        value = emergencyContactPhone,
                        onValueChange = { emergencyContactPhone = it.take(30) },
                        label = "Emergency Contact Phone",
                        placeholder = "+1-555-0199",
                        testTagName = "medical_id_contact_phone_input"
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "ORGAN DONOR DESIGNATION",
                                style = MaterialTheme.typography.labelMedium,
                                color = GridOnSurface
                            )
                            Text(
                                text = "Visible to trauma team on handoff",
                                style = MaterialTheme.typography.labelMedium,
                                color = GridOnSurfaceMuted
                            )
                        }
                        Switch(
                            checked = organDonor,
                            onCheckedChange = { organDonor = it },
                            modifier = Modifier.testTag("organ_donor_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = ClinicalTeal
                            )
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = {
                            if (displayName.trim().isBlank()) {
                                nameError = "Full legal name is required"
                            } else {
                                onSaveProfile(
                                    displayName,
                                    bloodType,
                                    allergies,
                                    medications,
                                    conditions,
                                    emergencyContactName,
                                    emergencyContactPhone,
                                    organDonor
                                )
                            }
                        },
                        enabled = !isSavingProfile,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("save_medical_id_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ClinicalTeal,
                            contentColor = Color.White
                        )
                    ) {
                        if (isSavingProfile) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("SAVING TO VAULT...", style = MaterialTheme.typography.labelLarge)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Save,
                                contentDescription = "Save Medical ID",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "SAVE CITIZEN MEDICAL ID",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Health Portfolio & Insurance Documents (Unlimited Photos & Files, Shareable with Hospitals)
                HealthPortfolioSection(
                    documentsState = healthDocumentsState,
                    documents = healthDocuments,
                    isUploading = isUploadingDocuments,
                    onAttachUris = onAttachPortfolioUris,
                    onToggleSharing = onToggleDocumentSharing,
                    onDelete = onDeleteDocument,
                    onOpenDocument = { doc ->
                        if (doc.localUri.isNotBlank()) {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(doc.localUri), doc.mimeType.ifBlank { "*/*" })
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(intent) }
                        }
                    }
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun HealthPortfolioSection(
    documentsState: UiState<List<HealthDocument>>,
    documents: List<HealthDocument>,
    isUploading: Boolean,
    onAttachUris: (List<Uri>, HealthDocumentCategory, String, Boolean) -> Unit,
    onToggleSharing: (HealthDocument) -> Unit,
    onDelete: (HealthDocument) -> Unit,
    onOpenDocument: (HealthDocument) -> Unit
) {
    var selectedDocCategory by rememberSaveable { mutableStateOf(HealthDocumentCategory.INSURANCE) }
    var docNote by rememberSaveable { mutableStateOf("") }
    var shareWithEr by rememberSaveable { mutableStateOf(true) }

    val multiPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAttachUris(uris, selectedDocCategory, docNote, shareWithEr)
            docNote = ""
        }
    }

    val multiDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAttachUris(uris, selectedDocCategory, docNote, shareWithEr)
            docNote = ""
        }
    }

    TriageSpineCard(
        spineColor = CitizenAmethyst,
        containerColor = GridSurfaceContainer,
        modifier = Modifier.testTag("health_portfolio_section")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Filled.FolderShared,
                    contentDescription = "Health Portfolio",
                    tint = CitizenAmethyst,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Health Portfolio & Documents",
                        style = MaterialTheme.typography.titleLarge,
                        color = GridOnSurface
                    )
                    Text(
                        text = "Unlimited insurance cards, labs, prescriptions & medical photos",
                        style = MaterialTheme.typography.labelSmall,
                        color = GridOnSurfaceMuted
                    )
                }
            }
            RoleStatusBadge(
                text = "${documents.size} FILES",
                accentColor = CitizenAmethyst
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "DOCUMENT TYPE",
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
            HealthDocumentCategory.entries.forEach { cat ->
                val selected = selectedDocCategory == cat
                FilterChip(
                    selected = selected,
                    onClick = { selectedDocCategory = cat },
                    label = { Text(cat.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("doc_cat_${cat.name.lowercase()}"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CitizenAmethyst.copy(alpha = 0.25f),
                        selectedLabelColor = GridOnSurface,
                        containerColor = GridSurfaceLow,
                        labelColor = GridOnSurfaceMuted
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = GridBorderStructural,
                        selectedBorderColor = CitizenAmethyst
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        MedGridTextField(
            value = docNote,
            onValueChange = { docNote = it.take(300) },
            label = "Document Summary / Policy Note (Optional)",
            placeholder = "e.g., BlueCross Policy #88321 or Discharge summary 2026...",
            singleLine = false,
            minLines = 1,
            testTagName = "health_portfolio_note_input"
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "SHARE WITH HOSPITAL ER DOCTORS",
                    style = MaterialTheme.typography.labelSmall,
                    color = GridOnSurface
                )
                Text(
                    text = "ER Doctors can inspect shared records during dispatch",
                    style = MaterialTheme.typography.labelSmall,
                    color = GridOnSurfaceMuted
                )
            }
            Switch(
                checked = shareWithEr,
                onCheckedChange = { shareWithEr = it },
                modifier = Modifier.testTag("health_portfolio_share_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = ClinicalTeal
                )
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    multiPhotoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                enabled = !isUploading,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("attach_portfolio_photos_button"),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ClinicalCyan,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = Icons.Filled.PhotoLibrary,
                    contentDescription = "Attach Photos",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isUploading) "Saving..." else "Attach Photos",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = {
                    multiDocPicker.launch(arrayOf("application/pdf", "image/*", "text/plain", "*/*"))
                },
                enabled = !isUploading,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("attach_portfolio_docs_button"),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, CitizenAmethyst)
            ) {
                Icon(
                    imageVector = Icons.Filled.AttachFile,
                    contentDescription = "Attach Files or PDFs",
                    tint = CitizenAmethyst,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Attach Files / PDF",
                    style = MaterialTheme.typography.labelMedium,
                    color = CitizenAmethyst,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HorizontalDivider(color = GridBorderStructural)
        Spacer(modifier = Modifier.height(10.dp))

        when (documentsState) {
            is UiState.Loading -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = CitizenAmethyst, modifier = Modifier.size(22.dp))
                }
            }
            is UiState.Error -> {
                Text(
                    text = documentsState.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = GridError
                )
            }
            is UiState.Success -> {
                if (documents.isEmpty()) {
                    Text(
                        text = "No documents attached yet. Add insurance cards, prescriptions, lab reports, or photos — there is no file limit.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = GridOnSurfaceMuted
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        documents.forEach { doc ->
                            HealthPortfolioItemCard(
                                doc = doc,
                                onToggleSharing = { onToggleSharing(doc) },
                                onOpen = { onOpenDocument(doc) },
                                onDelete = { onDelete(doc) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthPortfolioItemCard(
    doc: HealthDocument,
    onToggleSharing: () -> Unit,
    onOpen: () -> Unit,
    onDelete: () -> Unit
) {
    val decodedBitmap = remember(doc.id, doc.thumbnailBase64) {
        if (doc.thumbnailBase64.isBlank()) {
            null
        } else {
            runCatching {
                val bytes = Base64.decode(doc.thumbnailBase64, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("portfolio_doc_card_${doc.id}"),
        shape = MaterialTheme.shapes.small,
        color = GridSurfaceLow,
        border = BorderStroke(
            1.dp,
            if (doc.sharedWithHospitals) ClinicalTeal.copy(alpha = 0.65f) else GridBorderStructural
        )
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    if (decodedBitmap != null) {
                        Image(
                            bitmap = decodedBitmap,
                            contentDescription = doc.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(MaterialTheme.shapes.small)
                        )
                    } else {
                        Surface(
                            modifier = Modifier.size(48.dp),
                            shape = MaterialTheme.shapes.small,
                            color = CitizenAmethyst.copy(alpha = 0.16f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Description,
                                    contentDescription = doc.categoryEnum.label,
                                    tint = CitizenAmethyst
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = doc.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = GridOnSurface,
                            maxLines = 1
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RoleStatusBadge(
                                text = doc.categoryEnum.label,
                                accentColor = CitizenAmethyst
                            )
                            RoleStatusBadge(
                                text = if (doc.sharedWithHospitals) "SHARED ER" else "PRIVATE",
                                accentColor = if (doc.sharedWithHospitals) ClinicalTeal else ParamedicAmber
                            )
                        }
                    }
                }
            }

            if (doc.extractedNote.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = doc.extractedNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = GridOnSurfaceMuted
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onToggleSharing,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("toggle_share_doc_${doc.id}"),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, if (doc.sharedWithHospitals) ClinicalTeal else GridBorderStructural)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Toggle ER sharing",
                        tint = if (doc.sharedWithHospitals) ClinicalTeal else GridOnSurfaceMuted,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (doc.sharedWithHospitals) "Shared with ER" else "Share with ER",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (doc.sharedWithHospitals) ClinicalTeal else GridOnSurface
                    )
                }

                if (doc.localUri.isNotBlank()) {
                    IconButton(
                        onClick = onOpen,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("open_doc_${doc.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.OpenInNew,
                            contentDescription = "Open document",
                            tint = ClinicalCyan
                        )
                    }
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("delete_doc_${doc.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete document",
                        tint = GridError
                    )
                }
            }
        }
    }
}
