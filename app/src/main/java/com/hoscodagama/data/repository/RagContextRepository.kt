package com.hoscodagama.data.repository

import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.HealthDocument
import com.hoscodagama.data.model.Hospital
import com.hoscodagama.data.model.UserProfile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class RagContextRepository {

    fun buildGroundedPromptContext(
        query: String,
        profile: UserProfile?,
        dispatches: List<DispatchRecord>,
        hospitals: List<Hospital>,
        userLat: Double,
        userLng: Double
    ): String {
        val patientChunk = buildPatientMemoryBlock(profile, dispatches)
        val hospitalChunk = buildHospitalDatabaseBlock(query, hospitals, userLat, userLng)
        return """
            === RAG MEMORY: PATIENT MEDICAL PROFILE ===
            $patientChunk

            === RAG MEMORY: REGISTERED HOSPITAL DATABASE (FIRESTORE) ===
            $hospitalChunk
        """.trimIndent()
    }

    fun buildPatientMemoryBlock(
        profile: UserProfile?,
        dispatches: List<DispatchRecord>
    ): String {
        val profileLines = if (profile != null) {
            """
            Patient Name: ${profile.displayName}
            Blood Type: ${profile.bloodType}
            Allergies: ${profile.allergies.ifBlank { "None reported" }}
            Active Medications: ${profile.medications.ifBlank { "None reported" }}
            Chronic Conditions: ${profile.conditions.ifBlank { "None reported" }}
            Organ Donor: ${if (profile.organDonor) "Yes" else "No"}
            Emergency Contact: ${profile.emergencyContactName.ifBlank { "Not listed" }} (${profile.emergencyContactPhone.ifBlank { "N/A" }})
            Latest Vitals: HR ${profile.latestHeartRateBpm} BPM, SpO2 ${profile.latestSpo2Percent}%, BP ${profile.latestBp}, Rhythm: ${profile.latestRhythmStatus}
            Insurance & Health Portfolio: ${profile.insuranceSummary.ifBlank { "None attached" }} (${profile.healthDocumentsCount} shared docs)
            """.trimIndent()
        } else {
            "Citizen has not saved a Medical ID profile yet."
        }

        val activeDispatches = dispatches.filter { !it.statusEnum.isTerminal }.take(2)
        val pastDispatches = dispatches.filter { it.statusEnum.isTerminal }.take(2)

        val activeLines = if (activeDispatches.isEmpty()) {
            "Active Ongoing Dispatches: None"
        } else {
            "Active Ongoing Dispatches:\n" + activeDispatches.joinToString("\n") { d ->
                "- Dispatch ${d.id.take(8)}: Status=${d.statusEnum.label}, Category=${d.categoryEnum.label}, " +
                    "Triage=${d.triageEnum.label}, Hospital=${d.hospitalName}, Unit=${d.assignedUnit}, " +
                    "ETA=${d.etaMinutes}m, Vitals=(HR ${d.heartRateBpm} BPM, SpO2 ${d.spo2Percent}%, BP ${d.bpText}), Notes=${d.notes.ifBlank { "None" }}"
            }
        }

        val pastLines = if (pastDispatches.isEmpty()) {
            "HISTORICAL PAST DISPATCHES (BACKGROUND HISTORY ONLY — DO NOT OVERRIDE CURRENT SYMPTOMS): None"
        } else {
            "HISTORICAL PAST DISPATCHES (BACKGROUND HISTORY ONLY — DO NOT OVERRIDE CURRENT SYMPTOMS):\n" +
                pastDispatches.joinToString("\n") { d ->
                    "- Past ${d.id.take(8)}: Status=${d.statusEnum.label}, Category=${d.categoryEnum.label}, " +
                        "Hospital=${d.hospitalName}, Notes=${d.notes.ifBlank { "None" }}"
                }
        }
        return "$profileLines\n$activeLines\n$pastLines"
    }

    fun buildDoctorClinicalContext(
        dispatch: DispatchRecord,
        sharedDocuments: List<HealthDocument>
    ): String {
        val docsBlock = if (sharedDocuments.isEmpty()) {
            "Shared Citizen Health Portfolio Documents: None currently attached."
        } else {
            sharedDocuments.joinToString("\n") { doc ->
                "- [${doc.categoryEnum.label}] ${doc.title} (${doc.mimeType})" +
                    if (doc.extractedNote.isNotBlank()) " — Note: ${doc.extractedNote}" else ""
            }
        }
        val briefText = dispatch.doctorBrief.ifBlank { dispatch.handoffBrief }.ifBlank { "None yet generated" }
        return """
            === ER PHYSICIAN PATIENT CLINICAL RECORD ===
            Patient: ${dispatch.citizenName} (Blood Type: ${dispatch.bloodType}, Organ Donor: ${if (dispatch.organDonor) "Yes" else "No"})
            Assigned Unit & Status: ${dispatch.assignedUnit} · ${dispatch.statusEnum.label} · ETA ${dispatch.etaMinutes} min · Bay: ${dispatch.traumaBay.ifBlank { "Unassigned" }}
            Chief Complaint / Category: ${dispatch.categoryEnum.label} (${dispatch.triageEnum.label})
            Live Telemetry: HR ${dispatch.heartRateBpm} BPM (${dispatch.rhythmStatus}), SpO2 ${dispatch.spo2Percent}%, BP ${dispatch.bpText}
            Allergies: ${dispatch.allergies.ifBlank { "NKDA (None reported)" }}
            Active Medications: ${dispatch.medications.ifBlank { "None reported" }}
            Chronic Conditions: ${dispatch.conditions.ifBlank { "None reported" }}
            Insurance Summary: ${dispatch.insuranceSummary.ifBlank { "Not on file" }} (${dispatch.healthDocumentsCount} docs)
            Paramedic / Dispatch Notes: ${dispatch.notes.ifBlank { "None" }}
            Doctor Intake Brief: $briefText
            Current Admitting Diagnosis: ${dispatch.admittingDiagnosis.ifBlank { "Pending physician workup" }}
            Current Treatment Notes (Verified=${dispatch.treatmentNotesVerified}): ${dispatch.treatmentNotes.ifBlank { "None documented yet" }}

            === SHARED HEALTH PORTFOLIO & INSURANCE ===
            $docsBlock
        """.trimIndent()
    }

    fun buildHospitalDatabaseBlock(
        query: String,
        hospitals: List<Hospital>,
        userLat: Double,
        userLng: Double
    ): String {
        if (hospitals.isEmpty()) {
            return "No hospitals are currently registered in Firestore /hospitals. Do not invent hospital names; inform the patient if asked."
        }
        val ranked = rankHospitals(query, hospitals, userLat, userLng).take(5)
        return ranked.joinToString("\n") { (hospital, distKm) ->
            val specs = if (hospital.specialties.isEmpty()) "General Emergency" else hospital.specialties.joinToString(", ")
            String.format(
                Locale.US,
                "- %s (ID=%s): Distance=%.1f km, ER Wait=%d min, ICU Beds Open=%d, Doctors=%d, Drivers=%d, Specialties=[%s], Address=%s, Phone=%s",
                hospital.name,
                hospital.hospitalId.ifBlank { hospital.id },
                distKm,
                hospital.erWaitMinutes,
                hospital.icuBedsAvailable,
                hospital.doctorCount,
                hospital.driverCount,
                specs,
                hospital.address.ifBlank { "On file" },
                hospital.phone.ifBlank { "911 Dispatch" }
            )
        }
    }

    fun executePatientMemoryTool(
        section: String,
        profile: UserProfile?,
        dispatches: List<DispatchRecord>
    ): JsonObject {
        val activeDispatch = dispatches.firstOrNull { !it.statusEnum.isTerminal }
        return JsonObject(
            mapOf(
                "requestedSection" to JsonPrimitive(section),
                "hasProfile" to JsonPrimitive(profile != null),
                "patientName" to JsonPrimitive(profile?.displayName ?: "Citizen"),
                "bloodType" to JsonPrimitive(profile?.bloodType ?: "UNKNOWN"),
                "allergies" to JsonPrimitive(profile?.allergies?.ifBlank { "None reported" } ?: "None reported"),
                "medications" to JsonPrimitive(profile?.medications?.ifBlank { "None reported" } ?: "None reported"),
                "conditions" to JsonPrimitive(profile?.conditions?.ifBlank { "None reported" } ?: "None reported"),
                "emergencyContact" to JsonPrimitive(
                    "${profile?.emergencyContactName.orEmpty()} ${profile?.emergencyContactPhone.orEmpty()}".trim().ifBlank { "Not listed" }
                ),
                "latestHeartRateBpm" to JsonPrimitive(profile?.latestHeartRateBpm ?: 76L),
                "latestSpo2Percent" to JsonPrimitive(profile?.latestSpo2Percent ?: 98L),
                "latestBp" to JsonPrimitive(profile?.latestBp ?: "120/80"),
                "activeDispatchStatus" to JsonPrimitive(activeDispatch?.statusEnum?.label ?: "None active"),
                "activeDispatchHospital" to JsonPrimitive(activeDispatch?.hospitalName ?: "None"),
                "activeDispatchEtaMinutes" to JsonPrimitive(activeDispatch?.etaMinutes ?: 0L)
            )
        )
    }

    fun executeHospitalDatabaseTool(
        query: String,
        hospitals: List<Hospital>,
        userLat: Double,
        userLng: Double
    ): JsonObject {
        if (hospitals.isEmpty()) {
            return JsonObject(
                mapOf(
                    "totalHospitalsInDatabase" to JsonPrimitive(0),
                    "message" to JsonPrimitive("No hospitals are registered in the shared Firestore database yet.")
                )
            )
        }
        val ranked = rankHospitals(query, hospitals, userLat, userLng).take(5)
        val array = JsonArray(
            ranked.map { (h, distKm) ->
                JsonObject(
                    mapOf(
                        "hospitalId" to JsonPrimitive(h.hospitalId.ifBlank { h.id }),
                        "name" to JsonPrimitive(h.name),
                        "distanceKm" to JsonPrimitive(String.format(Locale.US, "%.1f", distKm)),
                        "erWaitMinutes" to JsonPrimitive(h.erWaitMinutes),
                        "icuBedsAvailable" to JsonPrimitive(h.icuBedsAvailable),
                        "specialties" to JsonPrimitive(h.specialties.joinToString(", ")),
                        "doctorCount" to JsonPrimitive(h.doctorCount),
                        "driverCount" to JsonPrimitive(h.driverCount),
                        "address" to JsonPrimitive(h.address)
                    )
                )
            }
        )
        return JsonObject(
            mapOf(
                "totalHospitalsInDatabase" to JsonPrimitive(hospitals.size),
                "matchedHospitals" to array
            )
        )
    }

    fun rankHospitals(
        query: String,
        hospitals: List<Hospital>,
        userLat: Double,
        userLng: Double
    ): List<Pair<Hospital, Double>> {
        val tokens = query.lowercase(Locale.US)
            .split(Regex("\\s+"))
            .filter { it.length >= 3 }
        return hospitals.map { h ->
            val distKm = haversineKm(userLat, userLng, h.latitude, h.longitude)
            val searchable = (h.name + " " + h.address + " " + h.specialties.joinToString(" ")).lowercase(Locale.US)
            val keywordHits = tokens.count { it in searchable }
            val score = (keywordHits * -25.0) + distKm + (h.erWaitMinutes * 0.25)
            Triple(h, distKm, score)
        }.sortedBy { it.third }.map { it.first to it.second }
    }

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return r * c
    }
}
