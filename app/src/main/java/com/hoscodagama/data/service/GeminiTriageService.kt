package com.hoscodagama.data.service

import android.content.Context
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.hoscodagama.R
import com.hoscodagama.core.OperationType
import com.hoscodagama.core.handleFirestoreError
import com.hoscodagama.data.model.AiTriageAssessment
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.DoctorChatMessage
import com.hoscodagama.data.model.EmergencyIncident
import com.hoscodagama.data.model.HealthDocument
import com.hoscodagama.data.model.Hospital
import com.hoscodagama.data.model.IncidentCategory
import com.hoscodagama.data.model.TriageLevel
import com.hoscodagama.data.model.TriageMessage
import com.hoscodagama.data.model.UserProfile
import com.hoscodagama.data.repository.GeminiTriageRepository
import com.hoscodagama.data.repository.RagContextRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.tasks.await
import java.util.Locale

private const val SERVICE_TAG = "GeminiTriageService"

/**
 * Snapshot of a patient's medical profile, historical dispatches/incidents,
 * prior triage chat records, and registered hospitals retrieved from Firestore.
 */
data class PatientMedicalContext(
    val patientUid: String,
    val profile: UserProfile?,
    val recentDispatches: List<DispatchRecord>,
    val incidentHistory: List<EmergencyIncident> = emptyList(),
    val recentTriageHistory: List<TriageMessage> = emptyList(),
    val hospitals: List<Hospital> = emptyList(),
    val fetchedAtMillis: Long = System.currentTimeMillis()
) {
    fun toPromptContext(
        query: String,
        userLat: Double,
        userLng: Double,
        ragRepository: RagContextRepository
    ): String {
        val baseContext = ragRepository.buildGroundedPromptContext(
            query = query,
            profile = profile,
            dispatches = recentDispatches,
            hospitals = hospitals,
            userLat = userLat,
            userLng = userLng
        )

        val incidentBlock = if (incidentHistory.isEmpty()) {
            "Past Incident History: None recorded"
        } else {
            incidentHistory.take(5).joinToString("\n") { incident ->
                "- Incident ${incident.id.take(8)}: Category=${incident.categoryEnum.label}, " +
                    "Triage=${incident.triageEnum.label}, Status=${incident.statusEnum.label}, " +
                    "Notes=${incident.notes.ifBlank { "None" }}, Summary=${incident.aiSummary.ifBlank { "None" }}"
            }
        }

        val triageSummaryBlock = if (recentTriageHistory.isEmpty()) {
            "Prior Triage Conversation Notes: None"
        } else {
            recentTriageHistory.takeLast(6).joinToString("\n") { msg ->
                "- [${msg.senderEnum.name} | ${msg.tagEnum.label}]: ${msg.text.take(220)}"
            }
        }

        return """
            $baseContext

            === FIRESTORE PATIENT INCIDENT & TRIAGE HISTORY ===
            $incidentBlock
            $triageSummaryBlock
        """.trimIndent()
    }
}

data class TriageAssessmentResult(
    val assessment: AiTriageAssessment,
    val patientContext: PatientMedicalContext,
    val groundedContextPrompt: String
)

/**
 * Service class coordinating Gemini AI triage inference (via Firebase AI Logic)
 * with live Firestore queries to load patient medical history, active/past dispatches,
 * incident logs, and hospital capacity as grounded context.
 */
