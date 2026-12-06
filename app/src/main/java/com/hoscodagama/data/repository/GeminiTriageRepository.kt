package com.hoscodagama.data.repository

import android.util.Log
import com.hoscodagama.data.model.AiTriageAssessment
import com.hoscodagama.data.model.BLOOD_TYPE_OPTIONS
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.DoctorChatMessage
import com.hoscodagama.data.model.ExtractedHealthRecord
import com.hoscodagama.data.model.IncidentCategory
import com.hoscodagama.data.model.MessageSender
import com.hoscodagama.data.model.TriageLevel
import com.hoscodagama.data.model.TriageMessage
import com.hoscodagama.data.model.UserProfile
import com.hoscodagama.data.service.BazaarLinkAiClient
import com.hoscodagama.data.service.BazaarLinkChatMessage
import com.hoscodagama.data.service.extractJsonObjectString
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private const val REPO_TAG = "HoscodagamaAiRepo"

class GeminiTriageRepository(
    private val aiClient: BazaarLinkAiClient = BazaarLinkAiClient()
) {

    suspend fun analyzeSymptomsStructured(
        symptoms: String,
        ragContext: String
    ): AiTriageAssessment {
        val systemMsg = BazaarLinkChatMessage(
            role = "system",
            content = "You are the Hoscodagama AI Health Assistant & Emergency Triage Engine. " +
                "Classify STRICTLY from the CURRENT SYMPTOMS reported by the patient. " +
                "CRITICAL: Do NOT default to CARDIAC or 'Heart Attack' unless acute cardiac/chest pain symptoms are actually reported in the current symptoms. " +
                "Classify headache/migraine/dizziness/seizure/weakness accurately as NEURO (with MINIMAL or URGENT unless stroke/thunderclap red flags exist). " +
                "Classify fever/nausea/mild pain/rash/cough without dyspnea as GENERAL (MINIMAL or URGENT). " +
                "Historical past dispatches in memory must NEVER override the current complaint. " +
                "Respond ONLY with a valid JSON object matching: " +
                "{\"triageLevel\":\"IMMEDIATE|URGENT|MINIMAL\",\"suggestedCategory\":\"CARDIAC|TRAUMA|RESPIRATORY|NEURO|GENERAL\"," +
                "\"headline\":\"5-10 word accurate summary of current symptoms\"," +
                "\"immediateSteps\":[\"citizen precaution 1\",\"citizen precaution 2\",\"citizen precaution 3\"]," +
                "\"responderSummary\":\"1-2 sentence EMS dispatch note\"," +
                "\"doctorClinicalSummary\":\"Physician-to-physician ER intake SBAR (chief complaint, acuity, relevant allergies/meds/vitals, differential & workup priorities — NO citizen self-care advice)\"}. " +
                "Never invent hospital names."
        )
        val userMsg = BazaarLinkChatMessage(
            role = "user",
            content = """
                Assess these CURRENT symptoms for pre-hospital citizen dispatch:
                Current Symptoms: $symptoms

                $ragContext
            """.trimIndent()
        )

        val rawResponse = withTimeout(60_000L) {
            aiClient.completeChat(
                messages = listOf(systemMsg, userMsg),
                temperature = 0.2,
                maxTokens = 1000
            )
        }
        val jsonText = extractJsonObjectString(rawResponse)
        val json = JSONObject(jsonText)
        var level = TriageLevel.fromRaw(json.optString("triageLevel", "URGENT"))
        var category = IncidentCategory.fromRaw(json.optString("suggestedCategory", "GENERAL"))
        var headline = json.optString("headline", "Clinical Triage Assessment").ifBlank { "Clinical Triage Assessment" }
        val stepsArray = json.optJSONArray("immediateSteps")
        val steps = if (stepsArray != null) {
            (0 until stepsArray.length()).mapNotNull { idx ->
                stepsArray.optString(idx).takeIf { it.isNotBlank() }
            }
        } else {
            listOf(
                "Remain calm and rest in a comfortable, safe position.",
                "Monitor symptoms closely and seek immediate care if red-flag symptoms develop."
            )
        }
        val summary = json.optString("responderSummary", "Citizen symptoms logged for paramedic review.")
            .ifBlank { "Citizen symptoms logged for paramedic review." }
        var doctorSummary = json.optString("doctorClinicalSummary", "")
            .ifBlank { "Chief Complaint: ${symptoms.take(140)} | Acuity: ${level.label} | ${summary}" }

        // Guard against stray cardiac bias if current symptoms have zero cardiac markers
        val lowerSymptoms = symptoms.lowercase(Locale.US)
        val hasCardiacMarkers = listOf("chest", "heart", "cardiac", "palpitation", "angina", "arm pain", "jaw pain")
            .any { it in lowerSymptoms }
        if (!hasCardiacMarkers && (category == IncidentCategory.CARDIAC || "heart attack" in headline.lowercase(Locale.US))) {
            val fallbackEntity = parseClinicalEntitiesDeterministic(symptoms)
            category = fallbackEntity.suggestedCategory ?: IncidentCategory.GENERAL
            level = fallbackEntity.suggestedTriageLevel ?: TriageLevel.URGENT
            if ("heart attack" in headline.lowercase(Locale.US)) {
                headline = "Acute Symptom Evaluation (${category.label})"
            }
            if ("heart attack" in doctorSummary.lowercase(Locale.US)) {
                doctorSummary = "Chief Complaint: ${symptoms.take(180)} | Category: ${category.label} | Acuity: ${level.label}"
            }
        }

        return AiTriageAssessment(
            triageLevel = level,
            suggestedCategory = category,
            headline = headline,
            immediateSteps = steps,
            responderSummary = summary,
            doctorClinicalSummary = doctorSummary
        )
    }

    suspend fun generateDoctorClinicalBrief(
        citizenReportOrChat: String,
        profile: UserProfile?,
        category: IncidentCategory,
        triageLevel: TriageLevel
    ): String {
        val patientMeta = if (profile != null) {
            "Patient: ${profile.displayName}, Blood=${profile.bloodType}, Allergies=${profile.allergies.ifBlank { "NKDA" }}, " +
                "Meds=${profile.medications.ifBlank { "None" }}, Conditions=${profile.conditions.ifBlank { "None" }}, " +
                "Vitals=(HR ${profile.latestHeartRateBpm} BPM, SpO2 ${profile.latestSpo2Percent}%, BP ${profile.latestBp}, Rhythm ${profile.latestRhythmStatus})"
        } else {
            "Patient profile minimal."
        }
        val messages = listOf(
            BazaarLinkChatMessage(
                role = "system",
                content = "You are a clinical ER triage physician writing an MD-to-MD handoff brief for the receiving Emergency Department Doctor. " +
                    "Transform the citizen symptom/triage text into an objective clinical intake summary under 110 words: " +
                    "Chief Complaint, Pertinent HPI/Vitals, Allergies/Meds, Differential Considerations, and Suggested ER Orders/Workup. " +
                    "STRICTLY OMIT any patient self-care precautions or 'wait for ambulance / sit down / stay calm' instructions meant for citizens."
            ),
            BazaarLinkChatMessage(
                role = "user",
                content = """
                    Category: ${category.label} | Triage: ${triageLevel.label}
                    $patientMeta
                    Citizen Report / Triage Output:
                    ${citizenReportOrChat.take(1000)}
                """.trimIndent()
            )
        )
        val text = withTimeout(45_000L) {
            aiClient.completeChat(messages = messages, temperature = 0.2, maxTokens = 400)
        }
        if (text.isBlank()) {
            return "ER INTAKE: ${category.label} (${triageLevel.label}). Report: ${citizenReportOrChat.take(240)}"
        }
        return text.trim()
    }

    fun streamDoctorClinicalAssistant(
        doctorName: String,
        doctorDepartment: String,
        doctorContextBlock: String,
        chatHistory: List<DoctorChatMessage>,
        doctorPrompt: String
    ): Flow<String> = flow {
        val messages = buildList {
            add(
                BazaarLinkChatMessage(
                    role = "system",
                    content = "You are Hoscodagama Physician Clinical Copilot, an attending-level Emergency Medicine decision-support assistant " +
                        "speaking directly to Dr. $doctorName ($doctorDepartment). " +
                        "Use clinical medical terminology (differential diagnosis, hemodynamic stabilization, labs/imaging workup, airway/trauma protocol, " +
                        "pharmacology & allergy contraindications, and review of attached Insurance/Health Portfolio records). " +
                        "NEVER give layperson first-aid advice or citizen waiting precautions. " +
                        "Ground all patient facts strictly in the provided ER Physician Clinical Record & Shared Health Portfolio."
                )
            )
            chatHistory.takeLast(10).forEach { msg ->
                val role = if (msg.isDoctor) "user" else "assistant"
                add(BazaarLinkChatMessage(role = role, content = msg.text))
            }
            add(
                BazaarLinkChatMessage(
                    role = "user",
                    content = """
                        [PATIENT ER RECORD & HEALTH PORTFOLIO]
                        $doctorContextBlock

                        [ATTENDING PHYSICIAN QUERY]
                        $doctorPrompt
                    """.trimIndent()
                )
            )
        }

        withTimeout(60_000L) {
            var emittedAny = false
            aiClient.streamChat(
                messages = messages,
                temperature = 0.25,
                maxTokens = 1100
            ).collect { partial ->
                if (partial.isNotBlank()) {
                    emittedAny = true
                    emit(partial)
                }
            }
            if (!emittedAny) {
                throw IllegalStateException("Doctor Clinical Copilot returned an empty response.")
            }
        }
    }

    fun streamTriageChat(
        history: List<TriageMessage>,
        userPrompt: String,
        ragContext: String
    ): Flow<String> = flow {
        val messages = buildList {
            add(
                BazaarLinkChatMessage(
                    role = "system",
                    content = "You are Hoscodagama AI Health Assistant, a calm, clinical emergency medical first-aid " +
                        "and patient health-record assistant with live RAG memory access to the citizen's Medical ID profile, " +
                        "active dispatches, and the shared Firestore Hospital database. " +
                        "Ground every answer strictly in the retrieved RAG context and conversation. " +
                        "Never fabricate hospital names, bed counts, or patient conditions not present in the context. " +
                        "When the patient mentions allergies, medications, chronic conditions, blood type, vitals (HR/SpO2/BP), " +
                        "or emergency contacts, acknowledge that you have automatically recorded them to their Medical ID and " +
                        "hospital dispatch record. Keep guidance clear and easy to scan in high-stress situations."
                )
            )
            history.takeLast(12).forEach { msg ->
                val role = if (msg.senderEnum == MessageSender.USER) "user" else "assistant"
                add(BazaarLinkChatMessage(role = role, content = msg.text))
            }
            add(
                BazaarLinkChatMessage(
                    role = "user",
                    content = """
                        [LIVE RAG MEMORY SNAPSHOT]
                        $ragContext

                        [PATIENT MESSAGE]
                        $userPrompt
                    """.trimIndent()
                )
            )
        }

        withTimeout(60_000L) {
            var emittedAny = false
            aiClient.streamChat(
                messages = messages,
                temperature = 0.3,
                maxTokens = 1100
            ).collect { partial ->
                if (partial.isNotBlank()) {
                    emittedAny = true
                    emit(partial)
                }
            }
            if (!emittedAny) {
                throw IllegalStateException("AI Health Assistant returned an empty response.")
            }
        }
    }

    suspend fun generateSbarHandoffBrief(
        profile: UserProfile,
        activeDispatch: DispatchRecord?
    ): String {
        val incidentBlock = if (activeDispatch != null) {
            "Active Dispatch: ${activeDispatch.categoryEnum.label}, Triage=${activeDispatch.triageEnum.label}, " +
                "Status=${activeDispatch.statusEnum.label}, Hospital=${activeDispatch.hospitalName}, " +
                "Vitals=(HR ${activeDispatch.heartRateBpm} BPM, SpO2 ${activeDispatch.spo2Percent}%, BP ${activeDispatch.bpText}), " +
                "Notes=${activeDispatch.notes.ifBlank { "None" }}, Location=${activeDispatch.locationLabel}"
        } else {
            "No active SOS dispatch; generating standby baseline responder handoff."
        }

        val messages = listOf(
            BazaarLinkChatMessage(
                role = "system",
                content = "You are a pre-hospital EMS clinical scribe. Produce a crisp, scannable SBAR " +
                    "(Situation, Background, Assessment, Recommendation) responder handoff brief under 140 words " +
                    "using ONLY the provided verified Medical ID and incident telemetry."
            ),
            BazaarLinkChatMessage(
                role = "user",
                content = """
                    Generate an SBAR Responder Handoff Brief:
                    Citizen: ${profile.displayName}
                    Blood Type: ${profile.bloodType}
                    Allergies: ${profile.allergies.ifBlank { "NKDA (None reported)" }}
                    Medications: ${profile.medications.ifBlank { "None reported" }}
                    Chronic Conditions: ${profile.conditions.ifBlank { "None reported" }}
                    Organ Donor: ${if (profile.organDonor) "Yes" else "No"}
                    Latest Vitals: HR ${profile.latestHeartRateBpm} BPM, SpO2 ${profile.latestSpo2Percent}%, BP ${profile.latestBp}
                    Emergency Contact: ${profile.emergencyContactName.ifBlank { "Not listed" }} (${profile.emergencyContactPhone.ifBlank { "N/A" }})
                    $incidentBlock
                """.trimIndent()
            )
        )

        val text = withTimeout(60_000L) {
            aiClient.completeChat(messages = messages, temperature = 0.2, maxTokens = 500)
        }
        if (text.isBlank()) {
            throw IllegalStateException("Failed to generate SBAR brief: empty response.")
        }
        return text.trim()
    }

    suspend fun generateVoiceTurnReply(
        spokenPrompt: String,
        ragContext: String
    ): String {
        val messages = listOf(
            BazaarLinkChatMessage(
                role = "system",
                content = "You are Hoscodagama AI Health Assistant speaking aloud to a citizen or paramedic. " +
                    "Respond in 2 to 4 clear, calm spoken sentences without markdown bullets or asterisks. " +
                    "Ground your answer strictly in the Patient Medical Memory and Registered Hospital database."
            ),
            BazaarLinkChatMessage(
                role = "user",
                content = """
                    [RAG CONTEXT]
                    $ragContext

                    [SPOKEN INPUT]
                    $spokenPrompt
                """.trimIndent()
            )
        )
        val text = withTimeout(60_000L) {
            aiClient.completeChat(messages = messages, temperature = 0.3, maxTokens = 450)
        }
        if (text.isBlank()) {
            throw IllegalStateException("Voice health assistant returned an empty response.")
        }
        return text.trim()
    }

    /**
     * Automatically extracts structured patient medical record fields (blood type, allergies,
     * medications, conditions, vitals, emergency contact, organ donor, symptom classification,
     * and hospital alert intent) whenever a patient talks to the AI Health Assistant.
     * Combines BazaarLink LLM structured extraction with a deterministic clinical regex parser.
     */
    suspend fun extractHealthRecordFromConversation(
        userMessage: String,
        assistantReply: String,
        currentProfile: UserProfile?
    ): ExtractedHealthRecord {
        val deterministic = parseClinicalEntitiesDeterministic(userMessage)
        val llmExtracted = runCatching {
            val systemMsg = BazaarLinkChatMessage(
                role = "system",
                content = """
                    You are a clinical EHR extraction engine for Hoscodagama.
                    Read the patient's message and extract ONLY newly stated or updated personal health record facts explicitly mentioned by the patient.
                    Return ONLY a valid JSON object (no prose) with these exact keys (use null or [] if NOT explicitly mentioned by the patient):
                    {
                      "bloodType": "O+|O-|A+|A-|B+|B-|AB+|AB-|null",
                      "allergies": ["list of newly mentioned allergies"],
                      "medications": ["list of newly mentioned medications with dosage if given"],
                      "conditions": ["list of newly mentioned chronic or acute medical conditions"],
                      "emergencyContactName": "string or null",
                      "emergencyContactPhone": "string or null",
                      "organDonor": true or false or null,
                      "heartRateBpm": integer (20-260) or null,
                      "spo2Percent": integer (50-100) or null,
                      "bpText": "systolic/diastolic string like 140/90 or null",
                      "rhythmStatus": "string or null",
                      "symptomsNote": "concise clinical summary of reported symptoms if any, else null",
                      "suggestedCategory": "CARDIAC|TRAUMA|RESPIRATORY|NEURO|GENERAL|null",
                      "suggestedTriageLevel": "IMMEDIATE|URGENT|MINIMAL|null",
                      "shouldAlertHospital": true if patient asks to alert/contact/notify a hospital/ER/doctor/ambulance else false
                    }
                """.trimIndent()
            )
            val profileContext = if (currentProfile != null) {
                "Existing Medical ID -> Blood=${currentProfile.bloodType}, Allergies=${currentProfile.allergies}, " +
                    "Meds=${currentProfile.medications}, Conditions=${currentProfile.conditions}"
            } else {
                "Existing Medical ID -> Empty"
            }
            val userTurn = BazaarLinkChatMessage(
                role = "user",
                content = """
                    $profileContext
                    Patient Message: $userMessage
                    Assistant Reply Context: ${assistantReply.take(350)}
                """.trimIndent()
            )
            val raw = withTimeout(20_000L) {
                aiClient.completeChat(
                    messages = listOf(systemMsg, userTurn),
                    temperature = 0.0,
                    maxTokens = 450
                )
            }
            parseExtractedHealthJson(extractJsonObjectString(raw))
        }.onFailure { err ->
            Log.w(REPO_TAG, "LLM EHR extraction fallback to deterministic parser: ${err.message}")
        }.getOrNull()

        return mergeExtractedRecords(deterministic, llmExtracted)
    }

    internal fun parseExtractedHealthJson(jsonStr: String): ExtractedHealthRecord {
        val obj = JSONObject(jsonStr)
        val bloodRaw = obj.optString("bloodType", "").trim().uppercase(Locale.US)
        val bloodType = bloodRaw.takeIf { it in BLOOD_TYPE_OPTIONS && it != "UNKNOWN" }

        fun readList(key: String): List<String> {
            val arr: JSONArray = obj.optJSONArray(key) ?: return emptyList()
            return (0 until arr.length())
                .mapNotNull { arr.optString(it).trim().takeIf { s -> s.isNotBlank() && !s.equals("null", true) && !s.equals("none", true) } }
                .distinct()
        }

        val hr = obj.optInt("heartRateBpm", -1).takeIf { it in 20..260 }?.toLong()
        val spo2 = obj.optInt("spo2Percent", -1).takeIf { it in 50..100 }?.toLong()
        val bp = obj.optString("bpText", "").trim().takeIf {
            it.matches(Regex("^\\d{2,3}/\\d{2,3}$"))
        }
        val donor = if (obj.has("organDonor") && !obj.isNull("organDonor")) obj.optBoolean("organDonor") else null

        val catRaw = obj.optString("suggestedCategory", "").trim().uppercase(Locale.US)
        val category = IncidentCategory.entries.firstOrNull { it.name == catRaw }

        val triageRaw = obj.optString("suggestedTriageLevel", "").trim().uppercase(Locale.US)
        val triageLevel = TriageLevel.entries.firstOrNull { it.name == triageRaw }

        return ExtractedHealthRecord(
            bloodType = bloodType,
            allergies = readList("allergies"),
            medications = readList("medications"),
            conditions = readList("conditions"),
            emergencyContactName = obj.optString("emergencyContactName", "").trim().takeIf { it.isNotBlank() && !it.equals("null", true) },
            emergencyContactPhone = obj.optString("emergencyContactPhone", "").trim().takeIf { it.isNotBlank() && !it.equals("null", true) },
            organDonor = donor,
            heartRateBpm = hr,
            spo2Percent = spo2,
            bpText = bp,
            rhythmStatus = obj.optString("rhythmStatus", "").trim().takeIf { it.isNotBlank() && !it.equals("null", true) },
            symptomsNote = obj.optString("symptomsNote", "").trim().takeIf { it.isNotBlank() && !it.equals("null", true) },
            suggestedCategory = category,
            suggestedTriageLevel = triageLevel,
            shouldAlertHospital = obj.optBoolean("shouldAlertHospital", false)
        )
    }

    internal fun parseClinicalEntitiesDeterministic(text: String): ExtractedHealthRecord {
        val lower = text.lowercase(Locale.US)

        val bloodMatch = Regex("\\b(AB|A|B|O)[\\s-]?(\\+|\\-|positive|negative)(?!\\w)", RegexOption.IGNORE_CASE)
            .find(text)
        val bloodType = bloodMatch?.let { m ->
            val group = m.groupValues[1].uppercase(Locale.US)
            val rh = when (m.groupValues[2].lowercase(Locale.US)) {
                "+", "positive" -> "+"
                "-", "negative" -> "-"
                else -> ""
            }
            val candidate = "$group$rh"
            candidate.takeIf { it in BLOOD_TYPE_OPTIONS && it != "UNKNOWN" }
        }

        val allergies = mutableListOf<String>()
        Regex(
            "(?:allergic to|allergy to|allergies(?: are|:)?)\\s+([a-zA-Z0-9,\\s&-]{2,60}?)(?=(?:,|\\.)?\\s+(?:i\\s+|my\\s+|taking\\b|take\\b|have\\b|blood\\b|heart\\b|spo2\\b|bp\\b|please\\b|alert\\b)|[.;]|$)",
            RegexOption.IGNORE_CASE
        )
            .findAll(text)
            .forEach { match ->
                match.groupValues[1]
                    .split(Regex("(?:,|\\band\\b|\\.)", RegexOption.IGNORE_CASE))
                    .map { it.trim() }
                    .filter { it.length in 2..40 && !it.equals("none", true) && !it.equals("anything", true) }
                    .forEach { allergies.add(it.replaceFirstChar { ch -> ch.uppercaseChar() }) }
            }

        val medications = mutableListOf<String>()
        Regex(
            "(?:i take|taking|on medication|medications?(?: are|:)?|prescribed)\\s+([a-zA-Z0-9,\\s/.-]{2,70}?)(?=(?:,|\\.)?\\s+(?:i\\s+|my\\s+|allergic\\b|have\\b|blood\\b|heart\\b|spo2\\b|bp\\b|please\\b|alert\\b)|[.;]|$)",
            RegexOption.IGNORE_CASE
        )
            .findAll(text)
            .forEach { match ->
                match.groupValues[1]
                    .split(Regex("(?:,|\\band\\b|\\.)", RegexOption.IGNORE_CASE))
                    .map { it.trim() }
                    .filter { it.length in 2..45 && !it.equals("nothing", true) }
                    .forEach { medications.add(it.replaceFirstChar { ch -> ch.uppercaseChar() }) }
            }

        val conditions = mutableListOf<String>()
        val knownConditions = listOf(
            "type 2 diabetes", "type 1 diabetes", "diabetes", "asthma", "hypertension",
            "high blood pressure", "heart disease", "coronary artery disease", "arrhythmia",
            "epilepsy", "copd", "kidney disease", "atrial fibrillation"
        )
        knownConditions.forEach { cond ->
            if (cond in lower) {
                conditions.add(cond.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } })
            }
        }

        val hr = Regex("(?:heart rate|hr|pulse)(?:\\s*(?:is|of|:))?\\s*(\\d{2,3})\\s*(?:bpm)?", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it in 25L..250L }

        val spo2 = Regex("(?:spo2|oxygen(?: saturation)?|o2)(?:\\s*(?:is|of|:))?\\s*(\\d{2,3})\\s*%?", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it in 50L..100L }

        val bp = Regex("(?:bp|blood pressure)(?:\\s*(?:is|of|:))?\\s*(\\d{2,3}/\\d{2,3})", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)

        val emergencyPhone = Regex("(?:emergency contact|ice|call)\\s+(?:[a-zA-Z]+\\s+)?(\\+?\\d[\\d\\s-]{6,16}\\d)", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.trim()

        val emergencyName = Regex("emergency contact(?:\\s+is|:)?\\s+([A-Z][a-zA-Z]+(?:\\s+[A-Z][a-zA-Z]+)?)", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)?.trim()

        val organDonor = when {
            "organ donor" in lower && ("not" in lower || "no" in lower) -> false
            "organ donor" in lower -> true
            else -> null
        }

        val shouldAlert = listOf(
            "alert hospital", "contact hospital", "notify hospital", "notify doctor",
            "send to hospital", "send my records", "dispatch ambulance", "call ambulance"
        ).any { it in lower }

        val category = when {
            listOf("chest pain", "heart attack", "cardiac", "palpitation", "angina").any { it in lower } -> IncidentCategory.CARDIAC
            listOf("breath", "asthma", "airway", "choking", "spo2", "wheez").any { it in lower } -> IncidentCategory.RESPIRATORY
            listOf("headache", "migraine", "head pain", "stroke", "seizure", "dizzy", "vertigo", "numb", "slurred", "unconscious").any { it in lower } -> IncidentCategory.NEURO
            listOf("bleed", "fracture", "burn", "crash", "injury", "cut", "wound").any { it in lower } -> IncidentCategory.TRAUMA
            listOf("fever", "nausea", "vomit", "stomach", "abdomin", "cough", "sore throat", "rash", "pain").any { it in lower } -> IncidentCategory.GENERAL
            else -> null
        }

        val triageLevel = when {
            listOf("chest pain", "heart attack", "can't breathe", "cannot breathe", "unconscious", "stroke", "severe bleeding", "worst headache of my life", "seizure")
                .any { it in lower } -> TriageLevel.IMMEDIATE
            listOf("severe headache", "migraine", "fever", "dizzy", "shortness of breath", "allergic", "moderate pain", "fracture")
                .any { it in lower } -> TriageLevel.URGENT
            listOf("headache", "mild pain", "head pain", "sore throat", "cough", "nausea", "rash", "sprain", "minor")
                .any { it in lower } -> TriageLevel.MINIMAL
            else -> null
        }

        return ExtractedHealthRecord(
            bloodType = bloodType,
            allergies = allergies.distinct(),
            medications = medications.distinct(),
            conditions = conditions.distinct(),
            emergencyContactName = emergencyName,
            emergencyContactPhone = emergencyPhone,
            organDonor = organDonor,
            heartRateBpm = hr,
            spo2Percent = spo2,
            bpText = bp,
            rhythmStatus = hr?.let {
                when {
                    it > 100L -> "Sinus Tachycardia"
                    it < 55L -> "Sinus Bradycardia"
                    else -> "Sinus Rhythm"
                }
            },
            symptomsNote = if (triageLevel != null || category != null) text.trim().take(280) else null,
            suggestedCategory = category,
            suggestedTriageLevel = triageLevel,
            shouldAlertHospital = shouldAlert
        )
    }

    private fun mergeExtractedRecords(
        deterministic: ExtractedHealthRecord,
        llm: ExtractedHealthRecord?
    ): ExtractedHealthRecord {
        if (llm == null) return deterministic
        return ExtractedHealthRecord(
            bloodType = llm.bloodType ?: deterministic.bloodType,
            allergies = (llm.allergies + deterministic.allergies).distinctBy { it.lowercase(Locale.US) },
            medications = (llm.medications + deterministic.medications).distinctBy { it.lowercase(Locale.US) },
            conditions = (llm.conditions + deterministic.conditions).distinctBy { it.lowercase(Locale.US) },
            emergencyContactName = llm.emergencyContactName ?: deterministic.emergencyContactName,
            emergencyContactPhone = llm.emergencyContactPhone ?: deterministic.emergencyContactPhone,
            organDonor = llm.organDonor ?: deterministic.organDonor,
            heartRateBpm = llm.heartRateBpm ?: deterministic.heartRateBpm,
            spo2Percent = llm.spo2Percent ?: deterministic.spo2Percent,
            bpText = llm.bpText ?: deterministic.bpText,
            rhythmStatus = llm.rhythmStatus ?: deterministic.rhythmStatus,
            symptomsNote = llm.symptomsNote ?: deterministic.symptomsNote,
            suggestedCategory = llm.suggestedCategory ?: deterministic.suggestedCategory,
            suggestedTriageLevel = llm.suggestedTriageLevel ?: deterministic.suggestedTriageLevel,
            shouldAlertHospital = llm.shouldAlertHospital || deterministic.shouldAlertHospital
        )
    }
}
