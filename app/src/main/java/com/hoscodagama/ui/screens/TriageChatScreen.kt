package com.hoscodagama.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hoscodagama.core.AiTaskState
import com.hoscodagama.core.UiState
import com.hoscodagama.data.model.Hospital
import com.hoscodagama.data.model.LiveVoiceState
import com.hoscodagama.data.model.MessageSender
import com.hoscodagama.data.model.TriageLevel
import com.hoscodagama.data.model.TriageMessage
import com.hoscodagama.data.model.TriageTag
import com.hoscodagama.data.model.UserProfile
import com.hoscodagama.data.repository.VoiceAssistantController
import com.hoscodagama.ui.components.RoleStatusBadge
import com.hoscodagama.ui.components.TriageSpineCard
import com.hoscodagama.ui.theme.CitizenAmethyst
import com.hoscodagama.ui.theme.ClinicalCyan
import com.hoscodagama.ui.theme.ClinicalTeal
import com.hoscodagama.ui.theme.GridBorderStructural
import com.hoscodagama.ui.theme.GridError
import com.hoscodagama.ui.theme.GridErrorContainer
import com.hoscodagama.ui.theme.GridInputWell
import com.hoscodagama.ui.theme.GridOnErrorContainer
import com.hoscodagama.ui.theme.GridOnSurface
import com.hoscodagama.ui.theme.GridOnSurfaceMuted
import com.hoscodagama.ui.theme.GridPrimaryContainer
import com.hoscodagama.ui.theme.GridSurfaceContainer
import com.hoscodagama.ui.theme.GridSurfaceLow
import com.hoscodagama.ui.theme.ParamedicAmber

private val QUICK_TRIAGE_PROMPTS = listOf(
    "I'm blood type O-, allergic to Penicillin, and take Metformin",
    "I have a persistent headache — what should I check or watch for?",
    "Which registered hospital near me has open ICU beds?",
    "Alert nearest hospital ER with my current clinical summary"
)

private enum class PendingMicAction {
    LIVE_VOICE,
    SPEAK_QUESTION
}

