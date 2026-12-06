package com.hoscodagama.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AppRole(val label: String) {
    CITIZEN("CITIZEN"),
    DOCTOR("DOCTOR"),
    DRIVER("DRIVER");

    companion object {
        fun fromRaw(raw: String?): AppRole =
            entries.firstOrNull { it.name == raw?.uppercase() } ?: CITIZEN
    }
}

enum class AuthPortalMode(val label: String) {
    CITIZEN_PORTAL("Citizen Login / Register"),
    HOSPITAL_STAFF_PORTAL("Hospital Staff (Doctor / Driver)")
}

enum class DutyStatus(val label: String) {
    ON_DUTY("ON DUTY"),
    PAUSED("DUTY PAUSED"),
    OFF_DUTY("OFF DUTY");

    companion object {
        fun fromRaw(raw: String?): DutyStatus =
            entries.firstOrNull { it.name == raw?.uppercase() } ?: ON_DUTY
    }
}

enum class IncidentCategory(val label: String, val defaultUnit: String) {
    CARDIAC("Cardiac / Chest Pain", "MED-UNIT-402"),
    TRAUMA("Trauma / Bleeding", "TRAUMA-UNIT-108"),
    RESPIRATORY("Respiratory / Airway", "ALS-UNIT-214"),
    NEURO("Neurological / Stroke", "NEURO-UNIT-305"),
    GENERAL("General Urgent Care", "EMT-UNIT-119");

    companion object {
        fun fromRaw(raw: String?): IncidentCategory =
            entries.firstOrNull { it.name == raw } ?: GENERAL
    }
}

enum class TriageLevel(val label: String, val priorityCode: String) {
    IMMEDIATE("Immediate (Code Red)", "P1"),
    URGENT("Urgent (Delayed)", "P2"),
    MINIMAL("Minimal (Stable)", "P3");

    companion object {
        fun fromRaw(raw: String?): TriageLevel =
            entries.firstOrNull { it.name == raw } ?: URGENT
    }
}

enum class DispatchStatus(val label: String) {
    DISPATCHED("Assigned"),
    EN_ROUTE_TO_PATIENT("Heading to Citizen"),
    PATIENT_ONBOARDED("At the Scene"),
    EN_ROUTE_TO_HOSPITAL("Heading to Hospital"),
    ARRIVED_AT_ER("At the Hospital"),
    RESOLVED("Completed"),
    CANCELLED("Cancelled");

    val isTerminal: Boolean
        get() = this == RESOLVED || this == CANCELLED

    val isOnboardedInTransit: Boolean
        get() = this == PATIENT_ONBOARDED || this == EN_ROUTE_TO_HOSPITAL

    companion object {
        fun fromRaw(raw: String?): DispatchStatus =
            entries.firstOrNull { it.name == raw } ?: DISPATCHED
    }
}

enum class IncidentStatus(val label: String) {
    DISPATCHED("Assigned"),
    EN_ROUTE("Heading to Citizen"),
    ON_SCENE("At the Scene"),
    RESOLVED("Completed"),
    CANCELLED("Cancelled");

    val isTerminal: Boolean
        get() = this == RESOLVED || this == CANCELLED

    companion object {
        fun fromRaw(raw: String?): IncidentStatus =
            entries.firstOrNull { it.name == raw } ?: DISPATCHED
    }
}

enum class MessageSender {
    USER,
    MODEL;

    companion object {
        fun fromRaw(raw: String?): MessageSender =
            entries.firstOrNull { it.name == raw } ?: MODEL
    }
}

enum class TriageTag(val label: String) {
    IMMEDIATE("IMMEDIATE"),
    URGENT("URGENT"),
    MINIMAL("MINIMAL"),
    INFO("PROTOCOL");

    companion object {
        fun fromRaw(raw: String?): TriageTag =
            entries.firstOrNull { it.name == raw } ?: INFO
    }
}

val BLOOD_TYPE_OPTIONS = listOf("O+", "O-", "A+", "A-", "B+", "B-", "AB+", "AB-", "UNKNOWN")

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "Citizen",
    val role: String = "CITIZEN",
    val hospitalId: String = "",
    val hospitalName: String = "",
    val department: String = "",
    val unitCallsign: String = "",
    val dutyStatus: String = DutyStatus.ON_DUTY.name,
    val latitude: Double = 37.7790,
    val longitude: Double = -122.4150,
    val bloodType: String = "UNKNOWN",
    val allergies: String = "",
    val medications: String = "",
    val conditions: String = "",
    val emergencyContactName: String = "",
    val emergencyContactPhone: String = "",
    val organDonor: Boolean = false,
    val handoffBrief: String = "",
    val insuranceSummary: String = "",
    val healthDocumentsCount: Long = 0L,
    val latestHeartRateBpm: Long = 76L,
    val latestSpo2Percent: Long = 98L,
    val latestBp: String = "120/80",
    val latestRhythmStatus: String = "Sinus Rhythm",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val resolvedUid: String get() = uid.ifBlank { userId.ifBlank { id } }
    val roleEnum: AppRole get() = AppRole.fromRaw(role)
}

