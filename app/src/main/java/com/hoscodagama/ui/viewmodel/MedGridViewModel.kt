package com.hoscodagama.ui.viewmodel

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hoscodagama.core.AiTaskState
import com.hoscodagama.core.UiState
import com.hoscodagama.data.model.AiTriageAssessment
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.ExtractedHealthRecord
import com.hoscodagama.data.model.GridEmergencyNode
import com.hoscodagama.data.model.GridNodeType
import com.hoscodagama.data.model.HealthDocument
import com.hoscodagama.data.model.HealthDocumentCategory
import com.hoscodagama.data.model.Hospital
import com.hoscodagama.data.model.IncidentCategory
import com.hoscodagama.data.model.LiveVoiceState
import com.hoscodagama.data.model.MessageSender
import com.hoscodagama.data.model.TriageLevel
import com.hoscodagama.data.model.TriageMessage
import com.hoscodagama.data.model.TriageTag
import com.hoscodagama.data.model.UserProfile
import com.hoscodagama.data.repository.GeminiLiveVoiceManager
import com.hoscodagama.data.repository.MedGridRepository
import com.hoscodagama.data.repository.RagContextRepository
import com.hoscodagama.data.service.GeminiTriageService
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAG = "HoscodagamaVM"
private const val STOP_TIMEOUT_MILLIS = 5000L