class GeminiTriageService(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val ragContextRepository: RagContextRepository = RagContextRepository(),
    private val geminiTriageRepository: GeminiTriageRepository = GeminiTriageRepository()
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireSignedInUid(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before running AI triage.")
    }

    /**
     * Fetches the signed-in patient's Medical ID profile, recent SOS dispatches,
     * historical emergency incidents, optional triage message history, and hospital directory
     * directly from Firestore.
     */
    suspend fun fetchPatientMedicalHistory(
        patientUid: String? = null,
        includeTriageHistory: Boolean = true
    ): Result<PatientMedicalContext> {
        return try {
            val signedInUid = requireSignedInUid()
            val targetUid = patientUid?.trim()?.takeIf { it.isNotBlank() } ?: signedInUid
            check(targetUid == signedInUid) {
                "Signed-in user mismatch when reading patient medical history."
            }

            val context = coroutineScope {
                val profileDeferred = async { fetchUserProfile(targetUid) }
                val dispatchesDeferred = async { fetchCitizenDispatches(targetUid) }
                val incidentsDeferred = async { fetchCitizenIncidentHistory(targetUid) }
                val hospitalsDeferred = async { fetchRegisteredHospitals() }
                val triageHistoryDeferred = if (includeTriageHistory) {
                    async { fetchRecentTriageHistory(targetUid) }
                } else {
                    null
                }

                PatientMedicalContext(
                    patientUid = targetUid,
                    profile = profileDeferred.await(),
                    recentDispatches = dispatchesDeferred.await(),
                    incidentHistory = incidentsDeferred.await(),
                    recentTriageHistory = triageHistoryDeferred?.await().orEmpty(),
                    hospitals = hospitalsDeferred.await()
                )
            }
            Result.success(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(SERVICE_TAG, "Failed to fetch patient medical history from Firestore", e)
            Result.failure(e)
        }
    }

    /**
     * Loads the patient's medical history from Firestore and runs structured Gemini AI
     * symptom triage grounded in allergies, medications, conditions, vitals, and hospitals.
     */
    suspend fun assessSymptomsWithMedicalHistory(
        symptoms: String,
        userLat: Double = 37.7749,
        userLng: Double = -122.4194,
        patientUid: String? = null
    ): Result<TriageAssessmentResult> {
        val trimmedSymptoms = symptoms.trim()
        if (trimmedSymptoms.length < 4) {
            return Result.failure(
                IllegalArgumentException("Enter at least a brief symptom description for Gemini triage.")
            )
        }

        return try {
            val medicalContext = fetchPatientMedicalHistory(
                patientUid = patientUid,
                includeTriageHistory = false
            ).getOrThrow()

            val groundedPrompt = medicalContext.toPromptContext(
                query = trimmedSymptoms,
                userLat = userLat,
                userLng = userLng,
                ragRepository = ragContextRepository
            )

            val assessment = geminiTriageRepository.analyzeSymptomsStructured(
                symptoms = trimmedSymptoms,
                ragContext = groundedPrompt
            )

            Result.success(
                TriageAssessmentResult(
                    assessment = assessment,
                    patientContext = medicalContext,
                    groundedContextPrompt = groundedPrompt
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(SERVICE_TAG, "Gemini triage assessment timed out", e)
            Result.failure(
                IllegalStateException("Triage analysis timed out after 60 seconds. Please retry.", e)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(SERVICE_TAG, "Gemini AI triage assessment failed", e)
            Result.failure(e)
        }
    }

    /**
     * Fetches the patient's live Firestore medical history and streams a grounded Gemini AI
     * triage response chunk-by-chunk.
     */
    fun streamTriageChatWithMedicalHistory(
        userPrompt: String,
        historyOverride: List<TriageMessage>? = null,
        userLat: Double = 37.7749,
        userLng: Double = -122.4194,
        patientUid: String? = null
    ): Flow<String> = flow {
        val trimmedPrompt = userPrompt.trim()
        require(trimmedPrompt.isNotBlank()) { "Triage prompt cannot be empty." }

        val medicalContext = fetchPatientMedicalHistory(
            patientUid = patientUid,
            includeTriageHistory = historyOverride == null
        ).getOrThrow()

        val groundedPrompt = medicalContext.toPromptContext(
            query = trimmedPrompt,
            userLat = userLat,
            userLng = userLng,
            ragRepository = ragContextRepository
        )
        val chatHistory = historyOverride ?: medicalContext.recentTriageHistory

        geminiTriageRepository.streamTriageChat(
            history = chatHistory,
            userPrompt = trimmedPrompt,
            ragContext = groundedPrompt
        ).collect { partialReply ->
            emit(partialReply)
        }
    }

    /**
     * Fetches the patient's latest Medical ID and active SOS dispatch from Firestore,
     * generates a clinical SBAR responder handoff brief via Gemini, and persists it back
     * to `/users/{uid}`.
     */
    suspend fun generateAndSaveSbarBrief(patientUid: String? = null): Result<String> {
        return try {
            val medicalContext = fetchPatientMedicalHistory(
                patientUid = patientUid,
                includeTriageHistory = false
            ).getOrThrow()

            val profile = medicalContext.profile
                ?: return Result.failure(
                    IllegalStateException("Save your Citizen Medical ID first to generate a responder brief.")
                )

            val activeDispatch = medicalContext.recentDispatches.firstOrNull { !it.statusEnum.isTerminal }
            val brief = geminiTriageRepository.generateSbarHandoffBrief(
                profile = profile,
                activeDispatch = activeDispatch
            )

            val docPath = "users/${medicalContext.patientUid}"
            try {
                db.collection("users").document(medicalContext.patientUid)
                    .update(
                        mapOf(
                            "handoffBrief" to brief.trim().take(1500),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, docPath)
                throw e
            }

            Result.success(brief)
        } catch (e: TimeoutCancellationException) {
            Log.e(SERVICE_TAG, "SBAR generation timed out", e)
            Result.failure(IllegalStateException("SBAR generation timed out after 60 seconds.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(SERVICE_TAG, "Failed to generate and persist SBAR brief", e)
            Result.failure(e)
        }
    }

    /**
     * Extracts newly mentioned patient health record updates (allergies, medications, conditions,
     * blood type, vitals, emergency contact, symptoms) from a chat or voice conversation turn.
     */
    suspend fun extractHealthRecordUpdates(
        userMessage: String,
        assistantReply: String,
        currentProfile: UserProfile?
    ): com.hoscodagama.data.model.ExtractedHealthRecord {
        return geminiTriageRepository.extractHealthRecordFromConversation(
            userMessage = userMessage,
            assistantReply = assistantReply,
            currentProfile = currentProfile
        )
    }

    suspend fun fetchSharedHealthPortfolio(patientUid: String): List<HealthDocument> {
        if (patientUid.isBlank()) return emptyList()
        val path = "users/$patientUid/health_documents"
        return try {
            db.collection("users").document(patientUid)
                .collection("health_documents")
                .whereEqualTo("sharedWithHospitals", true)
                .get()
                .await()
                .toObjects(
                    HealthDocument::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                .sortedByDescending { it.createdAt?.seconds ?: 0L }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            emptyList()
        }
    }

    suspend fun generateDoctorHandoffFromCitizenReport(
        citizenReportOrChat: String,
        profile: UserProfile?,
        category: IncidentCategory,
        triageLevel: TriageLevel
    ): String {
        return geminiTriageRepository.generateDoctorClinicalBrief(
            citizenReportOrChat = citizenReportOrChat,
            profile = profile,
            category = category,
            triageLevel = triageLevel
        )
    }

    fun streamDoctorClinicalAssistant(
        doctorName: String,
        doctorDepartment: String,
        dispatch: DispatchRecord,
        chatHistory: List<DoctorChatMessage>,
        doctorPrompt: String
    ): Flow<String> = flow {
        val trimmed = doctorPrompt.trim()
        require(trimmed.isNotBlank()) { "Physician prompt cannot be empty." }
        val sharedDocs = fetchSharedHealthPortfolio(dispatch.citizenUid)
        val doctorContext = ragContextRepository.buildDoctorClinicalContext(
            dispatch = dispatch,
            sharedDocuments = sharedDocs
        )
        geminiTriageRepository.streamDoctorClinicalAssistant(
            doctorName = doctorName,
            doctorDepartment = doctorDepartment,
            doctorContextBlock = doctorContext,
            chatHistory = chatHistory,
            doctorPrompt = trimmed
        ).collect { partial ->
            emit(partial)
        }
    }

    /**
     * Allows authorized hospital staff (or the dispatch owner) to run an AI triage
     * re-assessment on an existing Firestore dispatch record using its embedded medical history
     * snapshot and registered hospital context.
     */
    suspend fun assessIncomingDispatchForStaff(dispatchId: String): Result<AiTriageAssessment> {
        val cleanId = dispatchId.trim()
        if (cleanId.isBlank()) {
            return Result.failure(IllegalArgumentException("Dispatch ID must not be blank."))
        }

        return try {
            requireSignedInUid()
            val docPath = "dispatches/$cleanId"
            val dispatch = try {
                val snapshot = db.collection("dispatches").document(cleanId).get().await()
                if (!snapshot.exists()) {
                    return Result.failure(IllegalStateException("Dispatch $cleanId not found in Firestore."))
                }
                snapshot.toObject(
                    DispatchRecord::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ) ?: return Result.failure(IllegalStateException("Unable to decode dispatch $cleanId."))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.GET, docPath)
                throw e
            }

            val hospitals = fetchRegisteredHospitals()
            val snapshotProfile = UserProfile(
                userId = dispatch.citizenUid,
                email = dispatch.citizenEmail,
                displayName = dispatch.citizenName,
                bloodType = dispatch.bloodType,
                allergies = dispatch.allergies,
                medications = dispatch.medications,
                conditions = dispatch.conditions,
                handoffBrief = dispatch.handoffBrief,
                latestHeartRateBpm = dispatch.heartRateBpm,
                latestSpo2Percent = dispatch.spo2Percent,
                latestBp = dispatch.bpText,
                latestRhythmStatus = dispatch.rhythmStatus
            )
            val query = dispatch.notes.ifBlank {
                "${dispatch.categoryEnum.label} (${dispatch.triageEnum.label}), HR ${dispatch.heartRateBpm} BPM, SpO2 ${dispatch.spo2Percent}%"
            }
            val groundedContext = ragContextRepository.buildGroundedPromptContext(
                query = query,
                profile = snapshotProfile,
                dispatches = listOf(dispatch),
                hospitals = hospitals,
                userLat = dispatch.latitude,
                userLng = dispatch.longitude
            )

            val assessment = geminiTriageRepository.analyzeSymptomsStructured(
                symptoms = query,
                ragContext = groundedContext
            )
            Result.success(assessment)
        } catch (e: TimeoutCancellationException) {
            Log.e(SERVICE_TAG, "Staff dispatch assessment timed out", e)
            Result.failure(IllegalStateException("Dispatch triage timed out after 60 seconds.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(SERVICE_TAG, "Staff dispatch assessment failed", e)
            Result.failure(e)
        }
    }

    private suspend fun fetchUserProfile(uid: String): UserProfile? {
        val docPath = "users/$uid"
        return try {
            val snapshot = db.collection("users").document(uid).get().await()
            if (snapshot.exists()) {
                snapshot.toObject(
                    UserProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, docPath)
            Log.w(SERVICE_TAG, "Continuing AI triage without users/$uid profile snapshot", e)
            null
        }
    }

    private suspend fun fetchCitizenDispatches(uid: String): List<DispatchRecord> {
        val path = "dispatches"
        return try {
            val snapshot = db.collection("dispatches")
                .whereEqualTo("citizenUid", uid)
                .get()
                .await()
            snapshot.toObjects(
                DispatchRecord::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).sortedByDescending { it.createdAt?.seconds ?: 0L }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Log.w(SERVICE_TAG, "Continuing AI triage without citizen dispatch history", e)
            emptyList()
        }
    }

    private suspend fun fetchCitizenIncidentHistory(uid: String): List<EmergencyIncident> {
        val path = "users/$uid/incidents"
        return try {
            val snapshot = db.collection("users").document(uid)
                .collection("incidents")
                .get()
                .await()
            snapshot.toObjects(
                EmergencyIncident::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).sortedByDescending { it.createdAt?.seconds ?: 0L }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Log.w(SERVICE_TAG, "Continuing AI triage without incidents subcollection", e)
            emptyList()
        }
    }

    private suspend fun fetchRecentTriageHistory(uid: String): List<TriageMessage> {
        val path = "users/$uid/triage_messages"
        return try {
            val snapshot = db.collection("users").document(uid)
                .collection("triage_messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .get()
                .await()
            snapshot.toObjects(
                TriageMessage::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).takeLast(14)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Log.w(SERVICE_TAG, "Continuing AI triage without triage chat subcollection", e)
            emptyList()
        }
    }

    private suspend fun fetchRegisteredHospitals(): List<Hospital> {
        val path = "hospitals"
        return try {
            val snapshot = db.collection("hospitals").get().await()
            snapshot.toObjects(
                Hospital::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ).sortedBy { it.name.lowercase(Locale.US) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Log.w(SERVICE_TAG, "Continuing AI triage without registered hospitals snapshot", e)
            emptyList()
        }
    }
}
