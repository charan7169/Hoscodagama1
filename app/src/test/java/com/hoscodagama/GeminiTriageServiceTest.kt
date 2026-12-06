package com.hoscodagama

import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.DispatchStatus
import com.hoscodagama.data.model.EmergencyIncident
import com.hoscodagama.data.model.Hospital
import com.hoscodagama.data.model.IncidentCategory
import com.hoscodagama.data.model.IncidentStatus
import com.hoscodagama.data.model.MessageSender
import com.hoscodagama.data.model.TriageLevel
import com.hoscodagama.data.model.TriageMessage
import com.hoscodagama.data.model.TriageTag
import com.hoscodagama.data.model.UserProfile
import com.hoscodagama.data.repository.GeminiTriageRepository
import com.hoscodagama.data.repository.RagContextRepository
import com.hoscodagama.data.service.PatientMedicalContext
import com.hoscodagama.data.service.cleanModelText
import com.hoscodagama.data.service.extractJsonObjectString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiTriageServiceTest {

    @Test
    fun patientMedicalContext_buildsGroundedPromptWithAllHistoryBlocks() {
        val profile = UserProfile(
            userId = "citizen_123",
            displayName = "Alex Mercer",
            bloodType = "O-",
            allergies = "Penicillin, Latex",
            medications = "Metformin 500mg, Aspirin 81mg",
            conditions = "Type 2 Diabetes, Mild Asthma",
            organDonor = true,
            emergencyContactName = "Jordan Mercer",
            emergencyContactPhone = "555-0149",
            latestHeartRateBpm = 112L,
            latestSpo2Percent = 94L,
            latestBp = "145/92",
            latestRhythmStatus = "Sinus Tachycardia",
            handoffBrief = "62yo with chest tightness and diabetes."
        )
        val dispatch = DispatchRecord(
            id = "disp_001",
            citizenUid = "citizen_123",
            hospitalName = "St. Jude Trauma Center",
            assignedUnit = "MED-UNIT-402",
            category = IncidentCategory.CARDIAC.name,
            triageLevel = TriageLevel.IMMEDIATE.name,
            status = DispatchStatus.EN_ROUTE_TO_PATIENT.name,
            etaMinutes = 4L,
            heartRateBpm = 112L,
            spo2Percent = 94L,
            bpText = "145/92",
            notes = "Tightness radiating to left arm"
        )
        val incident = EmergencyIncident(
            id = "inc_99",
            userId = "citizen_123",
            category = IncidentCategory.RESPIRATORY.name,
            triageLevel = TriageLevel.URGENT.name,
            status = IncidentStatus.RESOLVED.name,
            notes = "Asthma flare last winter",
            aiSummary = "Nebulizer stabilization required"
        )
        val priorChat = TriageMessage(
            id = "msg_1",
            userId = "citizen_123",
            sender = MessageSender.USER.name,
            text = "I have chest tightness and Penicillin allergy",
            triageTag = TriageTag.IMMEDIATE.name
        )
        val hospital = Hospital(
            id = "hosp_1",
            hospitalId = "hosp_1",
            name = "St. Jude Trauma Center",
            latitude = 37.7790,
            longitude = -122.4150,
            erWaitMinutes = 6L,
            icuBedsAvailable = 4L,
            specialties = listOf("Cardiac", "Trauma")
        )

        val context = PatientMedicalContext(
            patientUid = "citizen_123",
            profile = profile,
            recentDispatches = listOf(dispatch),
            incidentHistory = listOf(incident),
            recentTriageHistory = listOf(priorChat),
            hospitals = listOf(hospital)
        )

        val prompt = context.toPromptContext(
            query = "cardiac chest pain",
            userLat = 37.7749,
            userLng = -122.4194,
            ragRepository = RagContextRepository()
        )

        assertTrue(prompt.contains("Alex Mercer"))
        assertTrue(prompt.contains("Blood Type: O-"))
        assertTrue(prompt.contains("Penicillin, Latex"))
        assertTrue(prompt.contains("Metformin 500mg"))
        assertTrue(prompt.contains("Type 2 Diabetes, Mild Asthma"))
        assertTrue(prompt.contains("Tightness radiating to left arm"))
        assertTrue(prompt.contains("Asthma flare last winter"))
        assertTrue(prompt.contains("I have chest tightness and Penicillin allergy"))
        assertTrue(prompt.contains("St. Jude Trauma Center"))
    }

    @Test
    fun ragContextRepository_executesHospitalAndPatientToolsForVoiceAssistant() {
        val rag = RagContextRepository()
        val hospital = Hospital(
            id = "hosp_central",
            hospitalId = "hosp_central",
            name = "Hoscodagama General ER",
            latitude = 37.7755,
            longitude = -122.4185,
            erWaitMinutes = 4L,
            icuBedsAvailable = 3L,
            specialties = listOf("Cardiac", "Emergency")
        )
        val hospitalPayload = rag.executeHospitalDatabaseTool(
            query = "cardiac",
            hospitals = listOf(hospital),
            userLat = 37.7749,
            userLng = -122.4194
        )
        assertTrue(hospitalPayload.toString().contains("Hoscodagama General ER"))

        val profile = UserProfile(
            userId = "cit_1",
            displayName = "Sam Rivera",
            bloodType = "A+",
            allergies = "Sulfa"
        )
        val patientPayload = rag.executePatientMemoryTool(
            section = "allergies",
            profile = profile,
            dispatches = emptyList()
        )
        assertTrue(patientPayload.toString().contains("Sam Rivera"))
        assertTrue(patientPayload.toString().contains("Sulfa"))
    }

    @Test
    fun bazaarLinkHelpers_stripThinkBlocksAndExtractJson() {
        val rawWithThink = "<think>reasoning step\ncheck chest pain</think>\n```json\n{\"triageLevel\":\"IMMEDIATE\"}\n```"
        assertEquals("```json\n{\"triageLevel\":\"IMMEDIATE\"}\n```", cleanModelText(rawWithThink))
        assertEquals("{\"triageLevel\":\"IMMEDIATE\"}", extractJsonObjectString(rawWithThink))

        val partialThink = "Hello citizen!<think>internal thoughts still streaming"
        assertEquals("Hello citizen!", cleanModelText(partialThink))
    }

    @Test
    fun healthRecordExtractor_parsesDeterministicAndJsonEntities() {
        val repo = GeminiTriageRepository()
        val spoken = "My blood type is O-, I am allergic to Penicillin and Latex, I take Metformin 500mg, " +
            "I have Asthma, my heart rate is 118 bpm, SpO2 93%, BP 145/92, please alert hospital."
        val deterministic = repo.parseClinicalEntitiesDeterministic(spoken)

        assertEquals("O-", deterministic.bloodType)
        assertTrue(deterministic.allergies.any { it.contains("Penicillin", ignoreCase = true) })
        assertTrue(deterministic.medications.any { it.contains("Metformin", ignoreCase = true) })
        assertTrue(deterministic.conditions.any { it.contains("Asthma", ignoreCase = true) })
        assertEquals(118L, deterministic.heartRateBpm)
        assertEquals(93L, deterministic.spo2Percent)
        assertEquals("145/92", deterministic.bpText)
        assertTrue(deterministic.shouldAlertHospital)
        assertTrue(deterministic.hasProfileUpdates)

        val jsonExtracted = repo.parseExtractedHealthJson(
            """
            {
              "bloodType": "AB+",
              "allergies": ["Sulfa"],
              "medications": ["Lisinopril 10mg"],
              "conditions": ["Hypertension"],
              "emergencyContactName": "Maya Lin",
              "emergencyContactPhone": "+1-555-0199",
              "organDonor": true,
              "heartRateBpm": 96,
              "spo2Percent": 97,
              "bpText": "132/84",
              "suggestedCategory": "CARDIAC",
              "suggestedTriageLevel": "URGENT",
              "shouldAlertHospital": false
            }
            """.trimIndent()
        )
        assertEquals("AB+", jsonExtracted.bloodType)
        assertEquals(listOf("Sulfa"), jsonExtracted.allergies)
        assertEquals(listOf("Lisinopril 10mg"), jsonExtracted.medications)
        assertEquals(listOf("Hypertension"), jsonExtracted.conditions)
        assertEquals("Maya Lin", jsonExtracted.emergencyContactName)
        assertEquals(true, jsonExtracted.organDonor)
        assertEquals(96L, jsonExtracted.heartRateBpm)
        assertEquals(IncidentCategory.CARDIAC, jsonExtracted.suggestedCategory)
        assertEquals(TriageLevel.URGENT, jsonExtracted.suggestedTriageLevel)
        assertFalse(jsonExtracted.shouldAlertHospital)
    }

    @Test
    fun symptomClassifier_headacheDoesNotDefaultToHeartAttackOrImmediateCardiac() {
        val repo = GeminiTriageRepository()
        val mildHeadache = repo.parseClinicalEntitiesDeterministic("I have a mild headache since morning")
        assertEquals(IncidentCategory.NEURO, mildHeadache.suggestedCategory)
        assertEquals(TriageLevel.MINIMAL, mildHeadache.suggestedTriageLevel)

        val severeMigraine = repo.parseClinicalEntitiesDeterministic("I have a severe migraine headache with dizziness")
        assertEquals(IncidentCategory.NEURO, severeMigraine.suggestedCategory)
        assertEquals(TriageLevel.URGENT, severeMigraine.suggestedTriageLevel)

        val stomachFlu = repo.parseClinicalEntitiesDeterministic("I have fever and nausea")
        assertEquals(IncidentCategory.GENERAL, stomachFlu.suggestedCategory)
        assertEquals(TriageLevel.URGENT, stomachFlu.suggestedTriageLevel)
    }

    @Test
    fun ragContextRepository_buildsPhysicianFocusedContextWithHealthPortfolio() {
        val rag = RagContextRepository()
        val dispatch = DispatchRecord(
            id = "disp_doc_42",
            citizenName = "Taylor Brooks",
            bloodType = "B+",
            category = IncidentCategory.NEURO.name,
            triageLevel = TriageLevel.URGENT.name,
            status = DispatchStatus.PATIENT_ONBOARDED.name,
            etaMinutes = 6L,
            heartRateBpm = 88L,
            spo2Percent = 99L,
            bpText = "128/82",
            allergies = "Sulfa",
            medications = "Sumatriptan 50mg",
            conditions = "Migraine",
            insuranceSummary = "BlueCross PPO #BC-88412",
            healthDocumentsCount = 2L,
            doctorBrief = "34yo with acute frontal headache, no focal deficits; check Sumatriptan timing & CT criteria."
        )
        val docs = listOf(
            com.hoscodagama.data.model.HealthDocument(
                id = "doc_1",
                title = "BlueCross_Card_Front.jpg",
                category = com.hoscodagama.data.model.HealthDocumentCategory.INSURANCE.name,
                mimeType = "image/jpeg",
                extractedNote = "Member ID BC-88412",
                sharedWithHospitals = true
            ),
            com.hoscodagama.data.model.HealthDocument(
                id = "doc_2",
                title = "Brain_MRI_Summary.pdf",
                category = com.hoscodagama.data.model.HealthDocumentCategory.LAB_REPORT.name,
                mimeType = "application/pdf",
                extractedNote = "2025 baseline normal",
                sharedWithHospitals = true
            )
        )

        val doctorContext = rag.buildDoctorClinicalContext(dispatch, docs)
        assertTrue(doctorContext.contains("ER PHYSICIAN PATIENT CLINICAL RECORD"))
        assertTrue(doctorContext.contains("Sumatriptan timing & CT criteria"))
        assertTrue(doctorContext.contains("BlueCross_Card_Front.jpg"))
        assertTrue(doctorContext.contains("Brain_MRI_Summary.pdf"))
        assertTrue(doctorContext.contains("BlueCross PPO #BC-88412"))
        assertFalse(doctorContext.contains("Call 911 immediately for first-aid"))
    }
}