@Composable
fun TriageChatScreen(
    messagesState: UiState<List<TriageMessage>>,
    streamingReply: String?,
    isStreaming: Boolean,
    chatError: String?,
    liveVoiceState: LiveVoiceState,
    hospitalAlertState: AiTaskState<String>,
    userProfile: UserProfile?,
    hospitals: List<Hospital>,
    selectedHospitalId: String?,
    autoRecordedBanner: String? = null,
    onDismissAutoRecordedBanner: () -> Unit = {},
    onSelectHospital: (String) -> Unit,
    onSendMessage: (String, ((String) -> Unit)?) -> Unit,
    onClearChat: () -> Unit,
    onStartLiveVoice: () -> Unit,
    onStopLiveVoice: () -> Unit,
    onContactHospitalWebApp: (summaryText: String, hospitalQuery: String?, urgency: TriageLevel?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var inputText by rememberSaveable { mutableStateOf("") }
    var autoSpeakReplies by rememberSaveable { mutableStateOf(true) }
    var isHandsFreeVoiceLoop by rememberSaveable { mutableStateOf(false) }
    var micPermissionNotice by remember { mutableStateOf<String?>(null) }
    var pendingMicAction by remember { mutableStateOf(PendingMicAction.LIVE_VOICE) }
    val listState = rememberLazyListState()

    val voiceController = remember(context) { VoiceAssistantController(context) }
    val isVoiceListening by voiceController.isListening.collectAsStateWithLifecycle()
    val partialVoiceTranscript by voiceController.partialTranscript.collectAsStateWithLifecycle()
    val speechRecognitionError by voiceController.voiceError.collectAsStateWithLifecycle()

    DisposableEffect(voiceController) {
        onDispose {
            isHandsFreeVoiceLoop = false
            voiceController.release()
        }
    }

    lateinit var startVoiceQuestionTurn: (continuous: Boolean) -> Unit
    startVoiceQuestionTurn = { continuous ->
        voiceController.stopSpeaking()
        voiceController.startListening(
            onFinalResult = { spokenText ->
                val lower = spokenText.lowercase()
                onSendMessage(spokenText) { aiReply ->
                    if (autoSpeakReplies || continuous) {
                        voiceController.speak(aiReply) {
                            if (isHandsFreeVoiceLoop && continuous) {
                                startVoiceQuestionTurn(true)
                            }
                        }
                    } else if (isHandsFreeVoiceLoop && continuous) {
                        startVoiceQuestionTurn(true)
                    }
                    if (listOf("contact hospital", "alert hospital", "send to hospital", "call hospital", "notify doctor", "dispatch").any { it in lower }) {
                        onContactHospitalWebApp(
                            "Voice Triage: $spokenText -> $aiReply",
                            selectedHospitalId,
                            null
                        )
                    }
                }
            },
            onFailure = {
                isHandsFreeVoiceLoop = false
            }
        )
    }

    // Automatically fall back to hands-free BazaarLink Voice Loop if Live Audio WebSocket fails
    LaunchedEffect(liveVoiceState) {
        if (liveVoiceState is LiveVoiceState.Error && !isHandsFreeVoiceLoop) {
            val hasAudio = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasAudio && voiceController.isSpeechRecognitionAvailable()) {
                onStopLiveVoice()
                isHandsFreeVoiceLoop = true
                startVoiceQuestionTurn(true)
            }
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionNotice = null
            when (pendingMicAction) {
                PendingMicAction.LIVE_VOICE -> {
                    isHandsFreeVoiceLoop = true
                    startVoiceQuestionTurn(true)
                }
                PendingMicAction.SPEAK_QUESTION -> startVoiceQuestionTurn(false)
            }
        } else {
            micPermissionNotice = "Microphone permission is required for AI Voice Triage."
        }
    }

    val ensureMicAndRun: (PendingMicAction, () -> Unit) -> Unit = { action, block ->
        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasAudio) {
            micPermissionNotice = null
            block()
        } else {
            pendingMicAction = action
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val messages = (messagesState as? UiState.Success)?.data ?: emptyList()
    val effectiveHospital = hospitals.firstOrNull {
        it.hospitalId == selectedHospitalId || it.id == selectedHospitalId
    } ?: hospitals.firstOrNull()

    LaunchedEffect(messages.size, streamingReply) {
        val totalItems = messages.size + (if (streamingReply != null) 1 else 0)
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
        }
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 820.dp)
                .fillMaxSize()
        ) {
            // Triage Officer Header Bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = GridSurfaceContainer,
                border = BorderStroke(1.dp, GridBorderStructural)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = "Gemini AI Triage Officer",
                            tint = ClinicalCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Hoscodagama AI Health Assistant",
                                style = MaterialTheme.typography.titleMedium,
                                color = GridOnSurface
                            )
                            Text(
                                text = "AUTO HEALTH-RECORD CAPTURE · ${hospitals.size} HOSPITALS SYNCED",
                                style = MaterialTheme.typography.labelSmall,
                                color = ClinicalTeal
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                autoSpeakReplies = !autoSpeakReplies
                                if (!autoSpeakReplies) voiceController.stopSpeaking()
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("tts_toggle_button")
                        ) {
                            Icon(
                                imageVector = if (autoSpeakReplies) {
                                    Icons.AutoMirrored.Filled.VolumeUp
                                } else {
                                    Icons.AutoMirrored.Filled.VolumeOff
                                },
                                contentDescription = if (autoSpeakReplies) "Mute spoken AI replies" else "Enable spoken AI replies",
                                tint = if (autoSpeakReplies) ClinicalTeal else GridOnSurfaceMuted
                            )
                        }
                        IconButton(
                            onClick = onClearChat,
                            enabled = !isStreaming && messages.isNotEmpty(),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("clear_chat_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = "Clear triage conversation",
                                tint = GridOnSurfaceMuted
                            )
                        }
                    }
                }
            }

            // Automatic Health-Record Capture Banner
            if (autoRecordedBanner != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("auto_recorded_health_banner"),
                    shape = MaterialTheme.shapes.small,
                    color = ClinicalTeal.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, ClinicalTeal)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = "Auto-recorded health record",
                            tint = ClinicalTeal,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = autoRecordedBanner,
                            style = MaterialTheme.typography.labelSmall,
                            color = GridOnSurface,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissAutoRecordedBanner,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("dismiss_auto_recorded_banner")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Dismiss auto-recorded notification",
                                tint = GridOnSurfaceMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Hands-Free Voice Assistant + Speak Turn + RAG Memory Control Card
            LiveVoiceRagPanel(
                liveVoiceState = liveVoiceState,
                isHandsFreeLoop = isHandsFreeVoiceLoop,
                isVoiceListening = isVoiceListening,
                partialVoiceTranscript = partialVoiceTranscript,
                userProfile = userProfile,
                hospitalCount = hospitals.size,
                micPermissionNotice = micPermissionNotice ?: speechRecognitionError,
                onToggleLiveVoice = {
                    if (isHandsFreeVoiceLoop || liveVoiceState is LiveVoiceState.Active || liveVoiceState is LiveVoiceState.Connecting) {
                        isHandsFreeVoiceLoop = false
                        voiceController.stopListening()
                        voiceController.stopSpeaking()
                        onStopLiveVoice()
                    } else {
                        ensureMicAndRun(PendingMicAction.LIVE_VOICE) {
                            isHandsFreeVoiceLoop = true
                            startVoiceQuestionTurn(true)
                        }
                    }
                },
                onToggleSpeakTurn = {
                    isHandsFreeVoiceLoop = false
                    if (isVoiceListening) {
                        voiceController.stopListening()
                    } else {
                        ensureMicAndRun(PendingMicAction.SPEAK_QUESTION) {
                            startVoiceQuestionTurn(false)
                        }
                    }
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            // Hospital Web Application Bridge Bar
            HospitalWebBridgeBar(
                hospitals = hospitals,
                selectedHospital = effectiveHospital,
                hospitalAlertState = hospitalAlertState,
                onSelectHospital = onSelectHospital,
                onAlertHospitalWebApp = {
                    val lastModelMsg = messages.lastOrNull { it.senderEnum == MessageSender.MODEL }?.text
                    val lastUserMsg = messages.lastOrNull { it.senderEnum == MessageSender.USER }?.text
                    val summary = when {
                        !lastModelMsg.isNullOrBlank() -> lastModelMsg.take(800)
                        !lastUserMsg.isNullOrBlank() -> "Citizen AI Triage Request: $lastUserMsg"
                        else -> "Urgent Citizen AI Triage Consultation requested from Hoscodagama app."
                    }
                    onContactHospitalWebApp(summary, effectiveHospital?.hospitalId?.ifBlank { effectiveHospital.id }, TriageLevel.URGENT)
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )

            // Quick Protocol Chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QUICK_TRIAGE_PROMPTS.forEachIndexed { idx, prompt ->
                    AssistChip(
                        onClick = {
                            if (!isStreaming) {
                                onSendMessage(prompt) { reply ->
                                    if (autoSpeakReplies) voiceController.speak(reply)
                                }
                            }
                        },
                        label = {
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.labelMedium
                            )
                        },
                        modifier = Modifier.testTag("quick_prompt_chip_$idx"),
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = GridSurfaceLow,
                            labelColor = GridOnSurface
                        ),
                        border = AssistChipDefaults.assistChipBorder(
                            enabled = true,
                            borderColor = GridBorderStructural
                        )
                    )
                }
            }

            // Scrollable Thread
            Box(modifier = Modifier.weight(1f)) {
                when (messagesState) {
                    is UiState.Loading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = ClinicalCyan)
                        }
                    }
                    is UiState.Error -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            TriageSpineCard(spineColor = GridPrimaryContainer) {
                                Text(
                                    text = "Unable to load Triage Thread",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = GridError
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = messagesState.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = GridOnSurfaceMuted
                                )
                            }
                        }
                    }
                    is UiState.Success -> {
                        if (messages.isEmpty() && streamingReply == null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MedicalServices,
                                    contentDescription = "Emergency Triage Ready",
                                    tint = ClinicalTeal,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "AI Health Assistant & Auto Medical Record Armed",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = GridOnSurface
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Talk or type naturally — your allergies, blood type, medications, conditions, and vitals are automatically saved to your Medical ID and shared with Hospital ER Doctors.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = GridOnSurfaceMuted
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 16.dp)
                                    .testTag("triage_chat_list"),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(messages, key = { it.id }) { msg ->
                                    ChatTurnBubble(
                                        message = msg,
                                        targetHospitalName = effectiveHospital?.name ?: "Nearest Grid ER",
                                        onSpeakMessage = { voiceController.speak(msg.text) },
                                        onSendToHospitalWebApp = {
                                            val level = when (msg.tagEnum) {
                                                TriageTag.IMMEDIATE -> TriageLevel.IMMEDIATE
                                                TriageTag.URGENT -> TriageLevel.URGENT
                                                else -> TriageLevel.MINIMAL
                                            }
                                            onContactHospitalWebApp(
                                                msg.text.take(800),
                                                effectiveHospital?.hospitalId?.ifBlank { effectiveHospital.id },
                                                level
                                            )
                                        }
                                    )
                                }

                                if (streamingReply != null) {
                                    item(key = "streaming_turn") {
                                        StreamingModelBubble(text = streamingReply)
                                    }
                                }
                                item { Spacer(modifier = Modifier.height(8.dp)) }
                            }
                        }
                    }
                }
            }

            if (chatError != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .testTag("chat_error_banner"),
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
                            contentDescription = "Chat Error",
                            tint = GridOnErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = chatError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = GridOnErrorContainer
                        )
                    }
                }
            }

            // Input Bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = GridSurfaceLow,
                border = BorderStroke(1.dp, GridBorderStructural)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it.take(1000) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("triage_chat_input"),
                        placeholder = {
                            Text(
                                text = "Ask symptoms, allergies, or alert hospital...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = GridOnSurfaceMuted.copy(alpha = 0.6f)
                            )
                        },
                        maxLines = 3,
                        shape = MaterialTheme.shapes.small,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = GridInputWell,
                            unfocusedContainerColor = GridInputWell,
                            focusedBorderColor = ClinicalCyan,
                            unfocusedBorderColor = GridBorderStructural,
                            focusedTextColor = GridOnSurface,
                            unfocusedTextColor = GridOnSurface
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            val toSend = inputText.trim()
                            if (toSend.isNotEmpty() && !isStreaming) {
                                inputText = ""
                                onSendMessage(toSend) { reply ->
                                    if (autoSpeakReplies) voiceController.speak(reply)
                                }
                            }
                        },
                        enabled = inputText.isNotBlank() && !isStreaming,
                        modifier = Modifier
                            .size(52.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(
                                if (inputText.isNotBlank() && !isStreaming) ClinicalCyan
                                else GridSurfaceContainer
                            )
                            .border(1.dp, GridBorderStructural, MaterialTheme.shapes.small)
                            .testTag("triage_chat_send_button")
                    ) {
                        if (isStreaming) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = ClinicalCyan,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send message",
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveVoiceRagPanel(
    liveVoiceState: LiveVoiceState,
    isHandsFreeLoop: Boolean,
    isVoiceListening: Boolean,
    partialVoiceTranscript: String,
    userProfile: UserProfile?,
    hospitalCount: Int,
    micPermissionNotice: String?,
    onToggleLiveVoice: () -> Unit,
    onToggleSpeakTurn: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLiveActive = isHandsFreeLoop || liveVoiceState is LiveVoiceState.Active
    val isConnecting = liveVoiceState is LiveVoiceState.Connecting
    val spineColor = when {
        isLiveActive -> ClinicalTeal
        isVoiceListening || isConnecting -> ParamedicAmber
        liveVoiceState is LiveVoiceState.Error -> GridPrimaryContainer
        else -> CitizenAmethyst
    }

    TriageSpineCard(
        spineColor = spineColor,
        containerColor = GridSurfaceContainer,
        modifier = modifier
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
                    imageVector = if (isLiveActive || isVoiceListening) Icons.Filled.GraphicEq else Icons.Filled.Memory,
                    contentDescription = "AI Voice and RAG Memory",
                    tint = spineColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = when {
                            isHandsFreeLoop -> "HANDS-FREE VOICE & AUTO-EHR ACTIVE"
                            isLiveActive -> "LIVE VOICE STREAM ACTIVE"
                            isVoiceListening -> "LISTENING TO CITIZEN..."
                            else -> "VOICE ASSISTANT + AUTO HEALTH RECORD"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = GridOnSurface
                    )
                    Text(
                        text = "Patient: ${userProfile?.displayName ?: "Citizen"} (${userProfile?.bloodType ?: "?"}) · Hospitals: $hospitalCount",
                        style = MaterialTheme.typography.labelSmall,
                        color = GridOnSurfaceMuted
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onToggleLiveVoice,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("gemini_live_voice_button"),
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isLiveActive) GridPrimaryContainer else ClinicalTeal,
                    contentColor = Color.White
                )
            ) {
                if (isConnecting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Connecting", style = MaterialTheme.typography.labelMedium)
                } else {
                    Icon(
                        imageVector = if (isLiveActive) Icons.Filled.Stop else Icons.Filled.GraphicEq,
                        contentDescription = if (isLiveActive) "Stop Voice Loop" else "Start Hands-Free Voice",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isLiveActive) "Stop Voice" else "Live Voice",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            OutlinedButton(
                onClick = onToggleSpeakTurn,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("voice_push_to_talk_button"),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, if (isVoiceListening) ParamedicAmber else ClinicalCyan),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (isVoiceListening) ParamedicAmber.copy(alpha = 0.2f) else GridSurfaceLow,
                    contentColor = if (isVoiceListening) ParamedicAmber else ClinicalCyan
                )
            ) {
                Icon(
                    imageVector = if (isVoiceListening) Icons.Filled.Stop else Icons.Filled.Mic,
                    contentDescription = if (isVoiceListening) "Stop listening" else "Speak triage question",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isVoiceListening) "Stop Mic" else "Speak Turn",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (isVoiceListening && partialVoiceTranscript.isNotBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Heard: \"$partialVoiceTranscript\"",
                style = MaterialTheme.typography.labelMedium,
                color = ParamedicAmber
            )
        }

        if (liveVoiceState is LiveVoiceState.Active) {
            if (liveVoiceState.latestUserTranscript.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "You: ${liveVoiceState.latestUserTranscript}",
                    style = MaterialTheme.typography.labelSmall,
                    color = CitizenAmethyst
                )
            }
            if (liveVoiceState.latestAssistantTranscript.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Gemini: ${liveVoiceState.latestAssistantTranscript}",
                    style = MaterialTheme.typography.labelSmall,
                    color = ClinicalCyan
                )
            }
            if (liveVoiceState.ragToolEvents.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                liveVoiceState.ragToolEvents.forEach { event ->
                    Text(
                        text = "• $event",
                        style = MaterialTheme.typography.labelSmall,
                        color = ClinicalTeal
                    )
                }
            }
        }

        val errMsg = micPermissionNotice ?: (liveVoiceState as? LiveVoiceState.Error)?.message
        if (errMsg != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = errMsg,
                style = MaterialTheme.typography.labelMedium,
                color = GridError
            )
        }
    }
}