class MedGridViewModel(
    private val repository: MedGridRepository,
    private val triageService: GeminiTriageService,
    private val ragRepository: RagContextRepository,
    private val liveVoiceManager: GeminiLiveVoiceManager,
    private val currentUserId: String,
    private val userEmail: String,
    private val userDisplayName: String
) : ViewModel() {

    val userProfileState: StateFlow<UiState<UserProfile?>> = repository.observeUserProfile(currentUserId)
        .map<UserProfile?, UiState<UserProfile?>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing user profile", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load Citizen Medical ID"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val dispatchesState: StateFlow<UiState<List<DispatchRecord>>> = repository.observeCitizenDispatches(currentUserId)
        .map<List<DispatchRecord>, UiState<List<DispatchRecord>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing dispatches", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load SOS dispatch queue"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val hospitalsState: StateFlow<List<Hospital>> = repository.observeHospitals()
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Error observing hospitals directory", error)
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    val triageMessagesState: StateFlow<UiState<List<TriageMessage>>> = repository.observeTriageMessages(currentUserId)
        .map<List<TriageMessage>, UiState<List<TriageMessage>>> { UiState.Success(it) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            Log.w(TAG, "Error observing triage messages", rootError)
            emit(UiState.Error(rootError.message ?: "Failed to load triage chat history"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = UiState.Loading
        )

    val healthDocumentsState: StateFlow<UiState<List<HealthDocument>>> =
        repository.observeHealthDocuments(currentUserId)
            .map<List<HealthDocument>, UiState<List<HealthDocument>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing health documents", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load Health Portfolio"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val _isUploadingDocuments = MutableStateFlow(false)
    val isUploadingDocuments: StateFlow<Boolean> = _isUploadingDocuments.asStateFlow()

    val liveVoiceState: StateFlow<LiveVoiceState> = liveVoiceManager.liveState

    private val _selectedCategory = MutableStateFlow(IncidentCategory.GENERAL)
    val selectedCategory: StateFlow<IncidentCategory> = _selectedCategory.asStateFlow()

    private val _selectedTriageLevel = MutableStateFlow(TriageLevel.URGENT)
    val selectedTriageLevel: StateFlow<TriageLevel> = _selectedTriageLevel.asStateFlow()

    private val _selectedHospitalId = MutableStateFlow<String?>(null)
    val selectedHospitalId: StateFlow<String?> = _selectedHospitalId.asStateFlow()

    private val _dispatchNotes = MutableStateFlow("")
    val dispatchNotes: StateFlow<String> = _dispatchNotes.asStateFlow()

    private val _liveHeartRate = MutableStateFlow(78L)
    val liveHeartRate: StateFlow<Long> = _liveHeartRate.asStateFlow()

    private val _liveSpo2 = MutableStateFlow(98L)
    val liveSpo2: StateFlow<Long> = _liveSpo2.asStateFlow()

    private val _liveBp = MutableStateFlow("120/80")
    val liveBp: StateFlow<String> = _liveBp.asStateFlow()

    private val _isDispatching = MutableStateFlow(false)
    val isDispatching: StateFlow<Boolean> = _isDispatching.asStateFlow()

    private val _aiAssessmentState = MutableStateFlow<AiTaskState<AiTriageAssessment>>(AiTaskState.Idle)
    val aiAssessmentState: StateFlow<AiTaskState<AiTriageAssessment>> = _aiAssessmentState.asStateFlow()

    private val _streamingReply = MutableStateFlow<String?>(null)
    val streamingReply: StateFlow<String?> = _streamingReply.asStateFlow()

    private val _isChatStreaming = MutableStateFlow(false)
    val isChatStreaming: StateFlow<Boolean> = _isChatStreaming.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _autoRecordedBanner = MutableStateFlow<String?>(null)
    val autoRecordedBanner: StateFlow<String?> = _autoRecordedBanner.asStateFlow()

    private val _sbarBriefState = MutableStateFlow<AiTaskState<String>>(AiTaskState.Idle)
    val sbarBriefState: StateFlow<AiTaskState<String>> = _sbarBriefState.asStateFlow()

    private val _hospitalAlertState = MutableStateFlow<AiTaskState<String>>(AiTaskState.Idle)
    val hospitalAlertState: StateFlow<AiTaskState<String>> = _hospitalAlertState.asStateFlow()

    private val _isSavingProfile = MutableStateFlow(false)
    val isSavingProfile: StateFlow<Boolean> = _isSavingProfile.asStateFlow()

    private val _currentLocation = MutableStateFlow(37.7749 to -122.4194)
    val currentLocation: StateFlow<Pair<Double, Double>> = _currentLocation.asStateFlow()

    private val _isLiveGpsFix = MutableStateFlow(false)
    val isLiveGpsFix: StateFlow<Boolean> = _isLiveGpsFix.asStateFlow()

    private val lastDriverCoordByDispatch = mutableMapOf<String, Pair<Double, Double>>()
    private val lastDriverBearingByDispatch = mutableMapOf<String, Float>()

    private var citizenLocationClient: FusedLocationProviderClient? = null
    private var citizenLocationCallback: LocationCallback? = null

    val nearbyNodes: StateFlow<List<GridEmergencyNode>> = combine(
        currentLocation,
        hospitalsState,
        dispatchesState
    ) { loc, hospitals, dispatchesUi ->
        val nodes = mutableListOf<GridEmergencyNode>()
        val active = (dispatchesUi as? UiState.Success)?.data?.firstOrNull { !it.statusEnum.isTerminal }
        if (active != null) {
            val prevCoord = lastDriverCoordByDispatch[active.id]
            val movedEnough = prevCoord != null &&
                (abs(prevCoord.first - active.driverLat) > 0.00003 ||
                    abs(prevCoord.second - active.driverLng) > 0.00003)

            val resolvedBearing = when {
                movedEnough && prevCoord != null -> {
                    computeBearingDegrees(prevCoord.first, prevCoord.second, active.driverLat, active.driverLng)
                }
                lastDriverBearingByDispatch.containsKey(active.id) -> {
                    lastDriverBearingByDispatch[active.id] ?: 0f
                }
                else -> {
                    val targetLat = if (active.statusEnum.isOnboardedInTransit) active.hospitalLat else active.latitude
                    val targetLng = if (active.statusEnum.isOnboardedInTransit) active.hospitalLng else active.longitude
                    computeBearingDegrees(active.driverLat, active.driverLng, targetLat, targetLng)
                }
            }
            lastDriverCoordByDispatch[active.id] = active.driverLat to active.driverLng
            lastDriverBearingByDispatch[active.id] = resolvedBearing

            nodes.add(
                GridEmergencyNode(
                    id = "active_unit_${active.id}",
                    title = "${active.assignedUnit} (${active.statusEnum.label})",
                    subtitle = "Assigned to ${active.hospitalName}",
                    nodeType = GridNodeType.AMBULANCE_UNIT,
                    latitude = active.driverLat,
                    longitude = active.driverLng,
                    etaMinutes = active.etaMinutes.toInt(),
                    bearingDegrees = resolvedBearing
                )
            )
        }
        hospitals.forEach { h ->
            val distKm = ragRepository.haversineKm(loc.first, loc.second, h.latitude, h.longitude)
            val estDriveMin = (distKm * 2.2).roundToInt().coerceAtLeast(3)
            nodes.add(
                GridEmergencyNode(
                    id = h.hospitalId.ifBlank { h.id },
                    title = h.name,
                    subtitle = "ER Wait ${h.erWaitMinutes}m · ${h.icuBedsAvailable} ICU beds · ${String.format(Locale.US, "%.1f km", distKm)}",
                    nodeType = GridNodeType.TRAUMA_CENTER,
                    latitude = h.latitude,
                    longitude = h.longitude,
                    etaMinutes = estDriveMin
                )
            )
        }
        nodes
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = emptyList()
    )

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    init {
        liveVoiceManager.hospitalContactHandler = { hospitalName, urgency, summary ->
            transmitTriageAlertToHospitalSuspend(
                summaryText = summary,
                targetHospitalQuery = hospitalName,
                urgencyOverride = TriageLevel.fromRaw(urgency)
            )
        }
        viewModelScope.launch {
            repository.ensureUserProfile(
                userId = currentUserId,
                email = userEmail,
                displayName = userDisplayName
            )
        }
        viewModelScope.launch {
            combine(
                userProfileState,
                dispatchesState,
                hospitalsState,
                currentLocation
            ) { profileUi, dispatchesUi, hospitals, loc ->
                val profile = (profileUi as? UiState.Success)?.data
                val dispatches = (dispatchesUi as? UiState.Success)?.data ?: emptyList()
                liveVoiceManager.updateRagSnapshot(
                    profile = profile,
                    dispatches = dispatches,
                    hospitals = hospitals,
                    lat = loc.first,
                    lng = loc.second
                )
            }.collect {}
        }
    }

    override fun onCleared() {
        stopCitizenLocationStream()
        viewModelScope.launch {
            liveVoiceManager.stopVoiceConversation()
        }
        super.onCleared()
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun clearAutoRecordedBanner() {
        _autoRecordedBanner.value = null
    }

    fun selectCategory(category: IncidentCategory) {
        _selectedCategory.value = category
    }

    fun selectTriageLevel(level: TriageLevel) {
        _selectedTriageLevel.value = level
    }

    fun selectHospital(hospitalId: String) {
        _selectedHospitalId.value = hospitalId
    }

    fun updateDispatchNotes(notes: String) {
        _dispatchNotes.value = notes.take(500)
    }

    fun adjustLiveVitals(hrDelta: Long = 0L, spo2Delta: Long = 0L) {
        _liveHeartRate.value = (_liveHeartRate.value + hrDelta).coerceIn(35L, 220L)
        _liveSpo2.value = (_liveSpo2.value + spo2Delta).coerceIn(65L, 100L)
    }

    fun pushVitalsToActiveDispatch(dispatch: DispatchRecord) {
        viewModelScope.launch {
            val rhythm = if (_liveHeartRate.value > 100L) "Sinus Tachycardia"
            else if (_liveHeartRate.value < 55L) "Sinus Bradycardia"
            else "Sinus Rhythm"
            repository.updateCitizenDispatchVitals(
                dispatchId = dispatch.id,
                heartRateBpm = _liveHeartRate.value,
                spo2Percent = _liveSpo2.value,
                bpText = _liveBp.value,
                rhythmStatus = rhythm
            ).onSuccess {
                _bannerMessage.value = "Live vitals (${_liveHeartRate.value} BPM, SpO2 ${_liveSpo2.value}%) synced to hospital doctors."
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to sync vitals."
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshDeviceLocation(context: Context) {
        viewModelScope.launch {
            try {
                val fusedClient = LocationServices.getFusedLocationProviderClient(context)
                val cts = CancellationTokenSource()
                val loc = fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
                    ?: fusedClient.lastLocation.await()
                if (loc != null) {
                    _currentLocation.value = loc.latitude to loc.longitude
                    _isLiveGpsFix.value = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Unable to read GPS location; using sector coordinates", e)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startCitizenLocationStream(context: Context) {
        if (citizenLocationCallback != null) return
        val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)
        citizenLocationClient = client
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L)
            .setMinUpdateIntervalMillis(2_500L)
            .setMinUpdateDistanceMeters(3f)
            .build()
        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                _currentLocation.value = loc.latitude to loc.longitude
                _isLiveGpsFix.value = true
            }
        }
        citizenLocationCallback = callback
        runCatching {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
        }.onFailure { err ->
            Log.w(TAG, "Unable to start citizen GPS stream", err)
            citizenLocationCallback = null
        }
    }

    fun stopCitizenLocationStream() {
        val callback = citizenLocationCallback ?: return
        runCatching { citizenLocationClient?.removeLocationUpdates(callback) }
        citizenLocationCallback = null
    }

    fun runAiSymptomTriage() {
        val symptoms = _dispatchNotes.value.trim()
        if (symptoms.length < 4) {
            _aiAssessmentState.value = AiTaskState.Error("Enter at least a brief symptom description for AI triage.")
            return
        }
        viewModelScope.launch {
            _aiAssessmentState.value = AiTaskState.Loading
            try {
                val loc = _currentLocation.value
                val assessmentResult = triageService.assessSymptomsWithMedicalHistory(
                    symptoms = symptoms,
                    userLat = loc.first,
                    userLng = loc.second,
                    patientUid = currentUserId
                ).getOrThrow()
                val assessment = assessmentResult.assessment
                _selectedTriageLevel.value = assessment.triageLevel
                _selectedCategory.value = assessment.suggestedCategory
                _aiAssessmentState.value = AiTaskState.Success(assessment)
                autoExtractAndPersistHealthRecord(
                    userText = symptoms,
                    assistantText = "${assessment.headline}: ${assessment.responderSummary}"
                )
            } catch (e: TimeoutCancellationException) {
                _aiAssessmentState.value = AiTaskState.Error("Triage analysis timed out after 60 seconds. Please retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI symptom triage failed", e)
                _aiAssessmentState.value = AiTaskState.Error(e.localizedMessage ?: "Failed to run AI symptom triage.")
            }
        }
    }

    fun triggerSosDispatch() {
        if (_isDispatching.value) return
        viewModelScope.launch {
            _isDispatching.value = true
            val (lat, lng) = _currentLocation.value
            val profile = (userProfileState.value as? UiState.Success)?.data
            val hospitals = hospitalsState.value
            val chosenHospital = hospitals.firstOrNull {
                it.hospitalId == _selectedHospitalId.value || it.id == _selectedHospitalId.value
            } ?: hospitals.firstOrNull()

            val assessment = (_aiAssessmentState.value as? AiTaskState.Success)?.data
            val summary = assessment?.let { "${it.headline}: ${it.responderSummary}" }
            val doctorClinicalBrief = assessment?.doctorClinicalSummary?.ifBlank { summary } ?: summary
            val locationLabel = String.format(
                Locale.US,
                "%s · %.4f, %.4f",
                if (_isLiveGpsFix.value) "Live GPS" else "Grid Sector",
                lat,
                lng
            )
            val result = repository.createDispatch(
                userId = currentUserId,
                profile = profile,
                fallbackName = userDisplayName,
                fallbackEmail = userEmail,
                hospital = chosenHospital,
                category = _selectedCategory.value,
                triageLevel = _selectedTriageLevel.value,
                notes = _dispatchNotes.value,
                aiSummary = summary,
                doctorBrief = doctorClinicalBrief,
                heartRateBpm = _liveHeartRate.value,
                spo2Percent = _liveSpo2.value,
                bpText = _liveBp.value,
                latitude = lat,
                longitude = lng,
                locationLabel = locationLabel
            )
            _isDispatching.value = false
            result.onSuccess {
                _dispatchNotes.value = ""
                val hospLabel = chosenHospital?.name ?: "Nearest Grid ER"
                _bannerMessage.value = "SOS dispatched to $hospLabel (${_selectedCategory.value.defaultUnit})."
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to dispatch SOS."
            }
        }
    }

    fun cancelDispatch(dispatch: DispatchRecord) {
        viewModelScope.launch {
            repository.cancelCitizenDispatch(dispatch.id)
                .onSuccess { _bannerMessage.value = "Dispatch cancelled." }
                .onFailure { _bannerMessage.value = it.localizedMessage ?: "Unable to cancel dispatch." }
        }
    }

    fun sendTriageToHospitalWebPortal(
        summaryText: String,
        targetHospitalQuery: String? = null,
        urgencyOverride: TriageLevel? = null,
        doctorBriefOverride: String? = null
    ) {
        viewModelScope.launch {
            _hospitalAlertState.value = AiTaskState.Loading
            val res = transmitTriageAlertToHospitalSuspend(
                summaryText = summaryText,
                targetHospitalQuery = targetHospitalQuery,
                urgencyOverride = urgencyOverride,
                doctorBriefOverride = doctorBriefOverride
            )
            res.onSuccess { (dispatchId, hospitalName) ->
                val msg = "Doctor clinical brief transmitted to $hospitalName ER (Dispatch #${dispatchId.take(6)})"
                _hospitalAlertState.value = AiTaskState.Success(msg)
                _bannerMessage.value = msg
            }.onFailure { err ->
                val msg = err.localizedMessage ?: "Failed to contact Hospital Web Portal."
                _hospitalAlertState.value = AiTaskState.Error(msg)
                _bannerMessage.value = msg
            }
        }
    }

    fun clearHospitalAlertState() {
        _hospitalAlertState.value = AiTaskState.Idle
    }

    private suspend fun transmitTriageAlertToHospitalSuspend(
        summaryText: String,
        targetHospitalQuery: String? = null,
        urgencyOverride: TriageLevel? = null,
        doctorBriefOverride: String? = null
    ): Result<Pair<String, String>> {
        val (lat, lng) = _currentLocation.value
        val profile = (userProfileState.value as? UiState.Success)?.data
        val hospitals = hospitalsState.value
        val chosenHospital = when {
            !targetHospitalQuery.isNullOrBlank() -> {
                val q = targetHospitalQuery.trim().lowercase(Locale.US)
                hospitals.firstOrNull {
                    it.hospitalId.equals(targetHospitalQuery.trim(), ignoreCase = true) ||
                        it.id.equals(targetHospitalQuery.trim(), ignoreCase = true) ||
                        it.name.lowercase(Locale.US).contains(q)
                }
            }
            else -> null
        } ?: hospitals.firstOrNull {
            it.hospitalId == _selectedHospitalId.value || it.id == _selectedHospitalId.value
        } ?: ragRepository.rankHospitals(summaryText, hospitals, lat, lng).firstOrNull()?.first

        val resolvedLevel = urgencyOverride ?: _selectedTriageLevel.value
        val physicianBrief = if (!doctorBriefOverride.isNullOrBlank()) {
            doctorBriefOverride.trim()
        } else {
            runCatching {
                triageService.generateDoctorHandoffFromCitizenReport(
                    citizenReportOrChat = summaryText,
                    profile = profile,
                    category = _selectedCategory.value,
                    triageLevel = resolvedLevel
                )
            }.getOrElse {
                "ER INTAKE (${_selectedCategory.value.label} · ${resolvedLevel.label}): ${summaryText.take(260)}"
            }
        }

        val locationLabel = String.format(
            Locale.US,
            "%s · %.4f, %.4f",
            if (_isLiveGpsFix.value) "Live GPS" else "Grid Sector",
            lat,
            lng
        )

        return repository.sendAiTriageAlertToHospital(
            userId = currentUserId,
            profile = profile,
            fallbackName = userDisplayName,
            fallbackEmail = userEmail,
            hospital = chosenHospital,
            category = _selectedCategory.value,
            triageLevel = resolvedLevel,
            doctorBriefSummary = physicianBrief,
            notes = _dispatchNotes.value.ifBlank { physicianBrief.take(360) },
            heartRateBpm = _liveHeartRate.value,
            spo2Percent = _liveSpo2.value,
            bpText = _liveBp.value,
            latitude = lat,
            longitude = lng,
            locationLabel = locationLabel
        )
    }

    fun sendTriageChatMessage(
        promptText: String,
        onReplyReady: ((String) -> Unit)? = null
    ) {
        val trimmed = promptText.trim()
        if (trimmed.isBlank() || _isChatStreaming.value) return

        viewModelScope.launch {
            _chatError.value = null
            _isChatStreaming.value = true
            _streamingReply.value = ""

            val existingHistory = (triageMessagesState.value as? UiState.Success)?.data ?: emptyList()
            val inferredTag = inferTriageTag(trimmed)

            val saveUserResult = repository.addTriageMessage(
                userId = currentUserId,
                sender = MessageSender.USER,
                text = trimmed,
                triageTag = inferredTag
            )
            if (saveUserResult.isFailure) {
                _isChatStreaming.value = false
                _streamingReply.value = null
                _chatError.value = saveUserResult.exceptionOrNull()?.localizedMessage
                    ?: "Failed to save message."
                return@launch
            }

            try {
                val loc = _currentLocation.value
                var finalResponse = ""
                triageService.streamTriageChatWithMedicalHistory(
                    userPrompt = trimmed,
                    historyOverride = existingHistory,
                    userLat = loc.first,
                    userLng = loc.second,
                    patientUid = currentUserId
                ).collect { partial ->
                    finalResponse = partial
                    _streamingReply.value = partial
                }

                if (finalResponse.isNotBlank()) {
                    val replyTag = inferTriageTag(finalResponse)
                    repository.addTriageMessage(
                        userId = currentUserId,
                        sender = MessageSender.MODEL,
                        text = finalResponse,
                        triageTag = replyTag
                    )
                    onReplyReady?.invoke(finalResponse)
                    autoExtractAndPersistHealthRecord(
                        userText = trimmed,
                        assistantText = finalResponse
                    )
                } else {
                    _chatError.value = "AI Health Assistant returned an empty response."
                }
            } catch (e: TimeoutCancellationException) {
                _chatError.value = "Response timed out after 60 seconds. Please try again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "BazaarLink AI chat failed", e)
                _chatError.value = e.localizedMessage ?: "Failed to contact AI Health Assistant."
            } finally {
                _streamingReply.value = null
                _isChatStreaming.value = false
            }
        }
    }

    private suspend fun autoExtractAndPersistHealthRecord(
        userText: String,
        assistantText: String
    ) {
        val currentProfile = (userProfileState.value as? UiState.Success)?.data
        val extracted = runCatching {
            triageService.extractHealthRecordUpdates(
                userMessage = userText,
                assistantReply = assistantText,
                currentProfile = currentProfile
            )
        }.onFailure { err ->
            Log.w(TAG, "Auto health record extraction failed softly", err)
        }.getOrNull() ?: return

        if (!extracted.hasProfileUpdates && !extracted.shouldAlertHospital) {
            return
        }

        val recordedFields = mutableListOf<String>()

        val mergedBlood = extracted.bloodType?.takeIf { it.isNotBlank() }
            ?: currentProfile?.bloodType
            ?: "UNKNOWN"
        if (!extracted.bloodType.isNullOrBlank() && extracted.bloodType != currentProfile?.bloodType) {
            recordedFields.add("Blood ${extracted.bloodType}")
        }

        val mergedAllergies = mergeCommaField(currentProfile?.allergies.orEmpty(), extracted.allergies)
        if (extracted.allergies.isNotEmpty()) {
            recordedFields.add("Allergies (${extracted.allergies.joinToString(", ")})")
        }

        val mergedMeds = mergeCommaField(currentProfile?.medications.orEmpty(), extracted.medications)
        if (extracted.medications.isNotEmpty()) {
            recordedFields.add("Meds (${extracted.medications.joinToString(", ")})")
        }

        val mergedConditions = mergeCommaField(currentProfile?.conditions.orEmpty(), extracted.conditions)
        if (extracted.conditions.isNotEmpty()) {
            recordedFields.add("Conditions (${extracted.conditions.joinToString(", ")})")
        }

        val mergedContactName = extracted.emergencyContactName?.takeIf { it.isNotBlank() }
            ?: currentProfile?.emergencyContactName.orEmpty()
        val mergedContactPhone = extracted.emergencyContactPhone?.takeIf { it.isNotBlank() }
            ?: currentProfile?.emergencyContactPhone.orEmpty()
        if (!extracted.emergencyContactName.isNullOrBlank() || !extracted.emergencyContactPhone.isNullOrBlank()) {
            recordedFields.add("ICE Contact")
        }

        val mergedDonor = extracted.organDonor ?: currentProfile?.organDonor ?: false
        if (extracted.organDonor != null && extracted.organDonor != currentProfile?.organDonor) {
            recordedFields.add("Organ Donor: ${if (mergedDonor) "Yes" else "No"}")
        }

        val nextHr = extracted.heartRateBpm ?: _liveHeartRate.value
        val nextSpo2 = extracted.spo2Percent ?: _liveSpo2.value
        val nextBp = extracted.bpText ?: _liveBp.value
        val nextRhythm = extracted.rhythmStatus ?: currentProfile?.latestRhythmStatus ?: "Sinus Rhythm"
        if (extracted.heartRateBpm != null) {
            _liveHeartRate.value = nextHr.coerceIn(20L, 260L)
            recordedFields.add("HR $nextHr BPM")
        }
        if (extracted.spo2Percent != null) {
            _liveSpo2.value = nextSpo2.coerceIn(50L, 100L)
            recordedFields.add("SpO2 $nextSpo2%")
        }
        if (!extracted.bpText.isNullOrBlank()) {
            _liveBp.value = nextBp
            recordedFields.add("BP $nextBp")
        }

        if (extracted.suggestedCategory != null) {
            _selectedCategory.value = extracted.suggestedCategory
        }
        if (extracted.suggestedTriageLevel != null) {
            _selectedTriageLevel.value = extracted.suggestedTriageLevel
        }
        if (!extracted.symptomsNote.isNullOrBlank()) {
            _dispatchNotes.value = extracted.symptomsNote.take(500)
            recordedFields.add("Symptoms Log")
        }

        if (extracted.hasProfileUpdates) {
            val resolvedName = (currentProfile?.displayName?.ifBlank { userDisplayName } ?: userDisplayName)
                .ifBlank { "Citizen" }
            val resolvedEmail = currentProfile?.email?.ifBlank { userEmail } ?: userEmail

            repository.updateMedicalProfile(
                userId = currentUserId,
                displayName = resolvedName,
                email = resolvedEmail,
                bloodType = mergedBlood,
                allergies = mergedAllergies,
                medications = mergedMeds,
                conditions = mergedConditions,
                emergencyContactName = mergedContactName,
                emergencyContactPhone = mergedContactPhone,
                organDonor = mergedDonor,
                latestHeartRateBpm = nextHr,
                latestSpo2Percent = nextSpo2,
                latestBp = nextBp,
                latestRhythmStatus = nextRhythm
            ).onSuccess {
                val updatedBrief = extracted.symptomsNote?.let { note ->
                    val triageTag = extracted.suggestedTriageLevel?.label ?: _selectedTriageLevel.value.label
                    "[$triageTag] $note | Allergies: ${mergedAllergies.ifBlank { "NKDA" }} | Meds: ${mergedMeds.ifBlank { "None" }}"
                }
                if (!updatedBrief.isNullOrBlank()) {
                    repository.saveHandoffBrief(currentUserId, updatedBrief)
                }
                repository.syncMedicalProfileToActiveDispatches(
                    userId = currentUserId,
                    displayName = resolvedName,
                    bloodType = mergedBlood,
                    allergies = mergedAllergies,
                    medications = mergedMeds,
                    conditions = mergedConditions,
                    emergencyContactName = mergedContactName,
                    emergencyContactPhone = mergedContactPhone,
                    organDonor = mergedDonor,
                    handoffBrief = updatedBrief,
                    heartRateBpm = nextHr,
                    spo2Percent = nextSpo2,
                    bpText = nextBp,
                    rhythmStatus = nextRhythm
                )
                if (recordedFields.isNotEmpty()) {
                    _autoRecordedBanner.value = "Auto-recorded to Medical ID & Doctors: ${recordedFields.joinToString(" · ")}"
                }
            }
        }

        if (extracted.shouldAlertHospital) {
            val alertSummary = extracted.symptomsNote?.takeIf { it.isNotBlank() }
                ?: assistantText.take(600)
            sendTriageToHospitalWebPortal(
                summaryText = alertSummary,
                urgencyOverride = extracted.suggestedTriageLevel
            )
        }
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun startLiveVoiceTriage() {
        viewModelScope.launch {
            liveVoiceManager.startVoiceConversation()
        }
    }

    fun stopLiveVoiceTriage() {
        viewModelScope.launch {
            liveVoiceManager.stopVoiceConversation()
        }
    }

    fun clearTriageChat() {
        viewModelScope.launch {
            repository.clearTriageMessages(currentUserId)
                .onSuccess { _bannerMessage.value = "Triage chat thread cleared." }
                .onFailure { _chatError.value = it.localizedMessage ?: "Failed to clear chat history." }
        }
    }

    fun saveMedicalId(
        displayName: String,
        bloodType: String,
        allergies: String,
        medications: String,
        conditions: String,
        emergencyContactName: String,
        emergencyContactPhone: String,
        organDonor: Boolean
    ) {
        if (displayName.trim().isBlank()) {
            _bannerMessage.value = "Full name is required for Citizen Medical ID."
            return
        }
        viewModelScope.launch {
            _isSavingProfile.value = true
            val res = repository.updateMedicalProfile(
                userId = currentUserId,
                displayName = displayName,
                email = userEmail,
                bloodType = bloodType,
                allergies = allergies,
                medications = medications,
                conditions = conditions,
                emergencyContactName = emergencyContactName,
                emergencyContactPhone = emergencyContactPhone,
                organDonor = organDonor,
                latestHeartRateBpm = _liveHeartRate.value,
                latestSpo2Percent = _liveSpo2.value,
                latestBp = _liveBp.value
            )
            _isSavingProfile.value = false
            res.onSuccess {
                repository.syncMedicalProfileToActiveDispatches(
                    userId = currentUserId,
                    displayName = displayName,
                    bloodType = bloodType,
                    allergies = allergies,
                    medications = medications,
                    conditions = conditions,
                    emergencyContactName = emergencyContactName,
                    emergencyContactPhone = emergencyContactPhone,
                    organDonor = organDonor,
                    heartRateBpm = _liveHeartRate.value,
                    spo2Percent = _liveSpo2.value,
                    bpText = _liveBp.value
                )
                _bannerMessage.value = "Citizen Medical ID & active dispatch telemetry synced."
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to save Medical ID."
            }
        }
    }

    fun attachHealthPortfolioUris(
        context: Context,
        uris: List<Uri>,
        category: HealthDocumentCategory,
        note: String,
        sharedWithHospitals: Boolean
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isUploadingDocuments.value = true
            val resolver = context.applicationContext.contentResolver
            var uploadedCount = 0
            var lastError: String? = null

            uris.forEach { uri ->
                val metadata = withContext(Dispatchers.IO) {
                    readAttachmentMetadata(resolver, uri)
                }
                val res = repository.addHealthDocument(
                    userId = currentUserId,
                    title = metadata.displayName,
                    category = category,
                    mimeType = metadata.mimeType,
                    fileSizeBytes = metadata.fileSizeBytes,
                    localUri = uri.toString(),
                    thumbnailBase64 = metadata.thumbnailBase64,
                    extractedNote = note,
                    sharedWithHospitals = sharedWithHospitals
                )
                if (res.isSuccess) {
                    uploadedCount += 1
                } else {
                    lastError = res.exceptionOrNull()?.localizedMessage
                }
            }

            _isUploadingDocuments.value = false
            _bannerMessage.value = when {
                uploadedCount == uris.size ->
                    "Added $uploadedCount ${category.label} item(s) to Health Portfolio${if (sharedWithHospitals) " & synced with ER Doctors" else ""}."
                uploadedCount > 0 ->
                    "Added $uploadedCount of ${uris.size} items (${lastError ?: "partial error"})."
                else ->
                    lastError ?: "Failed to attach selected files to Health Portfolio."
            }
        }
    }

    fun toggleDocumentSharing(doc: HealthDocument) {
        viewModelScope.launch {
            repository.toggleHealthDocumentSharing(
                userId = currentUserId,
                documentId = doc.id,
                sharedWithHospitals = !doc.sharedWithHospitals
            ).onSuccess {
                _bannerMessage.value = if (!doc.sharedWithHospitals) {
                    "${doc.title} is now shared with ER Doctors."
                } else {
                    "${doc.title} is now private."
                }
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to update sharing preference."
            }
        }
    }

    fun deleteHealthDocument(doc: HealthDocument) {
        viewModelScope.launch {
            repository.deleteHealthDocument(currentUserId, doc.id)
                .onSuccess { _bannerMessage.value = "Removed ${doc.title} from Health Portfolio." }
                .onFailure { err -> _bannerMessage.value = err.localizedMessage ?: "Failed to remove document." }
        }
    }

    fun generateSbarBrief() {
        viewModelScope.launch {
            _sbarBriefState.value = AiTaskState.Loading
            try {
                val brief = triageService.generateAndSaveSbarBrief(patientUid = currentUserId).getOrThrow()
                _sbarBriefState.value = AiTaskState.Success(brief)
            } catch (e: TimeoutCancellationException) {
                _sbarBriefState.value = AiTaskState.Error("SBAR generation timed out after 60 seconds.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "SBAR generation failed", e)
                _sbarBriefState.value = AiTaskState.Error(e.localizedMessage ?: "Failed to generate SBAR brief.")
            }
        }
    }

    private fun inferTriageTag(text: String): TriageTag {
        val lower = text.lowercase(Locale.US)
        return when {
            listOf("chest pain", "bleeding", "unconscious", "stroke", "not breathing", "immediate", "911", "code red", "sos")
                .any { it in lower } -> TriageTag.IMMEDIATE
            listOf("fever", "fracture", "dizzy", "shortness of breath", "urgent", "burn", "allergic")
                .any { it in lower } -> TriageTag.URGENT
            listOf("minor", "sprain", "mild", "minimal", "scrape")
                .any { it in lower } -> TriageTag.MINIMAL
            else -> TriageTag.INFO
        }
    }
}

private fun mergeCommaField(existing: String, incoming: List<String>): String {
    if (incoming.isEmpty()) return existing.trim()
    val existingTokens = existing.split(",")
        .map { it.trim() }
        .filter { it.isNotBlank() && !it.equals("None", ignoreCase = true) && !it.equals("NKDA", ignoreCase = true) }
    val combined = (existingTokens + incoming.map { it.trim() }.filter { it.isNotBlank() })
        .distinctBy { it.lowercase(Locale.US) }
    return combined.joinToString(", ").take(300)
}

private fun computeBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val dLambda = Math.toRadians(lon2 - lon1)
    val y = sin(dLambda) * cos(phi2)
    val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
    val deg = Math.toDegrees(atan2(y, x))
    return ((deg + 360.0) % 360.0).toFloat()
}

private data class AttachmentMetadata(
    val displayName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val thumbnailBase64: String
)

private fun readAttachmentMetadata(resolver: ContentResolver, uri: Uri): AttachmentMetadata {
    runCatching {
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    var name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "Medical Attachment"
    var sizeBytes = 0L
    runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx).ifBlank { name }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    }
                }
            }
    }
    val mimeType = resolver.getType(uri)?.ifBlank { null } ?: "application/octet-stream"
    val thumbnailBase64 = if (mimeType.startsWith("image/", ignoreCase = true)) {
        encodeScaledImageThumbnailBase64(resolver, uri)
    } else {
        ""
    }
    return AttachmentMetadata(
        displayName = name.take(150),
        mimeType = mimeType.take(120),
        fileSizeBytes = sizeBytes,
        thumbnailBase64 = thumbnailBase64
    )
}

private fun encodeScaledImageThumbnailBase64(resolver: ContentResolver, uri: Uri): String {
    return runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
        var sampleSize = 1
        while (maxDim / sampleSize > 640) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return ""
        val baos = ByteArrayOutputStream()
        decoded.compress(Bitmap.CompressFormat.JPEG, 72, baos)
        decoded.recycle()
        val bytes = baos.toByteArray()
        if (bytes.size > 260_000) "" else Base64.encodeToString(bytes, Base64.NO_WRAP)
    }.getOrDefault("")
}
