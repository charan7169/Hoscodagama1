package com.hoscodagama.data.repository

import android.Manifest
import android.util.Log
import androidx.annotation.RequiresPermission
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.Hospital
import com.hoscodagama.data.model.LiveVoiceState
import com.hoscodagama.data.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.FunctionCallPart
import com.google.firebase.ai.type.FunctionDeclaration
import com.google.firebase.ai.type.FunctionResponsePart
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.liveGenerationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

private const val LIVE_TAG = "HoscodagamaLiveVoice"
private const val LIVE_MODEL_NAME = "gemini-2.5-flash-native-audio-preview-12-2025"

@OptIn(PublicPreviewAPI::class)
class GeminiLiveVoiceManager(
    private val ragRepository: RagContextRepository
) {
    private val _liveState = MutableStateFlow<LiveVoiceState>(LiveVoiceState.Idle)
    val liveState: StateFlow<LiveVoiceState> = _liveState.asStateFlow()

    var hospitalContactHandler: (suspend (hospitalName: String?, urgency: String, symptomSummary: String) -> Result<Pair<String, String>>)? = null

    private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var audioLoopJob: Job? = null
    private var activeSession: LiveSession? = null
    private var latestProfile: UserProfile? = null
    private var latestDispatches: List<DispatchRecord> = emptyList()
    private var latestHospitals: List<Hospital> = emptyList()
    private var latestLat: Double = 37.7749
    private var latestLng: Double = -122.4194
    private val toolLog = mutableListOf<String>()

    fun updateRagSnapshot(
        profile: UserProfile?,
        dispatches: List<DispatchRecord>,
        hospitals: List<Hospital>,
        lat: Double,
        lng: Double
    ) {
        latestProfile = profile
        latestDispatches = dispatches
        latestHospitals = hospitals
        latestLat = lat
        latestLng = lng
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    suspend fun startVoiceConversation() {
        if (_liveState.value is LiveVoiceState.Connecting || _liveState.value is LiveVoiceState.Active) {
            return
        }
        _liveState.value = LiveVoiceState.Connecting
        toolLog.clear()
        try {
            val ragSnapshot = ragRepository.buildGroundedPromptContext(
                query = "emergency triage hospital",
                profile = latestProfile,
                dispatches = latestDispatches,
                hospitals = latestHospitals,
                userLat = latestLat,
                userLng = latestLng
            )

            val patientMemoryTool = FunctionDeclaration(
                name = "getPatientMedicalMemory",
                description = "Retrieves the patient's live Medical ID, allergies, medications, conditions, vitals, and active SOS dispatch status.",
                parameters = mapOf(
                    "section" to Schema.string("Section to retrieve, e.g. all, allergies, medications, vitals, dispatch")
                )
            )
            val hospitalDatabaseTool = FunctionDeclaration(
                name = "queryHospitalDatabase",
                description = "Queries the shared Hospital Web Portal Firestore database for nearest hospitals, ER wait times, open ICU beds, doctors, and specialties.",
                parameters = mapOf(
                    "specialtyOrName" to Schema.string("Hospital name or emergency specialty such as cardiac, trauma, neuro, or nearest")
                )
            )
            val contactHospitalTool = FunctionDeclaration(
                name = "contactHospitalWebApp",
                description = "Sends an emergency triage alert and patient vitals directly to the registered Hospital Web Application and ER doctors via Firestore /dispatches.",
                parameters = mapOf(
                    "hospitalName" to Schema.string("Target hospital name from queryHospitalDatabase, or empty for nearest hospital"),
                    "urgency" to Schema.enumeration(listOf("IMMEDIATE", "URGENT", "MINIMAL"), "Clinical triage urgency level"),
                    "symptomSummary" to Schema.string("Concise 1-2 sentence clinical summary of symptoms and first-aid guidance for ER doctors")
                )
            )

            val systemPrompt = content {
                text(
                    """
                    You are Hoscodagama Live Voice Triage Officer speaking in real time to a citizen or clinician during an emergency.
                    Be concise, calm, supportive, and clinically accurate. Keep spoken turns under 25 seconds unless asked for more detail.
                    Always call `getPatientMedicalMemory` before giving medication or allergy-sensitive guidance, and call `queryHospitalDatabase` when asked about nearby hospitals, ER wait times, ICU beds, or specialists.
                    Whenever the user asks to contact a hospital, alert ER doctors, or dispatch an ambulance, call `contactHospitalWebApp` with their symptoms and urgency so the Hospital Web Portal receives the live alert.
                    Initial RAG Memory Context:
                    $ragSnapshot
                    """.trimIndent()
                )
            }

            val liveModel = Firebase.ai(backend = GenerativeBackend.googleAI()).liveModel(
                modelName = LIVE_MODEL_NAME,
                generationConfig = liveGenerationConfig {
                    responseModality = ResponseModality.AUDIO
                    speechConfig = SpeechConfig(voice = Voice("FENRIR"))
                    inputAudioTranscription = AudioTranscriptionConfig()
                    outputAudioTranscription = AudioTranscriptionConfig()
                },
                systemInstruction = systemPrompt,
                tools = listOf(
                    Tool.functionDeclarations(
                        listOf(patientMemoryTool, hospitalDatabaseTool, contactHospitalTool)
                    )
                )
            )

            val session = withContext(Dispatchers.IO) {
                withTimeout(20_000L) {
                    liveModel.connect()
                }
            }
            activeSession = session

            val summaryText = buildString {
                append(latestProfile?.displayName ?: "Citizen")
                append(" · Blood: ")
                append(latestProfile?.bloodType ?: "UNKNOWN")
                if (!latestProfile?.allergies.isNullOrBlank()) {
                    append(" · Allergies: ${latestProfile?.allergies}")
                }
            }
            toolLog.add("Live Voice connected · RAG & Hospital Web Portal armed")
            _liveState.value = LiveVoiceState.Active(
                patientMemorySummary = summaryText,
                hospitalCount = latestHospitals.size,
                ragToolEvents = toolLog.toList()
            )

            audioLoopJob?.cancel()
            audioLoopJob = sessionScope.launch {
                try {
                    session.startAudioConversation(
                        functionCallHandler = ::handleFunctionCall,
                        transcriptHandler = { inputTx, outputTx ->
                            val userText = inputTx?.text.orEmpty().trim()
                            val modelText = outputTx?.text.orEmpty().trim()
                            val current = _liveState.value
                            if (current is LiveVoiceState.Active) {
                                _liveState.value = current.copy(
                                    latestUserTranscript = if (userText.isNotBlank()) userText else current.latestUserTranscript,
                                    latestAssistantTranscript = if (modelText.isNotBlank()) modelText else current.latestAssistantTranscript
                                )
                            }
                        }
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(LIVE_TAG, "Gemini Live audio conversation loop failed", e)
                    activeSession = null
                    runCatching { session.close() }
                    _liveState.value = LiveVoiceState.Error(
                        "Live Audio unavailable (${e.localizedMessage ?: "Audio stream error"}). Use Speak Question below for RAG Voice Assistant."
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(LIVE_TAG, "Gemini Live voice session failed", e)
            activeSession = null
            _liveState.value = LiveVoiceState.Error(
                "Live Voice failed: ${e.localizedMessage ?: "Unable to connect"}. Use Speak Question below for RAG Voice Assistant."
            )
        }
    }

    private fun handleFunctionCall(functionCall: FunctionCallPart): FunctionResponsePart {
        return when (functionCall.name) {
            "getPatientMedicalMemory" -> {
                val section = functionCall.args["section"]?.jsonPrimitive?.content ?: "all"
                appendToolLog("RAG -> Loaded Patient Medical ID ($section)")
                val payload = ragRepository.executePatientMemoryTool(
                    section = section,
                    profile = latestProfile,
                    dispatches = latestDispatches
                )
                FunctionResponsePart(functionCall.name, payload)
            }
            "queryHospitalDatabase" -> {
                val query = functionCall.args["specialtyOrName"]?.jsonPrimitive?.content ?: ""
                appendToolLog("RAG -> Queried Hospital Web Portal (\"$query\")")
                val payload = ragRepository.executeHospitalDatabaseTool(
                    query = query,
                    hospitals = latestHospitals,
                    userLat = latestLat,
                    userLng = latestLng
                )
                FunctionResponsePart(functionCall.name, payload)
            }
            "contactHospitalWebApp" -> {
                val hospitalName = functionCall.args["hospitalName"]?.jsonPrimitive?.content
                val urgency = functionCall.args["urgency"]?.jsonPrimitive?.content ?: "URGENT"
                val summary = functionCall.args["symptomSummary"]?.jsonPrimitive?.content
                    ?: "Voice triage escalation requested by citizen."
                val callback = hospitalContactHandler
                if (callback == null) {
                    FunctionResponsePart(
                        functionCall.name,
                        JsonObject(mapOf("status" to JsonPrimitive("error"), "message" to JsonPrimitive("Web portal bridge unavailable.")))
                    )
                } else {
                    val result = runBlocking(Dispatchers.IO) {
                        withTimeout(12_000L) {
                            callback(hospitalName, urgency, summary)
                        }
                    }
                    result.fold(
                        onSuccess = { (dispatchId, resolvedHospital) ->
                            appendToolLog("Web Portal -> Alerted $resolvedHospital (ID ${dispatchId.take(8)})")
                            FunctionResponsePart(
                                functionCall.name,
                                JsonObject(
                                    mapOf(
                                        "status" to JsonPrimitive("sent"),
                                        "dispatchId" to JsonPrimitive(dispatchId),
                                        "hospitalName" to JsonPrimitive(resolvedHospital),
                                        "urgency" to JsonPrimitive(urgency)
                                    )
                                )
                            )
                        },
                        onFailure = { err ->
                            appendToolLog("Web Portal -> Alert failed: ${err.localizedMessage ?: "error"}")
                            FunctionResponsePart(
                                functionCall.name,
                                JsonObject(
                                    mapOf(
                                        "status" to JsonPrimitive("error"),
                                        "message" to JsonPrimitive(err.localizedMessage ?: "Failed to contact Hospital Web Portal.")
                                    )
                                )
                            )
                        }
                    )
                }
            }
            else -> {
                FunctionResponsePart(
                    functionCall.name,
                    JsonObject(mapOf("error" to JsonPrimitive("Unknown function: ${functionCall.name}")))
                )
            }
        }
    }

    private fun appendToolLog(entry: String) {
        toolLog.add(entry)
        val current = _liveState.value
        if (current is LiveVoiceState.Active) {
            _liveState.value = current.copy(ragToolEvents = toolLog.takeLast(5))
        }
    }

    suspend fun stopVoiceConversation() {
        audioLoopJob?.cancel()
        audioLoopJob = null
        val session = activeSession
        activeSession = null
        if (session != null) {
            withContext(Dispatchers.IO) {
                runCatching { session.stopAudioConversation() }
                runCatching { session.close() }
            }
        }
        _liveState.value = LiveVoiceState.Idle
    }
}
