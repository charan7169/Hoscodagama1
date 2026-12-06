package com.hoscodagama.ui.viewmodel

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hoscodagama.core.UiState
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.DispatchStatus
import com.hoscodagama.data.model.DoctorChatMessage
import com.hoscodagama.data.model.DutyStatus
import com.hoscodagama.data.model.HealthDocument
import com.hoscodagama.data.model.Hospital
import com.hoscodagama.data.model.StaffMember
import com.hoscodagama.data.repository.MedGridRepository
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

private const val STAFF_TAG = "StaffVM"
private const val STOP_TIMEOUT_MILLIS = 5000L
private const val FIRESTORE_GPS_THROTTLE_MS = 2500L

class StaffViewModel(
    private val repository: MedGridRepository,
    private val uid: String,
    private val initialStaff: StaffMember,
    private val triageService: GeminiTriageService? = null
) : ViewModel() {

    private val staffEmail = initialStaff.email.trim().lowercase()

    val staffProfileState: StateFlow<StaffMember> = repository.observeStaffMemberBySession(uid, staffEmail)
        .map { it ?: initialStaff }
        .catch { error ->
            if (error is CancellationException) throw error
            Log.w(STAFF_TAG, "Error observing staff profile", error)
            emit(initialStaff)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = initialStaff
        )

    val hospitalDispatchesState: StateFlow<UiState<List<DispatchRecord>>> =
        repository.observeDispatchesForStaff(
            uid = uid,
            staffEmail = staffEmail,
            hospitalId = initialStaff.hospitalId,
            hospitalName = initialStaff.hospitalName
        )
            .map<List<DispatchRecord>, UiState<List<DispatchRecord>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(STAFF_TAG, "Error observing hospital dispatches", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load hospital patient dispatches"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val hospitalsState: StateFlow<List<Hospital>> = repository.observeHospitals()
        .catch { error ->
            if (error is CancellationException) throw error
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = emptyList()
        )

    private val _driverLocation = MutableStateFlow(initialStaff.latitude to initialStaff.longitude)
    val driverLocation: StateFlow<Pair<Double, Double>> = _driverLocation.asStateFlow()

    private val _driverBearing = MutableStateFlow(0f)
    val driverBearing: StateFlow<Float> = _driverBearing.asStateFlow()

    private val _driverSpeedKmh = MutableStateFlow(0.0)
    val driverSpeedKmh: StateFlow<Double> = _driverSpeedKmh.asStateFlow()

    private val _isStreamingLocation = MutableStateFlow(false)
    val isStreamingLocation: StateFlow<Boolean> = _isStreamingLocation.asStateFlow()

    private val _isUpdating = MutableStateFlow(false)
    val isUpdating: StateFlow<Boolean> = _isUpdating.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _doctorChatsByDispatch = MutableStateFlow<Map<String, List<DoctorChatMessage>>>(emptyMap())
    val doctorChatsByDispatch: StateFlow<Map<String, List<DoctorChatMessage>>> = _doctorChatsByDispatch.asStateFlow()

    private val _doctorCopilotStreaming = MutableStateFlow<Map<String, String>>(emptyMap())
    val doctorCopilotStreaming: StateFlow<Map<String, String>> = _doctorCopilotStreaming.asStateFlow()

    private val _doctorCopilotBusyDispatchId = MutableStateFlow<String?>(null)
    val doctorCopilotBusyDispatchId: StateFlow<String?> = _doctorCopilotBusyDispatchId.asStateFlow()

    private val _sharedPortfolioByPatient = MutableStateFlow<Map<String, List<HealthDocument>>>(emptyMap())
    val sharedPortfolioByPatient: StateFlow<Map<String, List<HealthDocument>>> = _sharedPortfolioByPatient.asStateFlow()

    private var fusedClient: FusedLocationProviderClient? = null
    private var locationCallback: LocationCallback? = null
    private var lastFirestoreSyncMs: Long = 0L
    private var previousDriverCoord: Pair<Double, Double>? = null

    override fun onCleared() {
        stopDriverLocationStream()
        super.onCleared()
    }

    fun loadPatientPortfolioForDoctor(patientUid: String) {
        if (patientUid.isBlank()) return
        viewModelScope.launch {
            val docs = repository.fetchSharedHealthDocumentsForPatient(patientUid)
            _sharedPortfolioByPatient.value = _sharedPortfolioByPatient.value + (patientUid to docs)
        }
    }

    fun sendDoctorAiMessage(dispatch: DispatchRecord, prompt: String) {
        val trimmed = prompt.trim()
        val service = triageService ?: return
        if (trimmed.isBlank() || _doctorCopilotBusyDispatchId.value == dispatch.id) return

        viewModelScope.launch {
            _doctorCopilotBusyDispatchId.value = dispatch.id
            val existing = _doctorChatsByDispatch.value[dispatch.id].orEmpty()
            val doctorMsg = DoctorChatMessage(
                id = "doc_${System.currentTimeMillis()}",
                isDoctor = true,
                text = trimmed
            )
            _doctorChatsByDispatch.value = _doctorChatsByDispatch.value + (dispatch.id to (existing + doctorMsg))
            _doctorCopilotStreaming.value = _doctorCopilotStreaming.value + (dispatch.id to "")

            try {
                val staff = staffProfileState.value
                var fullReply = ""
                service.streamDoctorClinicalAssistant(
                    doctorName = staff.displayName.ifBlank { "Attending Physician" },
                    doctorDepartment = staff.department.ifBlank { "Emergency Medicine" },
                    dispatch = dispatch,
                    chatHistory = existing,
                    doctorPrompt = trimmed
                ).collect { partial ->
                    fullReply = partial
                    _doctorCopilotStreaming.value = _doctorCopilotStreaming.value + (dispatch.id to partial)
                }
                if (fullReply.isNotBlank()) {
                    val aiMsg = DoctorChatMessage(
                        id = "ai_${System.currentTimeMillis()}",
                        isDoctor = false,
                        text = fullReply.trim()
                    )
                    val updated = _doctorChatsByDispatch.value[dispatch.id].orEmpty() + aiMsg
                    _doctorChatsByDispatch.value = _doctorChatsByDispatch.value + (dispatch.id to updated)
                }
                loadPatientPortfolioForDoctor(dispatch.citizenUid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(STAFF_TAG, "Doctor AI Copilot query failed", e)
                _bannerMessage.value = e.localizedMessage ?: "Doctor AI Copilot unavailable right now."
            } finally {
                _doctorCopilotStreaming.value = _doctorCopilotStreaming.value - dispatch.id
                if (_doctorCopilotBusyDispatchId.value == dispatch.id) {
                    _doctorCopilotBusyDispatchId.value = null
                }
            }
        }
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun setDutyStatus(newStatus: DutyStatus) {
        viewModelScope.launch {
            _isUpdating.value = true
            val (lat, lng) = _driverLocation.value
            val res = repository.updateStaffDutyStatus(
                email = staffEmail,
                dutyStatus = newStatus,
                latitude = lat,
                longitude = lng,
                uid = uid
            )
            _isUpdating.value = false
            res.onSuccess {
                val label = if (newStatus == DutyStatus.ON_DUTY) "Available" else newStatus.label
                _bannerMessage.value = "Unit status set to $label."
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to update duty status."
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startDriverLocationStream(context: Context) {
        if (locationCallback != null) return
        val client = LocationServices.getFusedLocationProviderClient(context.applicationContext)
        fusedClient = client

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3_000L)
            .setMinUpdateIntervalMillis(1_500L)
            .setMinUpdateDistanceMeters(2f)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                val activeDispatch = (hospitalDispatchesState.value as? UiState.Success)
                    ?.data
                    ?.firstOrNull { !it.statusEnum.isTerminal }
                handleNewDriverLocation(
                    lat = loc.latitude,
                    lng = loc.longitude,
                    gpsBearing = if (loc.hasBearing() && loc.bearing > 0f) loc.bearing else null,
                    speedMps = if (loc.hasSpeed()) loc.speed else 0f,
                    activeDispatch = activeDispatch,
                    forceSync = false,
                    showBanner = false
                )
            }
        }
        locationCallback = callback
        _isStreamingLocation.value = true
        runCatching {
            client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            // Seed initial fix immediately
            refreshDriverGps(context = context, activeDispatch = null, showBanner = false)
        }.onFailure { err ->
            Log.w(STAFF_TAG, "Unable to start driver GPS stream", err)
            locationCallback = null
            _isStreamingLocation.value = false
        }
    }

    fun stopDriverLocationStream() {
        val cb = locationCallback
        if (cb != null) {
            runCatching { fusedClient?.removeLocationUpdates(cb) }
        }
        locationCallback = null
        _isStreamingLocation.value = false
    }

    @SuppressLint("MissingPermission")
    fun refreshDriverGps(
        context: Context,
        activeDispatch: DispatchRecord? = null,
        showBanner: Boolean = true
    ) {
        viewModelScope.launch {
            try {
                val client = fusedClient ?: LocationServices.getFusedLocationProviderClient(context.applicationContext)
                fusedClient = client
                val cts = CancellationTokenSource()
                val loc = client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token).await()
                    ?: client.lastLocation.await()
                if (loc != null) {
                    val resolvedDispatch = activeDispatch
                        ?: (hospitalDispatchesState.value as? UiState.Success)?.data?.firstOrNull { !it.statusEnum.isTerminal }
                    handleNewDriverLocation(
                        lat = loc.latitude,
                        lng = loc.longitude,
                        gpsBearing = if (loc.hasBearing() && loc.bearing > 0f) loc.bearing else null,
                        speedMps = if (loc.hasSpeed()) loc.speed else 0f,
                        activeDispatch = resolvedDispatch,
                        forceSync = true,
                        showBanner = showBanner
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(STAFF_TAG, "Unable to read GPS for driver unit", e)
            }
        }
    }

    private fun handleNewDriverLocation(
        lat: Double,
        lng: Double,
        gpsBearing: Float?,
        speedMps: Float,
        activeDispatch: DispatchRecord?,
        forceSync: Boolean,
        showBanner: Boolean
    ) {
        val prev = previousDriverCoord
        val movedEnough = prev != null && (abs(prev.first - lat) > 0.000025 || abs(prev.second - lng) > 0.000025)
        val computedBearing = when {
            gpsBearing != null && speedMps >= 0.4f -> gpsBearing
            movedEnough && prev != null -> computeStaffBearingDegrees(prev.first, prev.second, lat, lng)
            activeDispatch != null -> {
                val destLat = if (activeDispatch.statusEnum.isOnboardedInTransit) activeDispatch.hospitalLat else activeDispatch.latitude
                val destLng = if (activeDispatch.statusEnum.isOnboardedInTransit) activeDispatch.hospitalLng else activeDispatch.longitude
                computeStaffBearingDegrees(lat, lng, destLat, destLng)
            }
            gpsBearing != null -> gpsBearing
            else -> _driverBearing.value
        }

        previousDriverCoord = lat to lng
        _driverLocation.value = lat to lng
        _driverBearing.value = computedBearing
        _driverSpeedKmh.value = (speedMps.coerceAtLeast(0f) * 3.6)

        val now = System.currentTimeMillis()
        if (!forceSync && now - lastFirestoreSyncMs < FIRESTORE_GPS_THROTTLE_MS) {
            return
        }
        lastFirestoreSyncMs = now

        viewModelScope.launch {
            runCatching {
                repository.updateStaffDutyStatus(
                    email = staffEmail,
                    dutyStatus = staffProfileState.value.dutyEnum,
                    latitude = lat,
                    longitude = lng,
                    uid = uid
                )
                if (activeDispatch != null && !activeDispatch.statusEnum.isTerminal) {
                    val staff = staffProfileState.value
                    val claimId = if (activeDispatch.hospitalId == "unassigned") staff.hospitalId else null
                    val claimName = if (activeDispatch.hospitalId == "unassigned") staff.hospitalName else null
                    repository.updateStaffDispatch(
                        dispatchId = activeDispatch.id,
                        newStatus = activeDispatch.statusEnum,
                        etaMinutes = activeDispatch.etaMinutes,
                        assignedDriverEmail = staffEmail,
                        assignedDriverName = staff.displayName,
                        driverLat = lat,
                        driverLng = lng,
                        claimHospitalId = claimId,
                        claimHospitalName = claimName
                    )
                }
                if (showBanner) {
                    _bannerMessage.value = "GPS telemetry synced to CAD."
                }
            }.onFailure { err ->
                Log.w(STAFF_TAG, "Silent GPS Firestore sync failed", err)
            }
        }
    }

    fun advanceDriverTrip(dispatch: DispatchRecord, nextStatus: DispatchStatus) {
        val currentDuty = staffProfileState.value.dutyEnum
        if (currentDuty != DutyStatus.ON_DUTY) {
            _bannerMessage.value = "Switch unit status to Available (On Duty) before updating emergency trip."
            return
        }
        viewModelScope.launch {
            _isUpdating.value = true
            val staff = staffProfileState.value
            val (lat, lng) = _driverLocation.value
            val nextEta = when (nextStatus) {
                DispatchStatus.EN_ROUTE_TO_PATIENT -> dispatch.etaMinutes.coerceAtLeast(3L)
                DispatchStatus.PATIENT_ONBOARDED -> dispatch.etaMinutes.coerceAtLeast(5L)
                DispatchStatus.EN_ROUTE_TO_HOSPITAL -> (dispatch.etaMinutes - 1L).coerceAtLeast(2L)
                DispatchStatus.ARRIVED_AT_ER, DispatchStatus.RESOLVED -> 0L
                else -> dispatch.etaMinutes
            }
            val unitName = staff.unitCallsign.ifBlank { dispatch.assignedUnit }
            val claimId = if (dispatch.hospitalId == "unassigned") staff.hospitalId else null
            val claimName = if (dispatch.hospitalId == "unassigned") staff.hospitalName else null
            val res = repository.updateStaffDispatch(
                dispatchId = dispatch.id,
                newStatus = nextStatus,
                etaMinutes = nextEta,
                assignedDriverEmail = staffEmail,
                assignedDriverName = staff.displayName,
                assignedUnit = unitName,
                driverLat = lat,
                driverLng = lng,
                claimHospitalId = claimId,
                claimHospitalName = claimName
            )
            _isUpdating.value = false
            res.onSuccess {
                val friendly = when (nextStatus) {
                    DispatchStatus.EN_ROUTE_TO_PATIENT -> "En Route"
                    DispatchStatus.PATIENT_ONBOARDED -> "At Scene"
                    DispatchStatus.EN_ROUTE_TO_HOSPITAL -> "Transporting"
                    DispatchStatus.ARRIVED_AT_ER -> "Arrived at ER"
                    else -> nextStatus.label
                }
                _bannerMessage.value = "Unit status: $friendly (ETA ${nextEta}m)."
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to update dispatch status."
            }
        }
    }

    fun adjustDispatchEta(dispatch: DispatchRecord, deltaMinutes: Long) {
        viewModelScope.launch {
            val staff = staffProfileState.value
            val newEta = (dispatch.etaMinutes + deltaMinutes).coerceIn(0L, 180L)
            val claimId = if (dispatch.hospitalId == "unassigned") staff.hospitalId else null
            val claimName = if (dispatch.hospitalId == "unassigned") staff.hospitalName else null
            repository.updateStaffDispatch(
                dispatchId = dispatch.id,
                newStatus = dispatch.statusEnum,
                etaMinutes = newEta,
                claimHospitalId = claimId,
                claimHospitalName = claimName
            ).onSuccess {
                _bannerMessage.value = "Updated arrival ETA to $newEta MIN."
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to adjust ETA."
            }
        }
    }

    fun updateDoctorPatientVitals(
        dispatch: DispatchRecord,
        heartRateBpm: Long,
        spo2Percent: Long,
        rhythmStatus: String
    ) {
        viewModelScope.launch {
            val staff = staffProfileState.value
            val claimId = if (dispatch.hospitalId == "unassigned") staff.hospitalId else null
            val claimName = if (dispatch.hospitalId == "unassigned") staff.hospitalName else null
            repository.updateStaffDispatch(
                dispatchId = dispatch.id,
                newStatus = dispatch.statusEnum,
                etaMinutes = dispatch.etaMinutes,
                heartRateBpm = heartRateBpm.coerceIn(20L, 260L),
                spo2Percent = spo2Percent.coerceIn(50L, 100L),
                rhythmStatus = rhythmStatus,
                claimHospitalId = claimId,
                claimHospitalName = claimName
            ).onSuccess {
                _bannerMessage.value = "Updated vitals for ${dispatch.citizenName}."
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to update patient vitals."
            }
        }
    }

    fun updateDoctorClinicalRecord(
        dispatch: DispatchRecord,
        traumaBay: String,
        admittingDiagnosis: String,
        treatmentNotes: String,
        verified: Boolean
    ) {
        viewModelScope.launch {
            _isUpdating.value = true
            val staff = staffProfileState.value
            val doctorName = staff.displayName.ifBlank { "Attending Physician" }
            val claimId = if (dispatch.hospitalId == "unassigned") staff.hospitalId else null
            val claimName = if (dispatch.hospitalId == "unassigned") staff.hospitalName else null
            val res = repository.updateStaffDispatch(
                dispatchId = dispatch.id,
                newStatus = dispatch.statusEnum,
                etaMinutes = dispatch.etaMinutes,
                traumaBay = traumaBay,
                admittingDiagnosis = admittingDiagnosis,
                treatmentNotes = treatmentNotes,
                treatmentNotesVerified = verified,
                verifiedByDoctorName = if (verified) doctorName else "",
                claimHospitalId = claimId,
                claimHospitalName = claimName
            )
            _isUpdating.value = false
            res.onSuccess {
                _bannerMessage.value = if (verified) {
                    "Verified treatment notes & trauma assignment for ${dispatch.citizenName}."
                } else {
                    "Saved trauma bay & clinical notes for ${dispatch.citizenName}."
                }
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to save clinical notes."
            }
        }
    }

    fun resolveDispatchAsDoctor(dispatch: DispatchRecord) {
        viewModelScope.launch {
            val staff = staffProfileState.value
            val claimId = if (dispatch.hospitalId == "unassigned") staff.hospitalId else null
            val claimName = if (dispatch.hospitalId == "unassigned") staff.hospitalName else null
            repository.updateStaffDispatch(
                dispatchId = dispatch.id,
                newStatus = DispatchStatus.RESOLVED,
                etaMinutes = 0L,
                claimHospitalId = claimId,
                claimHospitalName = claimName
            ).onSuccess {
                _bannerMessage.value = "${dispatch.citizenName} intake completed & marked resolved."
            }.onFailure { err ->
                _bannerMessage.value = err.localizedMessage ?: "Failed to resolve dispatch."
            }
        }
    }
}

private fun computeStaffBearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
    val phi1 = Math.toRadians(lat1)
    val phi2 = Math.toRadians(lat2)
    val dLambda = Math.toRadians(lon2 - lon1)
    val y = sin(dLambda) * cos(phi2)
    val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
    val deg = Math.toDegrees(atan2(y, x))
    return ((deg + 360.0) % 360.0).toFloat()
}