enum class HealthDocumentCategory(val label: String) {
    INSURANCE("Insurance Card"),
    HEALTH_RECORD("Health Record"),
    LAB_REPORT("Lab / Imaging"),
    PRESCRIPTION("Prescription"),
    PHOTO("Medical Photo");

    companion object {
        fun fromRaw(raw: String?): HealthDocumentCategory =
            entries.firstOrNull { it.name == raw?.uppercase() } ?: HEALTH_RECORD
    }
}

@Keep
@IgnoreExtraProperties
data class HealthDocument(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "Medical Document",
    val category: String = HealthDocumentCategory.HEALTH_RECORD.name,
    val mimeType: String = "image/jpeg",
    val fileSizeBytes: Long = 0L,
    val localUri: String = "",
    val thumbnailBase64: String = "",
    val extractedNote: String = "",
    val sharedWithHospitals: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val categoryEnum: HealthDocumentCategory get() = HealthDocumentCategory.fromRaw(category)
}

@Keep
@IgnoreExtraProperties
data class Hospital(
    @DocumentId val id: String = "",
    val hospitalId: String = "",
    val name: String = "",
    val address: String = "",
    val phone: String = "",
    val latitude: Double = 37.7790,
    val longitude: Double = -122.4150,
    val erWaitMinutes: Long = 8L,
    val icuBedsAvailable: Long = 6L,
    val specialties: List<String> = emptyList(),
    val staffEmails: List<String> = emptyList(),
    val doctorCount: Long = 0L,
    val driverCount: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class StaffMember(
    @DocumentId val id: String = "",
    val email: String = "",
    val displayName: String = "",
    val role: String = "DOCTOR",
    val hospitalId: String = "",
    val hospitalName: String = "",
    val department: String = "",
    val unitCallsign: String = "",
    val dutyStatus: String = DutyStatus.ON_DUTY.name,
    val latitude: Double = 37.7790,
    val longitude: Double = -122.4150,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val roleEnum: AppRole get() = AppRole.fromRaw(role)
    val dutyEnum: DutyStatus get() = DutyStatus.fromRaw(dutyStatus)
}

@Keep
@IgnoreExtraProperties
data class DispatchRecord(
    @DocumentId val id: String = "",
    val citizenUid: String = "",
    val citizenName: String = "Citizen",
    val citizenEmail: String = "",
    val hospitalId: String = "unassigned",
    val hospitalName: String = "Nearest Grid ER",
    val hospitalStaffEmails: List<String> = emptyList(),
    val assignedDriverEmail: String = "",
    val assignedDriverName: String = "",
    val assignedUnit: String = "MED-UNIT-402",
    val bloodType: String = "UNKNOWN",
    val allergies: String = "",
    val conditions: String = "",
    val medications: String = "",
    val emergencyContactName: String = "",
    val emergencyContactPhone: String = "",
    val organDonor: Boolean = false,
    val handoffBrief: String = "",
    val doctorBrief: String = "",
    val insuranceSummary: String = "",
    val healthDocumentsCount: Long = 0L,
    val category: String = IncidentCategory.GENERAL.name,
    val triageLevel: String = TriageLevel.URGENT.name,
    val status: String = DispatchStatus.DISPATCHED.name,
    val etaMinutes: Long = 6L,
    val heartRateBpm: Long = 88L,
    val spo2Percent: Long = 98L,
    val bpText: String = "120/80",
    val rhythmStatus: String = "Sinus Rhythm",
    val notes: String = "",
    val aiSummary: String = "",
    val latitude: Double = 37.7749,
    val longitude: Double = -122.4194,
    val locationLabel: String = "Sector 7G · Live GPS",
    val pickupAddress: String = "",
    val traumaBay: String = "",
    val admittingDiagnosis: String = "",
    val treatmentNotes: String = "",
    val treatmentNotesVerified: Boolean = false,
    val verifiedByDoctorName: String = "",
    val driverLat: Double = 37.7710,
    val driverLng: Double = -122.4140,
    val driverHeading: Double = 0.0,
    val driverSpeedMps: Double = 0.0,
    val driverAccuracyMeters: Double = 0.0,
    val driverLocationUpdatedAt: Timestamp? = null,
    val hospitalLat: Double = 37.7790,
    val hospitalLng: Double = -122.4150,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val categoryEnum: IncidentCategory get() = IncidentCategory.fromRaw(category)
    val triageEnum: TriageLevel get() = TriageLevel.fromRaw(triageLevel)
    val statusEnum: DispatchStatus get() = DispatchStatus.fromRaw(status)
    val displayPickupAddress: String get() = pickupAddress.ifBlank { locationLabel }
}

@Keep
@IgnoreExtraProperties
data class EmergencyIncident(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = IncidentCategory.GENERAL.name,
    val triageLevel: String = TriageLevel.URGENT.name,
    val status: String = IncidentStatus.DISPATCHED.name,
    val notes: String = "",
    val aiSummary: String = "",
    val assignedUnit: String = "MED-UNIT-402",
    val etaMinutes: Long = 6L,
    val latitude: Double = 37.7749,
    val longitude: Double = -122.4194,
    val locationLabel: String = "Sector 7G · Live GPS",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val categoryEnum: IncidentCategory get() = IncidentCategory.fromRaw(category)
    val triageEnum: TriageLevel get() = TriageLevel.fromRaw(triageLevel)
    val statusEnum: IncidentStatus get() = IncidentStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class TriageMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val sender: String = MessageSender.MODEL.name,
    val text: String = "",
    val triageTag: String = TriageTag.INFO.name,
    @ServerTimestamp val createdAt: Timestamp? = null
) {
    val senderEnum: MessageSender get() = MessageSender.fromRaw(sender)
    val tagEnum: TriageTag get() = TriageTag.fromRaw(triageTag)
}

data class DoctorChatMessage(
    val id: String,
    val isDoctor: Boolean,
    val text: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

data class AiTriageAssessment(
    val triageLevel: TriageLevel,
    val suggestedCategory: IncidentCategory,
    val headline: String,
    val immediateSteps: List<String>,
    val responderSummary: String,
    val doctorClinicalSummary: String = responderSummary
)

data class GridEmergencyNode(
    val id: String,
    val title: String,
    val subtitle: String,
    val nodeType: GridNodeType,
    val latitude: Double,
    val longitude: Double,
    val etaMinutes: Int,
    val bearingDegrees: Float = 0f
)

data class ExtractedHealthRecord(
    val bloodType: String? = null,
    val allergies: List<String> = emptyList(),
    val medications: List<String> = emptyList(),
    val conditions: List<String> = emptyList(),
    val emergencyContactName: String? = null,
    val emergencyContactPhone: String? = null,
    val organDonor: Boolean? = null,
    val heartRateBpm: Long? = null,
    val spo2Percent: Long? = null,
    val bpText: String? = null,
    val rhythmStatus: String? = null,
    val symptomsNote: String? = null,
    val suggestedCategory: IncidentCategory? = null,
    val suggestedTriageLevel: TriageLevel? = null,
    val shouldAlertHospital: Boolean = false
) {
    val hasProfileUpdates: Boolean
        get() = !bloodType.isNullOrBlank() ||
            allergies.isNotEmpty() ||
            medications.isNotEmpty() ||
            conditions.isNotEmpty() ||
            !emergencyContactName.isNullOrBlank() ||
            !emergencyContactPhone.isNullOrBlank() ||
            organDonor != null ||
            heartRateBpm != null ||
            spo2Percent != null ||
            !bpText.isNullOrBlank() ||
            !rhythmStatus.isNullOrBlank() ||
            !symptomsNote.isNullOrBlank()
}

enum class GridNodeType {
    TRAUMA_CENTER,
    AMBULANCE_UNIT,
    AED_STATION
}

sealed interface SessionResolution {
    data object Loading : SessionResolution
    data class Citizen(val uid: String, val email: String, val displayName: String) : SessionResolution
    data class Staff(val uid: String, val staffMember: StaffMember) : SessionResolution
    data class DeniedStaff(val email: String, val message: String) : SessionResolution
}

sealed interface LiveVoiceState {
    data object Idle : LiveVoiceState
    data object Connecting : LiveVoiceState
    data class Active(
        val patientMemorySummary: String,
        val hospitalCount: Int,
        val ragToolEvents: List<String> = emptyList(),
        val latestUserTranscript: String = "",
        val latestAssistantTranscript: String = ""
    ) : LiveVoiceState
    data class Error(val message: String) : LiveVoiceState
}
