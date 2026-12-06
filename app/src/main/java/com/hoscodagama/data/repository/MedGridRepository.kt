package com.hoscodagama.data.repository

import android.content.Context
import com.hoscodagama.R
import com.hoscodagama.core.OperationType
import com.hoscodagama.core.handleFirestoreError
import com.hoscodagama.data.model.AppRole
import com.hoscodagama.data.model.BLOOD_TYPE_OPTIONS
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.DispatchStatus
import com.hoscodagama.data.model.DutyStatus
import com.hoscodagama.data.model.HealthDocument
import com.hoscodagama.data.model.HealthDocumentCategory
import com.hoscodagama.data.model.Hospital
import com.hoscodagama.data.model.IncidentCategory
import com.hoscodagama.data.model.MessageSender
import com.hoscodagama.data.model.SessionResolution
import com.hoscodagama.data.model.StaffMember
import com.hoscodagama.data.model.TriageLevel
import com.hoscodagama.data.model.TriageMessage
import com.hoscodagama.data.model.TriageTag
import com.hoscodagama.data.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class MedGridRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    suspend fun resolveSessionForUser(user: FirebaseUser): SessionResolution {
        val uid = user.uid
        val email = user.email.orEmpty().trim()
        val displayName = user.displayName?.trim()?.ifBlank { null }
            ?: email.substringBefore("@").ifBlank { "Citizen" }

        val userDoc = try {
            val snap = db.collection("users").document(uid).get().await()
            if (snap.exists()) {
                snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "users/$uid")
            null
        }

        val directoryStaff = lookupStaffMemberByEmail(email)

        if (userDoc != null) {
            return when (userDoc.roleEnum) {
                AppRole.DOCTOR, AppRole.DRIVER -> {
                    val staffMember = StaffMember(
                        id = directoryStaff?.id ?: uid,
                        email = userDoc.email.ifBlank { email }.lowercase(Locale.US),
                        displayName = userDoc.displayName.ifBlank { directoryStaff?.displayName ?: displayName },
                        role = userDoc.roleEnum.name,
                        hospitalId = userDoc.hospitalId.ifBlank { directoryStaff?.hospitalId.orEmpty() },
                        hospitalName = userDoc.hospitalName.ifBlank {
                            directoryStaff?.hospitalName.orEmpty().ifBlank { "Hoscodagama Medical Center" }
                        },
                        department = userDoc.department.ifBlank {
                            directoryStaff?.department.orEmpty().ifBlank {
                                if (userDoc.roleEnum == AppRole.DOCTOR) "Emergency Medicine" else "ALS Ambulance Fleet"
                            }
                        },
                        unitCallsign = userDoc.unitCallsign.ifBlank {
                            directoryStaff?.unitCallsign.orEmpty().ifBlank {
                                if (userDoc.roleEnum == AppRole.DRIVER) "MED-UNIT-101" else ""
                            }
                        },
                        dutyStatus = userDoc.dutyStatus.ifBlank { directoryStaff?.dutyStatus ?: DutyStatus.ON_DUTY.name },
                        latitude = directoryStaff?.latitude ?: userDoc.latitude,
                        longitude = directoryStaff?.longitude ?: userDoc.longitude
                    )
                    SessionResolution.Staff(uid = uid, staffMember = staffMember)
                }
                AppRole.CITIZEN -> {
                    // If user is pre-registered in staff_directory by email & authenticated via Google, honor staff_directory role
                    if (directoryStaff != null) {
                        SessionResolution.Staff(uid = uid, staffMember = directoryStaff)
                    } else {
                        SessionResolution.Citizen(
                            uid = uid,
                            email = userDoc.email.ifBlank { email },
                            displayName = userDoc.displayName.ifBlank { displayName }
                        )
                    }
                }
            }
        }

        if (directoryStaff != null) {
            return SessionResolution.Staff(uid = uid, staffMember = directoryStaff)
        }

        val isPasswordAuth = user.providerData.any { it.providerId == "password" }
        if (isPasswordAuth) {
            return SessionResolution.DeniedStaff(
                email = email,
                message = "Access denied: \"$email\" is not registered with a Doctor or Driver profile in Hoscodagama. Contact your Hospital Admin Web Portal."
            )
        }

        // First-time Google Sign-In Citizen: create users/{uid} with role = "CITIZEN"
        ensureUserProfile(userId = uid, email = email, displayName = displayName)
        return SessionResolution.Citizen(uid = uid, email = email, displayName = displayName)
    }

    suspend fun lookupStaffMemberByEmail(email: String): StaffMember? {
        val normalized = email.trim().lowercase(Locale.US)
        if (normalized.isBlank()) return null
        return try {
            val snapshot = db.collection("staff_directory").document(normalized).get().await()
            if (snapshot.exists()) {
                snapshot.toObject(
                    StaffMember::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            } else {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun observeStaffMember(email: String): Flow<StaffMember?> = flow {
        val normalized = email.trim().lowercase(Locale.US)
        require(normalized.isNotBlank()) { "Staff email must not be blank" }
        val path = "staff_directory/$normalized"
        emitAll(
            db.collection("staff_directory").document(normalized)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            StaffMember::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeStaffMemberBySession(uid: String, email: String): Flow<StaffMember?> = flow {
        val normalized = email.trim().lowercase(Locale.US)
        val hasDirectoryDoc = normalized.isNotBlank() && try {
            db.collection("staff_directory").document(normalized).get().await().exists()
        } catch (_: Exception) {
            false
        }
        if (hasDirectoryDoc) {
            emitAll(observeStaffMember(normalized))
        } else {
            emitAll(
                observeUserProfile(uid).map { profile ->
                    if (profile != null && (profile.roleEnum == AppRole.DOCTOR || profile.roleEnum == AppRole.DRIVER)) {
                        StaffMember(
                            id = uid,
                            email = profile.email.ifBlank { normalized },
                            displayName = profile.displayName,
                            role = profile.roleEnum.name,
                            hospitalId = profile.hospitalId,
                            hospitalName = profile.hospitalName.ifBlank { "Hoscodagama Medical Center" },
                            department = profile.department,
                            unitCallsign = profile.unitCallsign,
                            dutyStatus = profile.dutyStatus,
                            latitude = profile.latitude,
                            longitude = profile.longitude
                        )
                    } else {
                        null
                    }
                }
            )
        }
    }

    suspend fun updateStaffDutyStatus(
        email: String,
        dutyStatus: DutyStatus,
        latitude: Double? = null,
        longitude: Double? = null,
        uid: String? = null
    ): Result<Unit> {
        val normalized = email.trim().lowercase(Locale.US)
        val docPath = "staff_directory/$normalized"
        return try {
            val activeUid = uid ?: requireUserId()
            val updates = mutableMapOf<String, Any>(
                "dutyStatus" to dutyStatus.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (latitude != null && longitude != null) {
                updates["latitude"] = latitude.coerceIn(-90.0, 90.0)
                updates["longitude"] = longitude.coerceIn(-180.0, 180.0)
            }
            var updatedAny = false
            if (normalized.isNotBlank()) {
                val dirRef = db.collection("staff_directory").document(normalized)
                val dirSnap = runCatching { dirRef.get().await() }.getOrNull()
                if (dirSnap?.exists() == true) {
                    dirRef.update(updates).await()
                    updatedAny = true
                }
            }
            val userRef = db.collection("users").document(activeUid)
            val userSnap = runCatching { userRef.get().await() }.getOrNull()
            val userRole = userSnap?.getString("role")?.uppercase(Locale.US)
            if (userSnap?.exists() == true && (userRole == "DOCTOR" || userRole == "DRIVER")) {
                userRef.update(updates).await()
                updatedAny = true
            }
            if (!updatedAny && normalized.isNotBlank()) {
                db.collection("staff_directory").document(normalized).update(updates).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeHospitals(): Flow<List<Hospital>> = flow {
        val path = "hospitals"
        emitAll(
            db.collection("hospitals")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Hospital::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.name }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfile(
        userId: String,
        email: String,
        displayName: String
    ): Result<Unit> {
        val docPath = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                val safeName = displayName.trim().ifBlank { "Citizen" }.take(80)
                val safeEmail = email.trim().take(160)
                val payload = mapOf(
                    "uid" to uid,
                    "userId" to uid,
                    "email" to safeEmail,
                    "displayName" to safeName,
                    "role" to "CITIZEN",
                    "bloodType" to "UNKNOWN",
                    "allergies" to "",
                    "medications" to "",
                    "conditions" to "",
                    "emergencyContactName" to "",
                    "emergencyContactPhone" to "",
                    "organDonor" to false,
                    "latestHeartRateBpm" to 76L,
                    "latestSpo2Percent" to 98L,
                    "latestBp" to "120/80",
                    "latestRhythmStatus" to "Sinus Rhythm",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateMedicalProfile(
        userId: String,
        displayName: String,
        email: String,
        bloodType: String,
        allergies: String,
        medications: String,
        conditions: String,
        emergencyContactName: String,
        emergencyContactPhone: String,
        organDonor: Boolean,
        latestHeartRateBpm: Long = 76L,
        latestSpo2Percent: Long = 98L,
        latestBp: String = "120/80",
        latestRhythmStatus: String = "Sinus Rhythm",
        insuranceSummary: String? = null,
        healthDocumentsCount: Long? = null
    ): Result<Unit> {
        val docPath = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val safeName = displayName.trim().ifBlank { "Citizen" }.take(80)
            val safeBlood = if (bloodType in BLOOD_TYPE_OPTIONS) bloodType else "UNKNOWN"
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                val createPayload = mutableMapOf<String, Any>(
                    "uid" to uid,
                    "userId" to uid,
                    "email" to email.trim().take(160),
                    "displayName" to safeName,
                    "role" to "CITIZEN",
                    "bloodType" to safeBlood,
                    "allergies" to allergies.trim().take(300),
                    "medications" to medications.trim().take(300),
                    "conditions" to conditions.trim().take(300),
                    "emergencyContactName" to emergencyContactName.trim().take(80),
                    "emergencyContactPhone" to emergencyContactPhone.trim().take(30),
                    "organDonor" to organDonor,
                    "latestHeartRateBpm" to latestHeartRateBpm.coerceIn(20L, 260L),
                    "latestSpo2Percent" to latestSpo2Percent.coerceIn(50L, 100L),
                    "latestBp" to latestBp.trim().ifBlank { "120/80" }.take(24),
                    "latestRhythmStatus" to latestRhythmStatus.trim().ifBlank { "Sinus Rhythm" }.take(60),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (insuranceSummary != null) {
                    createPayload["insuranceSummary"] = insuranceSummary.trim().take(300)
                }
                if (healthDocumentsCount != null) {
                    createPayload["healthDocumentsCount"] = healthDocumentsCount.coerceIn(0L, 500L)
                }
                docRef.set(createPayload).await()
            } else {
                val updatePayload = mutableMapOf<String, Any>(
                    "uid" to uid,
                    "email" to email.trim().take(160),
                    "displayName" to safeName,
                    "bloodType" to safeBlood,
                    "allergies" to allergies.trim().take(300),
                    "medications" to medications.trim().take(300),
                    "conditions" to conditions.trim().take(300),
                    "emergencyContactName" to emergencyContactName.trim().take(80),
                    "emergencyContactPhone" to emergencyContactPhone.trim().take(30),
                    "organDonor" to organDonor,
                    "latestHeartRateBpm" to latestHeartRateBpm.coerceIn(20L, 260L),
                    "latestSpo2Percent" to latestSpo2Percent.coerceIn(50L, 100L),
                    "latestBp" to latestBp.trim().ifBlank { "120/80" }.take(24),
                    "latestRhythmStatus" to latestRhythmStatus.trim().ifBlank { "Sinus Rhythm" }.take(60),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (snapshot.getString("userId").isNullOrBlank()) {
                    updatePayload["userId"] = uid
                }
                if (insuranceSummary != null) {
                    updatePayload["insuranceSummary"] = insuranceSummary.trim().take(300)
                }
                if (healthDocumentsCount != null) {
                    updatePayload["healthDocumentsCount"] = healthDocumentsCount.coerceIn(0L, 500L)
                }
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncMedicalProfileToActiveDispatches(
        userId: String,
        displayName: String? = null,
        bloodType: String? = null,
        allergies: String? = null,
        medications: String? = null,
        conditions: String? = null,
        emergencyContactName: String? = null,
        emergencyContactPhone: String? = null,
        organDonor: Boolean? = null,
        handoffBrief: String? = null,
        doctorBrief: String? = null,
        insuranceSummary: String? = null,
        healthDocumentsCount: Long? = null,
        heartRateBpm: Long? = null,
        spo2Percent: Long? = null,
        bpText: String? = null,
        rhythmStatus: String? = null
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val activeSnaps = db.collection("dispatches")
                .whereEqualTo("citizenUid", uid)
                .get()
                .await()
            val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            if (!displayName.isNullOrBlank()) updates["citizenName"] = displayName.trim().take(80)
            if (!bloodType.isNullOrBlank()) updates["bloodType"] = bloodType.take(16)
            if (allergies != null) updates["allergies"] = allergies.trim().take(300)
            if (medications != null) updates["medications"] = medications.trim().take(300)
            if (conditions != null) updates["conditions"] = conditions.trim().take(300)
            if (emergencyContactName != null) updates["emergencyContactName"] = emergencyContactName.trim().take(80)
            if (emergencyContactPhone != null) updates["emergencyContactPhone"] = emergencyContactPhone.trim().take(30)
            if (organDonor != null) updates["organDonor"] = organDonor
            if (handoffBrief != null) updates["handoffBrief"] = handoffBrief.trim().take(1500)
            if (doctorBrief != null) updates["doctorBrief"] = doctorBrief.trim().take(1500)
            if (insuranceSummary != null) updates["insuranceSummary"] = insuranceSummary.trim().take(300)
            if (healthDocumentsCount != null) updates["healthDocumentsCount"] = healthDocumentsCount.coerceIn(0L, 500L)
            if (heartRateBpm != null) updates["heartRateBpm"] = heartRateBpm.coerceIn(20L, 260L)
            if (spo2Percent != null) updates["spo2Percent"] = spo2Percent.coerceIn(50L, 100L)
            if (!bpText.isNullOrBlank()) updates["bpText"] = bpText.trim().take(24)
            if (!rhythmStatus.isNullOrBlank()) updates["rhythmStatus"] = rhythmStatus.trim().take(60)

            val activeDocs = activeSnaps.documents.filter { doc ->
                val status = doc.getString("status")
                status != DispatchStatus.RESOLVED.name && status != DispatchStatus.CANCELLED.name
            }
            if (activeDocs.isNotEmpty() && updates.size > 1) {
                val batch = db.batch()
                activeDocs.forEach { doc -> batch.update(doc.reference, updates) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "dispatches")
            Result.failure(e)
        }
    }

    suspend fun saveHandoffBrief(
        userId: String,
        brief: String,
        fallbackEmail: String = "",
        fallbackName: String = "Citizen"
    ): Result<Unit> {
        val docPath = "users/$userId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val trimmedBrief = brief.trim().take(1500)
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                ensureUserProfile(userId = uid, email = fallbackEmail, displayName = fallbackName)
            }
            docRef.update(
                mapOf(
                    "handoffBrief" to trimmedBrief,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            runCatching {
                syncMedicalProfileToActiveDispatches(
                    userId = uid,
                    handoffBrief = trimmedBrief,
                    doctorBrief = trimmedBrief
                )
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeHealthDocuments(userId: String): Flow<List<HealthDocument>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/health_documents"
        emitAll(
            db.collection("users").document(userId).collection("health_documents")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        HealthDocument::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun fetchSharedHealthDocumentsForPatient(patientUid: String): List<HealthDocument> {
        if (patientUid.isBlank()) return emptyList()
        return runCatching {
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
        }.onFailure { err ->
            handleFirestoreError(err as? Exception ?: Exception(err), OperationType.LIST, "users/$patientUid/health_documents")
        }.getOrDefault(emptyList())
    }

    suspend fun addHealthDocument(
        userId: String,
        title: String,
        category: HealthDocumentCategory,
        mimeType: String,
        fileSizeBytes: Long,
        localUri: String,
        thumbnailBase64: String,
        extractedNote: String,
        sharedWithHospitals: Boolean
    ): Result<String> {
        var docPath = "users/$userId/health_documents"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val docRef = db.collection("users").document(uid)
                .collection("health_documents").document()
            docPath = docRef.path
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "title" to title.trim().ifBlank { "Medical Document" }.take(160),
                "category" to category.name,
                "mimeType" to mimeType.trim().ifBlank { "application/octet-stream" }.take(120),
                "fileSizeBytes" to fileSizeBytes.coerceIn(0L, 200_000_000L),
                "localUri" to localUri.trim().take(1000),
                "thumbnailBase64" to thumbnailBase64.take(390_000),
                "extractedNote" to extractedNote.trim().take(500),
                "sharedWithHospitals" to sharedWithHospitals,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            refreshPortfolioSummaryOnProfileAndDispatches(uid)
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleHealthDocumentSharing(
        userId: String,
        documentId: String,
        sharedWithHospitals: Boolean
    ): Result<Unit> {
        val docPath = "users/$userId/health_documents/$documentId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            db.collection("users").document(uid)
                .collection("health_documents").document(documentId)
                .update(
                    mapOf(
                        "sharedWithHospitals" to sharedWithHospitals,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            refreshPortfolioSummaryOnProfileAndDispatches(uid)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteHealthDocument(userId: String, documentId: String): Result<Unit> {
        val docPath = "users/$userId/health_documents/$documentId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            db.collection("users").document(uid)
                .collection("health_documents").document(documentId)
                .delete()
                .await()
            refreshPortfolioSummaryOnProfileAndDispatches(uid)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    private suspend fun refreshPortfolioSummaryOnProfileAndDispatches(uid: String) {
        runCatching {
            val docs = db.collection("users").document(uid)
                .collection("health_documents")
                .get()
                .await()
                .toObjects(HealthDocument::class.java)
            val sharedDocs = docs.filter { it.sharedWithHospitals }
            val docCount = sharedDocs.size.toLong().coerceIn(0L, 500L)
            val insuranceTitles = sharedDocs
                .filter { it.categoryEnum == HealthDocumentCategory.INSURANCE }
                .map { it.title }
            val insuranceText = when {
                insuranceTitles.isNotEmpty() -> insuranceTitles.joinToString(", ").take(300)
                sharedDocs.isNotEmpty() -> "${sharedDocs.size} shared health record(s)"
                else -> ""
            }
            val userRef = db.collection("users").document(uid)
            val userSnap = userRef.get().await()
            if (userSnap.exists()) {
                userRef.update(
                    mapOf(
                        "insuranceSummary" to insuranceText,
                        "healthDocumentsCount" to docCount,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            syncMedicalProfileToActiveDispatches(
                userId = uid,
                insuranceSummary = insuranceText,
                healthDocumentsCount = docCount
            )
        }
    }

    fun observeCitizenDispatches(citizenUid: String): Flow<List<DispatchRecord>> = flow {
        require(citizenUid.isNotBlank()) { "Citizen UID must not be blank" }
        val path = "dispatches"
        emitAll(
            db.collection("dispatches")
                .whereEqualTo("citizenUid", citizenUid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DispatchRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == citizenUid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeHospitalDispatches(staffEmail: String): Flow<List<DispatchRecord>> = flow {
        val normalized = staffEmail.trim().lowercase(Locale.US)
        require(normalized.isNotBlank()) { "Staff email must not be blank" }
        val path = "dispatches"
        emitAll(
            db.collection("dispatches")
                .whereArrayContains("hospitalStaffEmails", normalized)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DispatchRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeDispatchesForStaff(
        uid: String,
        staffEmail: String,
        hospitalId: String,
        hospitalName: String = ""
    ): Flow<List<DispatchRecord>> = flow {
        val normalized = staffEmail.trim().lowercase(Locale.US)
        val path = "dispatches"
        val userSnap = runCatching { db.collection("users").document(uid).get().await() }.getOrNull()
        val userRole = userSnap?.getString("role")?.uppercase(Locale.US)
        val hasStaffUserDoc = userSnap?.exists() == true && (userRole == "DOCTOR" || userRole == "DRIVER")
        val docHospitalId = userSnap?.getString("hospitalId").orEmpty().trim()
        val docHospitalName = userSnap?.getString("hospitalName").orEmpty().trim()

        val dirSnap = if (normalized.isNotBlank()) {
            runCatching { db.collection("staff_directory").document(normalized).get().await() }.getOrNull()
        } else {
            null
        }
        val dirRole = dirSnap?.getString("role")?.uppercase(Locale.US)
        val hasStaffDirDoc = dirSnap?.exists() == true && (dirRole == "DOCTOR" || dirRole == "DRIVER")
        val dirHospitalId = dirSnap?.getString("hospitalId").orEmpty().trim()
        val dirHospitalName = dirSnap?.getString("hospitalName").orEmpty().trim()

        val effectiveHospitalId = docHospitalId
            .ifBlank { dirHospitalId }
            .ifBlank { hospitalId.trim() }
        val effectiveHospitalName = docHospitalName
            .ifBlank { dirHospitalName }
            .ifBlank { hospitalName.trim() }

        val ruleAllowsAll = (hasStaffUserDoc && docHospitalId.isBlank()) ||
            (!hasStaffUserDoc && hasStaffDirDoc && dirHospitalId.isBlank())

        val primaryQuery: Query = when {
            ruleAllowsAll ->
                db.collection("dispatches").limit(50)
            (hasStaffUserDoc || hasStaffDirDoc) && effectiveHospitalId.isNotBlank() && effectiveHospitalId != "unassigned" ->
                db.collection("dispatches").whereIn("hospitalId", listOf(effectiveHospitalId, "unassigned").distinct())
            (hasStaffUserDoc || hasStaffDirDoc) ->
                db.collection("dispatches").whereEqualTo("hospitalId", "unassigned")
            else -> {
                require(normalized.isNotBlank()) { "Staff email must not be blank" }
                db.collection("dispatches").whereArrayContains("hospitalStaffEmails", normalized)
            }
        }

        val primaryFlow: Flow<List<DispatchRecord>> = primaryQuery.snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    DispatchRecord::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exceptionToLog = firestoreError ?: (error as? Exception)
                if (exceptionToLog != null) {
                    handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                }
                throw error
            }

        val emailFlow: Flow<List<DispatchRecord>> = if (normalized.isNotBlank() && !ruleAllowsAll) {
            db.collection("dispatches")
                .whereArrayContains("hospitalStaffEmails", normalized)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DispatchRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        } else {
            flow { emit(emptyList()) }
        }

        val nameFlow: Flow<List<DispatchRecord>> = if (effectiveHospitalName.isNotBlank() && !ruleAllowsAll) {
            db.collection("dispatches")
                .whereEqualTo("hospitalName", effectiveHospitalName)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        DispatchRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    emit(emptyList())
                }
        } else {
            flow { emit(emptyList()) }
        }

        emitAll(
            combine(primaryFlow, emailFlow, nameFlow) { byPrimary, byEmail, byName ->
                (byPrimary + byEmail + byName)
                    .distinctBy { it.id }
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
        )
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }

    private suspend fun resolveNearestRegisteredHospital(lat: Double, lng: Double): Hospital? {
        return runCatching {
            val snaps = db.collection("hospitals").get().await()
            val list = snaps.toObjects(Hospital::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            list.minByOrNull { haversineKm(lat, lng, it.latitude, it.longitude) }
        }.getOrNull()
    }

    suspend fun createDispatch(
        userId: String,
        profile: UserProfile?,
        fallbackName: String,
        fallbackEmail: String,
        hospital: Hospital?,
        category: IncidentCategory,
        triageLevel: TriageLevel,
        notes: String,
        aiSummary: String?,
        doctorBrief: String? = null,
        heartRateBpm: Long,
        spo2Percent: Long,
        bpText: String,
        latitude: Double,
        longitude: Double,
        locationLabel: String?
    ): Result<String> {
        var docPath = "dispatches"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val docRef = db.collection("dispatches").document()
            docPath = docRef.path

            val safeLat = latitude.coerceIn(-90.0, 90.0)
            val safeLng = longitude.coerceIn(-180.0, 180.0)
            val targetHospital = hospital ?: resolveNearestRegisteredHospital(safeLat, safeLng)
            val eta = when (triageLevel) {
                TriageLevel.IMMEDIATE -> 4L
                TriageLevel.URGENT -> 8L
                TriageLevel.MINIMAL -> 14L
            }
            val safeLocation = locationLabel?.trim()?.take(160)
                ?: String.format(Locale.US, "%.4f, %.4f", safeLat, safeLng)

            val resolvedHospitalId = targetHospital?.let { it.hospitalId.ifBlank { it.id } } ?: "unassigned"
            val resolvedHospitalName = targetHospital?.name?.ifBlank { "Nearest Grid ER" } ?: "Nearest Grid ER"
            val resolvedStaffEmails = targetHospital?.staffEmails
                ?.map { it.trim().lowercase(Locale.US) }
                ?.filter { it.isNotBlank() }
                ?.take(100)
                ?: emptyList()
            val resolvedHospitalLat = targetHospital?.latitude ?: (safeLat + 0.0115)
            val resolvedHospitalLng = targetHospital?.longitude ?: (safeLng + 0.0085)

            val effectiveDoctorBrief = doctorBrief?.trim()?.ifBlank { null }
                ?: profile?.handoffBrief?.ifBlank { null }
                ?: aiSummary?.trim()?.ifBlank { null }
                ?: ""

            val payload = mutableMapOf<String, Any>(
                "citizenUid" to uid,
                "citizenName" to (profile?.displayName?.ifBlank { fallbackName } ?: fallbackName).take(80),
                "citizenEmail" to (profile?.email?.ifBlank { fallbackEmail } ?: fallbackEmail).take(160),
                "bloodType" to (profile?.bloodType ?: "UNKNOWN"),
                "allergies" to (profile?.allergies ?: "").take(300),
                "conditions" to (profile?.conditions ?: "").take(300),
                "medications" to (profile?.medications ?: "").take(300),
                "emergencyContactName" to (profile?.emergencyContactName ?: "").take(80),
                "emergencyContactPhone" to (profile?.emergencyContactPhone ?: "").take(30),
                "organDonor" to (profile?.organDonor ?: false),
                "handoffBrief" to (profile?.handoffBrief ?: effectiveDoctorBrief).take(1500),
                "doctorBrief" to effectiveDoctorBrief.take(1500),
                "insuranceSummary" to (profile?.insuranceSummary ?: "").take(300),
                "healthDocumentsCount" to (profile?.healthDocumentsCount ?: 0L).coerceIn(0L, 500L),
                "hospitalId" to resolvedHospitalId.take(128),
                "hospitalName" to resolvedHospitalName.take(120),
                "hospitalStaffEmails" to resolvedStaffEmails,
                "assignedUnit" to category.defaultUnit,
                "category" to category.name,
                "triageLevel" to triageLevel.name,
                "status" to DispatchStatus.DISPATCHED.name,
                "etaMinutes" to eta,
                "heartRateBpm" to heartRateBpm.coerceIn(20L, 260L),
                "spo2Percent" to spo2Percent.coerceIn(50L, 100L),
                "bpText" to bpText.trim().ifBlank { "120/80" }.take(24),
                "rhythmStatus" to (profile?.latestRhythmStatus ?: "Sinus Rhythm").take(60),
                "notes" to notes.trim().take(500),
                "latitude" to safeLat,
                "longitude" to safeLng,
                "locationLabel" to safeLocation,
                "pickupAddress" to safeLocation,
                // Ambulance starts dispatched from the Hospital towards Citizen's Home until driver GPS streams
                "driverLat" to resolvedHospitalLat,
                "driverLng" to resolvedHospitalLng,
                "hospitalLat" to resolvedHospitalLat,
                "hospitalLng" to resolvedHospitalLng,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!aiSummary.isNullOrBlank()) {
                payload["aiSummary"] = aiSummary.trim().take(1000)
            }
            docRef.set(payload).await()

            // Mirror to citizen personal incidents log for Gemini RAG history
            runCatching {
                val incidentPayload = mutableMapOf<String, Any>(
                    "userId" to uid,
                    "category" to category.name,
                    "triageLevel" to triageLevel.name,
                    "status" to DispatchStatus.DISPATCHED.name,
                    "assignedUnit" to category.defaultUnit,
                    "etaMinutes" to eta,
                    "latitude" to safeLat,
                    "longitude" to safeLng,
                    "locationLabel" to safeLocation,
                    "notes" to notes.trim().take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!aiSummary.isNullOrBlank()) {
                    incidentPayload["aiSummary"] = aiSummary.trim().take(1000)
                }
                db.collection("users").document(uid)
                    .collection("incidents").document(docRef.id)
                    .set(incidentPayload)
                    .await()
            }

            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun sendAiTriageAlertToHospital(
        userId: String,
        profile: UserProfile?,
        fallbackName: String,
        fallbackEmail: String,
        hospital: Hospital?,
        category: IncidentCategory,
        triageLevel: TriageLevel,
        doctorBriefSummary: String,
        notes: String,
        heartRateBpm: Long,
        spo2Percent: Long,
        bpText: String,
        latitude: Double,
        longitude: Double,
        locationLabel: String?
    ): Result<Pair<String, String>> {
        val cleanDoctorBrief = doctorBriefSummary.trim().take(1500)
        if (cleanDoctorBrief.isBlank()) {
            return Result.failure(IllegalArgumentException("Clinical hospital brief must not be blank."))
        }
        val cleanSummaryShort = cleanDoctorBrief.take(1000)
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }

            val targetHospitalId = hospital?.let { it.hospitalId.ifBlank { it.id } } ?: "unassigned"
            val targetHospitalName = hospital?.name?.ifBlank { "Nearest Grid ER" } ?: "Nearest Grid ER"

            val existingDispatches = runCatching {
                db.collection("dispatches")
                    .whereEqualTo("citizenUid", uid)
                    .get()
                    .await()
                    .toObjects(DispatchRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }.getOrDefault(emptyList())

            val matchingActive = existingDispatches.firstOrNull {
                !it.statusEnum.isTerminal &&
                    (targetHospitalId == "unassigned" || it.hospitalId == targetHospitalId)
            }

            // Persist physician-oriented clinical brief (not citizen self-care precautions)
            runCatching {
                saveHandoffBrief(
                    userId = uid,
                    brief = cleanDoctorBrief,
                    fallbackEmail = fallbackEmail,
                    fallbackName = fallbackName
                )
            }

            if (matchingActive != null) {
                val docPath = "dispatches/${matchingActive.id}"
                try {
                    db.collection("dispatches").document(matchingActive.id)
                        .update(
                            mapOf(
                                "aiSummary" to cleanSummaryShort,
                                "doctorBrief" to cleanDoctorBrief,
                                "handoffBrief" to cleanDoctorBrief,
                                "category" to category.name,
                                "triageLevel" to triageLevel.name,
                                "notes" to notes.trim().ifBlank { cleanSummaryShort }.take(500),
                                "heartRateBpm" to heartRateBpm.coerceIn(20L, 260L),
                                "spo2Percent" to spo2Percent.coerceIn(50L, 100L),
                                "bpText" to bpText.trim().ifBlank { "120/80" }.take(24),
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        )
                        .await()
                    Result.success(matchingActive.id to matchingActive.hospitalName)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, OperationType.UPDATE, docPath)
                    Result.failure(e)
                }
            } else {
                createDispatch(
                    userId = uid,
                    profile = profile,
                    fallbackName = fallbackName,
                    fallbackEmail = fallbackEmail,
                    hospital = hospital,
                    category = category,
                    triageLevel = triageLevel,
                    notes = notes.ifBlank { cleanSummaryShort }.take(500),
                    aiSummary = cleanSummaryShort,
                    doctorBrief = cleanDoctorBrief,
                    heartRateBpm = heartRateBpm,
                    spo2Percent = spo2Percent,
                    bpText = bpText,
                    latitude = latitude,
                    longitude = longitude,
                    locationLabel = locationLabel
                ).map { newId -> newId to targetHospitalName }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateCitizenDispatchVitals(
        dispatchId: String,
        heartRateBpm: Long,
        spo2Percent: Long,
        bpText: String,
        rhythmStatus: String
    ): Result<Unit> {
        val docPath = "dispatches/$dispatchId"
        return try {
            val uid = requireUserId()
            val clampedHr = heartRateBpm.coerceIn(20L, 260L)
            val clampedSpo2 = spo2Percent.coerceIn(50L, 100L)
            val safeBp = bpText.trim().ifBlank { "120/80" }.take(24)
            val safeRhythm = rhythmStatus.trim().ifBlank { "Sinus Rhythm" }.take(60)
            db.collection("dispatches").document(dispatchId)
                .update(
                    mapOf(
                        "heartRateBpm" to clampedHr,
                        "spo2Percent" to clampedSpo2,
                        "bpText" to safeBp,
                        "rhythmStatus" to safeRhythm,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            runCatching {
                db.collection("users").document(uid)
                    .update(
                        mapOf(
                            "latestHeartRateBpm" to clampedHr,
                            "latestSpo2Percent" to clampedSpo2,
                            "latestBp" to safeBp,
                            "latestRhythmStatus" to safeRhythm,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun cancelCitizenDispatch(dispatchId: String): Result<Unit> {
        val docPath = "dispatches/$dispatchId"
        return try {
            requireUserId()
            db.collection("dispatches").document(dispatchId)
                .update(
                    mapOf(
                        "status" to DispatchStatus.CANCELLED.name,
                        "etaMinutes" to 0L,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateStaffDispatch(
        dispatchId: String,
        newStatus: DispatchStatus,
        etaMinutes: Long,
        assignedDriverEmail: String? = null,
        assignedDriverName: String? = null,
        assignedUnit: String? = null,
        driverLat: Double? = null,
        driverLng: Double? = null,
        heartRateBpm: Long? = null,
        spo2Percent: Long? = null,
        rhythmStatus: String? = null,
        traumaBay: String? = null,
        admittingDiagnosis: String? = null,
        treatmentNotes: String? = null,
        treatmentNotesVerified: Boolean? = null,
        verifiedByDoctorName: String? = null,
        claimHospitalId: String? = null,
        claimHospitalName: String? = null
    ): Result<Unit> {
        val docPath = "dispatches/$dispatchId"
        return try {
            requireUserId()
            val updates = mutableMapOf<String, Any>(
                "status" to newStatus.name,
                "etaMinutes" to etaMinutes.coerceIn(0L, 180L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!claimHospitalId.isNullOrBlank()) {
                updates["hospitalId"] = claimHospitalId.trim().take(128)
                if (!claimHospitalName.isNullOrBlank()) {
                    updates["hospitalName"] = claimHospitalName.trim().take(120)
                }
            }
            if (!assignedDriverEmail.isNullOrBlank()) {
                updates["assignedDriverEmail"] = assignedDriverEmail.trim().lowercase(Locale.US).take(160)
            }
            if (!assignedDriverName.isNullOrBlank()) {
                updates["assignedDriverName"] = assignedDriverName.trim().take(80)
            }
            if (!assignedUnit.isNullOrBlank()) {
                updates["assignedUnit"] = assignedUnit.trim().take(40)
            }
            if (driverLat != null && driverLng != null) {
                updates["driverLat"] = driverLat.coerceIn(-90.0, 90.0)
                updates["driverLng"] = driverLng.coerceIn(-180.0, 180.0)
            }
            if (heartRateBpm != null) {
                updates["heartRateBpm"] = heartRateBpm.coerceIn(20L, 260L)
            }
            if (spo2Percent != null) {
                updates["spo2Percent"] = spo2Percent.coerceIn(50L, 100L)
            }
            if (!rhythmStatus.isNullOrBlank()) {
                updates["rhythmStatus"] = rhythmStatus.trim().take(60)
            }
            if (traumaBay != null) {
                updates["traumaBay"] = traumaBay.trim().take(40)
            }
            if (admittingDiagnosis != null) {
                updates["admittingDiagnosis"] = admittingDiagnosis.trim().take(300)
            }
            if (treatmentNotes != null) {
                updates["treatmentNotes"] = treatmentNotes.trim().take(1500)
            }
            if (treatmentNotesVerified != null) {
                updates["treatmentNotesVerified"] = treatmentNotesVerified
            }
            if (verifiedByDoctorName != null) {
                updates["verifiedByDoctorName"] = verifiedByDoctorName.trim().take(80)
            }
            db.collection("dispatches").document(dispatchId)
                .update(updates)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    fun observeTriageMessages(userId: String): Flow<List<TriageMessage>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/triage_messages"
        emitAll(
            db.collection("users").document(userId).collection("triage_messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        TriageMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun addTriageMessage(
        userId: String,
        sender: MessageSender,
        text: String,
        triageTag: TriageTag
    ): Result<Unit> {
        var docPath = "users/$userId/triage_messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val trimmed = text.trim()
            require(trimmed.isNotEmpty()) { "Message text cannot be empty" }
            val docRef = db.collection("users").document(uid).collection("triage_messages").document()
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "sender" to sender.name,
                    "text" to trimmed.take(4000),
                    "triageTag" to triageTag.name,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun clearTriageMessages(userId: String): Result<Unit> {
        val path = "users/$userId/triage_messages"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user mismatch" }
            val snapshot = db.collection("users").document(uid)
                .collection("triage_messages")
                .get()
                .await()
            val batch = db.batch()
            snapshot.documents.forEach { doc -> batch.delete(doc.reference) }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