@Composable
private fun HospitalWebBridgeBar(
    hospitals: List<Hospital>,
    selectedHospital: Hospital?,
    hospitalAlertState: AiTaskState<String>,
    onSelectHospital: (String) -> Unit,
    onAlertHospitalWebApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = GridSurfaceLow,
        border = BorderStroke(1.dp, GridBorderStructural)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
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
                        contentDescription = "Hospital Web Portal Bridge",
                        tint = ClinicalTeal,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = selectedHospital?.let {
                            "Web Portal Target: ${it.name} (${it.icuBedsAvailable} ICU)"
                        } ?: "Web Portal Target: Nearest Grid ER",
                        style = MaterialTheme.typography.labelMedium,
                        color = GridOnSurface
                    )
                }
                Button(
                    onClick = onAlertHospitalWebApp,
                    enabled = hospitalAlertState !is AiTaskState.Loading,
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("contact_hospital_web_button"),
                    shape = MaterialTheme.shapes.small,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = GridPrimaryContainer,
                        contentColor = Color.White
                    )
                ) {
                    if (hospitalAlertState is AiTaskState.Loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = "Alert ER Web App",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (hospitals.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val activeId = selectedHospital?.hospitalId?.ifBlank { selectedHospital.id }
                    hospitals.forEach { hospital ->
                        val hId = hospital.hospitalId.ifBlank { hospital.id }
                        val selected = hId == activeId
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectHospital(hId) },
                            label = {
                                Text(
                                    text = "${hospital.name} (ER ${hospital.erWaitMinutes}m)",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ClinicalTeal.copy(alpha = 0.24f),
                                selectedLabelColor = GridOnSurface,
                                containerColor = GridSurfaceContainer,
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

            when (hospitalAlertState) {
                is AiTaskState.Success -> {
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Hospital Web Portal Contacted",
                            tint = ClinicalTeal,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = hospitalAlertState.data,
                            style = MaterialTheme.typography.labelSmall,
                            color = ClinicalTeal
                        )
                    }
                }
                is AiTaskState.Error -> {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = hospitalAlertState.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = GridError
                    )
                }
                else -> Unit
            }
        }
    }
}

