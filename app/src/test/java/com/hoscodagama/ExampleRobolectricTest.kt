package com.hoscodagama

import android.content.Context
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.hoscodagama.core.AiTaskState
import com.hoscodagama.core.UiState
import com.hoscodagama.data.model.AppRole
import com.hoscodagama.data.model.DispatchRecord
import com.hoscodagama.data.model.DispatchStatus
import com.hoscodagama.data.model.HealthDocument
import com.hoscodagama.data.model.HealthDocumentCategory
import com.hoscodagama.data.model.IncidentCategory
import com.hoscodagama.data.model.LiveVoiceState
import com.hoscodagama.data.model.StaffMember
import com.hoscodagama.data.model.TriageLevel
import com.hoscodagama.data.model.UserProfile
import com.hoscodagama.ui.screens.AuthScreen
import com.hoscodagama.ui.screens.DoctorDashboardScreen
import com.hoscodagama.ui.screens.DriverDashboardScreen
import com.hoscodagama.ui.screens.MedicalIdScreen
import com.hoscodagama.ui.screens.TriageChatScreen
import com.hoscodagama.ui.theme.MedGridTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `app name and target firestore database id match configuration`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    assertEquals("Hoscodagama", context.getString(R.string.app_name))
    assertEquals(
      "ai-studio-android-medgrid-01bcdb12-97e1-4793-ad92-68f339992d8e",
      context.getString(R.string.firestore_database_id)
    )
  }

  @Test
  fun `role parsing and profile dispatch helpers handle all roles`() {
    assertEquals(AppRole.CITIZEN, AppRole.fromRaw("CITIZEN"))
    assertEquals(AppRole.DOCTOR, AppRole.fromRaw("doctor"))
    assertEquals(AppRole.DRIVER, AppRole.fromRaw("DRIVER"))
    assertEquals(AppRole.CITIZEN, AppRole.fromRaw(null))

    val profile = UserProfile(uid = "uid_123", userId = "", role = "DOCTOR")
    assertEquals("uid_123", profile.resolvedUid)
    assertEquals(AppRole.DOCTOR, profile.roleEnum)

    val dispatch = DispatchRecord(
      locationLabel = "Sector 7G",
      pickupAddress = "100 Medical Plaza"
    )
    assertEquals("100 Medical Plaza", dispatch.displayPickupAddress)
  }

  @Test
  fun `auth screen doctor and driver buttons are clickable and expand enabled login controls`() {
    composeTestRule.setContent {
      MedGridTheme {
        AuthScreen(
          externalError = null,
          onClearExternalError = {},
          onAuthSuccess = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("staff_role_doctor_button")
      .performScrollTo()
      .assertIsDisplayed()
      .assertIsEnabled()
      .assertHasClickAction()

    composeTestRule.onNodeWithTag("staff_role_driver_button")
      .performScrollTo()
      .assertIsDisplayed()
      .assertIsEnabled()
      .assertHasClickAction()
      .performClick()

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("staff_email_input").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("staff_password_input").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("staff_sign_in_button")
      .performScrollTo()
      .assertIsDisplayed()
      .assertIsEnabled()
    composeTestRule.onNodeWithText("Sign In as Driver").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Staff Google Sign-In (Driver)")
      .performScrollTo()
      .assertIsDisplayed()
      .assertIsEnabled()

    composeTestRule.onNodeWithTag("staff_role_doctor_button").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Sign In as Doctor").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun `triage chat screen displays auto recorded health banner and voice controls`() {
    composeTestRule.setContent {
      MedGridTheme {
        TriageChatScreen(
          messagesState = UiState.Success(emptyList()),
          streamingReply = null,
          isStreaming = false,
          chatError = null,
          liveVoiceState = LiveVoiceState.Idle,
          hospitalAlertState = AiTaskState.Idle,
          userProfile = UserProfile(displayName = "Alex", bloodType = "O-"),
          hospitals = emptyList(),
          selectedHospitalId = null,
          autoRecordedBanner = "Auto-recorded to Medical ID & Doctors: Blood O- · Allergies (Penicillin)",
          onSelectHospital = {},
          onSendMessage = { _, _ -> },
          onClearChat = {},
          onStartLiveVoice = {},
          onStopLiveVoice = {},
          onContactHospitalWebApp = { _, _, _ -> }
        )
      }
    }

    composeTestRule.onNodeWithTag("auto_recorded_health_banner").assertIsDisplayed()
    composeTestRule.onNodeWithText("Hoscodagama AI Health Assistant").assertIsDisplayed()
    composeTestRule.onNodeWithTag("gemini_live_voice_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("voice_push_to_talk_button").assertIsDisplayed()
  }

  @Test
  fun `driver dashboard renders live navigation map and at scene hospital guidance card`() {
    val atSceneDispatch = DispatchRecord(
      id = "disp_scene_1",
      citizenUid = "cit_1",
      citizenName = "Jordan Lee",
      hospitalId = "hosp_1",
      hospitalName = "Hoscodagama Trauma ER",
      hospitalLat = 37.7810,
      hospitalLng = -122.4110,
      latitude = 37.7749,
      longitude = -122.4194,
      pickupAddress = "500 Market St",
      assignedUnit = "ALS-402",
      category = IncidentCategory.NEURO.name,
      triageLevel = TriageLevel.URGENT.name,
      status = DispatchStatus.PATIENT_ONBOARDED.name,
      etaMinutes = 7L
    )
    composeTestRule.setContent {
      MedGridTheme {
        DriverDashboardScreen(
          staffProfile = StaffMember(
            email = "carlos.rivera@hoscodagama.med",
            displayName = "Carlos Rivera",
            role = "DRIVER",
            hospitalId = "hosp_1",
            hospitalName = "Hoscodagama Trauma ER",
            unitCallsign = "ALS-402"
          ),
          driverLocation = 37.7749 to -122.4194,
          driverBearing = 90f,
          driverSpeedKmh = 42.0,
          isStreamingLocation = true,
          dispatchesState = UiState.Success(listOf(atSceneDispatch)),
          isUpdating = false,
          onSetDutyStatus = {},
          onRefreshGps = {},
          onAdvanceTrip = { _, _ -> },
          onAdjustEta = { _, _ -> }
        )
      }
    }

    composeTestRule.onNodeWithTag("driver_dashboard_list")
      .performScrollToNode(hasTestTag("driver_navigation_map"))
    composeTestRule.onNodeWithTag("driver_navigation_map").assertIsDisplayed()
    composeTestRule.onNodeWithTag("maptiler_map_view").assertIsDisplayed()
    composeTestRule.onNodeWithTag("driver_dashboard_list")
      .performScrollToNode(hasTestTag("driver_hospital_guidance_card"))
    composeTestRule.onNodeWithTag("driver_hospital_guidance_card").assertIsDisplayed()
    composeTestRule.onNodeWithText("Navigate to Hospital").assertIsDisplayed()
    composeTestRule.onNodeWithText("AT SCENE — READY FOR HOSPITAL ROUTE").assertIsDisplayed()
  }

  @Test
  fun `doctor dashboard renders physician clinical intake brief and health portfolio`() {
    val activeDispatch = DispatchRecord(
      id = "disp_doc_1",
      citizenUid = "cit_1",
      citizenName = "Taylor Brooks",
      bloodType = "O+",
      hospitalId = "hosp_1",
      hospitalName = "Hoscodagama Trauma ER",
      assignedUnit = "ALS-402",
      category = IncidentCategory.NEURO.name,
      triageLevel = TriageLevel.URGENT.name,
      status = DispatchStatus.EN_ROUTE_TO_HOSPITAL.name,
      etaMinutes = 5L,
      heartRateBpm = 88L,
      spo2Percent = 98L,
      bpText = "124/78",
      doctorBrief = "ER INTAKE BRIEF: Persistent unilateral migraine; evaluate photophobia and neurological exam.",
      insuranceSummary = "Aetna PPO #AE-901",
      healthDocumentsCount = 1L
    )
    composeTestRule.setContent {
      MedGridTheme {
        DoctorDashboardScreen(
          staffProfile = StaffMember(
            email = "sarah.chen@hoscodagama.med",
            displayName = "Dr. Sarah Chen",
            role = "DOCTOR",
            hospitalId = "hosp_1",
            hospitalName = "Hoscodagama Trauma ER"
          ),
          dispatchesState = UiState.Success(listOf(activeDispatch)),
          onSetDutyStatus = {},
          onSaveClinicalRecord = { _, _, _, _, _ -> },
          onResolveDispatch = {},
          sharedPortfolioByPatient = mapOf(
            "cit_1" to listOf(
              HealthDocument(
                id = "doc_1",
                title = "Insurance_Front.jpg",
                category = HealthDocumentCategory.INSURANCE.name,
                mimeType = "image/jpeg",
                sharedWithHospitals = true
              )
            )
          )
        )
      }
    }

    composeTestRule.onNodeWithTag("doctor_dashboard_list")
      .performScrollToNode(hasText("CLINICAL INTAKE BRIEF (ER PHYSICIAN)"))
    composeTestRule.onNodeWithText("CLINICAL INTAKE BRIEF (ER PHYSICIAN)").assertIsDisplayed()
    composeTestRule.onNodeWithText("HEALTH PORTFOLIO (1 SHARED)").assertIsDisplayed()
    composeTestRule.onNodeWithTag("doctor_load_portfolio_disp_doc_1").assertIsDisplayed()
  }

  @Test
  fun `medical id screen renders unlimited health portfolio section`() {
    composeTestRule.setContent {
      MedGridTheme {
        MedicalIdScreen(
          profileState = UiState.Success(UserProfile(userId = "cit_1", displayName = "Taylor Brooks", bloodType = "O+")),
          isSavingProfile = false,
          sbarBriefState = AiTaskState.Idle,
          onSaveProfile = { _, _, _, _, _, _, _, _ -> },
          onGenerateSbarBrief = {},
          healthDocumentsState = UiState.Success(
            listOf(
              HealthDocument(
                id = "doc_1",
                title = "Lab_Results_2026.pdf",
                category = HealthDocumentCategory.LAB_REPORT.name,
                mimeType = "application/pdf",
                sharedWithHospitals = true
              )
            )
          )
        )
      }
    }

    composeTestRule.onNodeWithTag("health_portfolio_section").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Health Portfolio & Documents").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Lab_Results_2026.pdf").performScrollTo().assertIsDisplayed()
  }
}