@Composable
private fun ChatTurnBubble(
    message: TriageMessage,
    targetHospitalName: String,
    onSpeakMessage: () -> Unit,
    onSendToHospitalWebApp: () -> Unit
) {
    val isUser = message.senderEnum == MessageSender.USER
    val tagColor = when (message.tagEnum) {
        TriageTag.IMMEDIATE -> GridPrimaryContainer
        TriageTag.URGENT -> ParamedicAmber
        TriageTag.MINIMAL -> ClinicalTeal
        TriageTag.INFO -> ClinicalCyan
    }

    if (isUser) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 520.dp),
                shape = MaterialTheme.shapes.large,
                color = CitizenAmethyst.copy(alpha = 0.2f),
                border = BorderStroke(1.dp, CitizenAmethyst.copy(alpha = 0.7f))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "CITIZEN",
                        style = MaterialTheme.typography.labelSmall,
                        color = CitizenAmethyst
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = GridOnSurface
                    )
                }
            }
        }
    } else {
        TriageSpineCard(
            spineColor = tagColor,
            containerColor = GridSurfaceContainer
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "HOSCODAGAMA RAG TRIAGE OFFICER",
                    style = MaterialTheme.typography.labelSmall,
                    color = ClinicalCyan
                )
                RoleStatusBadge(
                    text = message.tagEnum.label,
                    accentColor = tagColor
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                color = GridOnSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onSpeakMessage,
                    modifier = Modifier.height(40.dp),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, ClinicalCyan)
                ) {
                    Icon(
                        imageVector = Icons.Filled.RecordVoiceOver,
                        contentDescription = "Speak triage response",
                        tint = ClinicalCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Speak", style = MaterialTheme.typography.labelSmall, color = ClinicalCyan)
                }
                OutlinedButton(
                    onClick = onSendToHospitalWebApp,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .testTag("send_message_to_hospital_button"),
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, ClinicalTeal)
                ) {
                    Icon(
                        imageVector = Icons.Filled.LocalHospital,
                        contentDescription = "Send to Hospital Web App",
                        tint = ClinicalTeal,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Send to $targetHospitalName",
                        style = MaterialTheme.typography.labelSmall,
                        color = ClinicalTeal,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun StreamingModelBubble(text: String) {
    TriageSpineCard(
        spineColor = ClinicalCyan,
        containerColor = GridSurfaceContainer
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "HOSCODAGAMA RAG TRIAGE OFFICER · STREAMING",
                style = MaterialTheme.typography.labelSmall,
                color = ClinicalCyan
            )
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                color = ClinicalCyan,
                strokeWidth = 2.dp
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = text.ifBlank { "Retrieving Medical ID & Hospital Web Portal RAG memory..." },
            style = MaterialTheme.typography.bodyMedium,
            color = GridOnSurface
        )
    }
}
