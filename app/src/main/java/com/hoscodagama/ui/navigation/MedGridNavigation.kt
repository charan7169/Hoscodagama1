package com.hoscodagama.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Emergency
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Emergency
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hoscodagama.R
import com.hoscodagama.core.UiState
import com.hoscodagama.data.model.AppRole
import com.hoscodagama.data.model.SessionResolution
import com.hoscodagama.data.model.StaffMember
import com.hoscodagama.data.repository.GeminiLiveVoiceManager
import com.hoscodagama.data.repository.GeminiTriageRepository
import com.hoscodagama.data.repository.MedGridRepository
import com.hoscodagama.data.repository.RagContextRepository
import com.hoscodagama.data.repository.attemptAutoSignIn
import com.hoscodagama.data.repository.signOutUser
import com.hoscodagama.data.service.GeminiTriageService
import com.hoscodagama.ui.components.TopTacticalBar
import com.hoscodagama.ui.screens.AuthScreen
import com.hoscodagama.ui.screens.DoctorDashboardScreen
import com.hoscodagama.ui.screens.DriverDashboardScreen
import com.hoscodagama.ui.screens.EmergencyMapScreen
import com.hoscodagama.ui.screens.MedicalIdScreen
import com.hoscodagama.ui.screens.SosDispatchScreen
import com.hoscodagama.ui.screens.TriageChatScreen
import com.hoscodagama.ui.theme.CitizenAmethyst
import com.hoscodagama.ui.theme.ClinicalCyan
import com.hoscodagama.ui.theme.ClinicalTeal
import com.hoscodagama.ui.theme.DoctorTeal
import com.hoscodagama.ui.theme.GridBackground
import com.hoscodagama.ui.theme.GridOnSurface
import com.hoscodagama.ui.theme.GridOnSurfaceMuted
import com.hoscodagama.ui.theme.GridPrimaryContainer
import com.hoscodagama.ui.theme.GridSurfaceContainer
import com.hoscodagama.ui.theme.GridSurfaceLow
import com.hoscodagama.ui.theme.ParamedicAmber
import com.hoscodagama.ui.viewmodel.MedGridViewModel
import com.hoscodagama.ui.viewmodel.StaffViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.serialization.Serializable

@Serializable
object SosDispatchRoute

@Serializable
object LiveMapRoute

@Serializable
object TriageChatRoute

@Serializable
object MedicalIdRoute

private data class NavDestinationItem(
    val label: String,
    val route: Any,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val GRID_DESTINATIONS = listOf(
    NavDestinationItem(
        label = "SOS",
        route = SosDispatchRoute,
        selectedIcon = Icons.Filled.Emergency,
        unselectedIcon = Icons.Outlined.Emergency,
        testTag = "nav_sos_tab"
    ),
    NavDestinationItem(
        label = "Map",
        route = LiveMapRoute,
        selectedIcon = Icons.Filled.Map,
        unselectedIcon = Icons.Outlined.Map,
        testTag = "nav_map_tab"
    ),
    NavDestinationItem(
        label = "AI Triage",
        route = TriageChatRoute,
        selectedIcon = Icons.Filled.Chat,
        unselectedIcon = Icons.Outlined.Chat,
        testTag = "nav_chat_tab"
    ),
    NavDestinationItem(
        label = "Med ID",
        route = MedicalIdRoute,
        selectedIcon = Icons.Filled.Badge,
        unselectedIcon = Icons.Outlined.Badge,
        testTag = "nav_med_id_tab"
    )
)

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
fun MedGridAppRoot(auth: FirebaseAuth = Firebase.auth) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    var staffDenialBanner by remember { mutableStateOf<String?>(null) }
    var sessionResolution by remember { mutableStateOf<SessionResolution>(SessionResolution.Loading) }

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = CredentialManager.create(context),
                onAuthSuccess = {},
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    LaunchedEffect(currentUser?.uid) {
        val user = currentUser
        if (user == null) {
            sessionResolution = SessionResolution.Loading
            return@LaunchedEffect
        }
        sessionResolution = SessionResolution.Loading
        val dbId = context.applicationContext.getString(R.string.firestore_database_id)
        val repo = MedGridRepository(FirebaseFirestore.getInstance(dbId), auth)
        val resolution = repo.resolveSessionForUser(user)
        if (resolution is SessionResolution.DeniedStaff) {
            staffDenialBanner = resolution.message
            sessionResolution = resolution
            signOutUser(context = context, scope = scope)
        } else {
            staffDenialBanner = null
            sessionResolution = resolution
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(
            externalError = staffDenialBanner,
            onClearExternalError = { staffDenialBanner = null },
            onAuthSuccess = { staffDenialBanner = null }
        )
    } else {
        when (val resolved = sessionResolution) {
            is SessionResolution.Loading, is SessionResolution.DeniedStaff -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = ClinicalTeal)
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Verifying Hoscodagama Role & Hospital Affiliation...",
                            style = MaterialTheme.typography.labelMedium,
                            color = GridOnSurfaceMuted
                        )
                    }
                }
            }
            is SessionResolution.Citizen -> {
                key(resolved.uid) {
                    CitizenMedGridShell(
                        currentUserId = resolved.uid,
                        userEmail = resolved.email,
                        userDisplayName = resolved.displayName
                    )
                }
            }
            is SessionResolution.Staff -> {
                key(resolved.uid, resolved.staffMember.email) {
                    StaffMedGridShell(
                        uid = resolved.uid,
                        initialStaff = resolved.staffMember
                    )
                }
            }
        }
    }
}

@Composable
private fun StaffMedGridShell(
    uid: String,
    initialStaff: StaffMember
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val staffViewModel: StaffViewModel = viewModel(
        key = "staff_$uid",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val ragRepo = RagContextRepository()
                val triageService = GeminiTriageService(
                    db = db,
                    auth = Firebase.auth,
                    ragContextRepository = ragRepo,
                    geminiTriageRepository = GeminiTriageRepository()
                )
                StaffViewModel(
                    repository = MedGridRepository(db),
                    uid = uid,
                    initialStaff = initialStaff,
                    triageService = triageService
                )
            }
        }
    )

    val staffProfile by staffViewModel.staffProfileState.collectAsStateWithLifecycle()
    val dispatchesState by staffViewModel.hospitalDispatchesState.collectAsStateWithLifecycle()
    val driverLocation by staffViewModel.driverLocation.collectAsStateWithLifecycle()
    val driverBearing by staffViewModel.driverBearing.collectAsStateWithLifecycle()
    val driverSpeedKmh by staffViewModel.driverSpeedKmh.collectAsStateWithLifecycle()
    val isStreamingLocation by staffViewModel.isStreamingLocation.collectAsStateWithLifecycle()
    val isUpdating by staffViewModel.isUpdating.collectAsStateWithLifecycle()
    val bannerMessage by staffViewModel.bannerMessage.collectAsStateWithLifecycle()
    val doctorChatsByDispatch by staffViewModel.doctorChatsByDispatch.collectAsStateWithLifecycle()
    val doctorCopilotStreaming by staffViewModel.doctorCopilotStreaming.collectAsStateWithLifecycle()
    val doctorCopilotBusyDispatchId by staffViewModel.doctorCopilotBusyDispatchId.collectAsStateWithLifecycle()
    val sharedPortfolioByPatient by staffViewModel.sharedPortfolioByPatient.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            staffViewModel.clearBanner()
        }
    }

    val isDoctor = staffProfile.roleEnum == AppRole.DOCTOR
    val roleLabel = if (isDoctor) "DOCTOR" else "DRIVER"
    val roleColor = if (isDoctor) DoctorTeal else ParamedicAmber

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = GridBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopTacticalBar(
                title = "Hoscodagama",
                userEmail = staffProfile.email,
                isLiveGps = true,
                roleLabel = roleLabel,
                roleColor = roleColor,
                hospitalAffiliation = staffProfile.hospitalName,
                onSignOutClick = {
                    signOutUser(context = context, scope = scope)
                },
                modifier = Modifier.statusBarsPadding()
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isDoctor) {
                DoctorDashboardScreen(
                    staffProfile = staffProfile,
                    dispatchesState = dispatchesState,
                    onSetDutyStatus = staffViewModel::setDutyStatus,
                    onSaveClinicalRecord = staffViewModel::updateDoctorClinicalRecord,
                    onResolveDispatch = staffViewModel::resolveDispatchAsDoctor,
                    doctorChatsByDispatch = doctorChatsByDispatch,
                    doctorCopilotStreaming = doctorCopilotStreaming,
                    doctorCopilotBusyDispatchId = doctorCopilotBusyDispatchId,
                    sharedPortfolioByPatient = sharedPortfolioByPatient,
                    onLoadPatientPortfolio = staffViewModel::loadPatientPortfolioForDoctor,
                    onSendDoctorAiMessage = staffViewModel::sendDoctorAiMessage
                )
            } else {
                DriverDashboardScreen(
                    staffProfile = staffProfile,
                    driverLocation = driverLocation,
                    driverBearing = driverBearing,
                    driverSpeedKmh = driverSpeedKmh,
                    isStreamingLocation = isStreamingLocation,
                    dispatchesState = dispatchesState,
                    isUpdating = isUpdating,
                    onSetDutyStatus = staffViewModel::setDutyStatus,
                    onRefreshGps = { active -> staffViewModel.refreshDriverGps(context, active) },
                    onStartLocationStream = { staffViewModel.startDriverLocationStream(context) },
                    onStopLocationStream = { staffViewModel.stopDriverLocationStream() },
                    onAdvanceTrip = staffViewModel::advanceDriverTrip,
                    onAdjustEta = staffViewModel::adjustDispatchEta
                )
            }
        }
    }
}

@Composable
private fun CitizenMedGridShell(
    currentUserId: String,
    userEmail: String,
    userDisplayName: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val viewModel: MedGridViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val ragRepo = RagContextRepository()
                val triageService = GeminiTriageService(
                    db = db,
                    auth = Firebase.auth,
                    ragContextRepository = ragRepo,
                    geminiTriageRepository = GeminiTriageRepository()
                )
                MedGridViewModel(
                    repository = MedGridRepository(db),
                    triageService = triageService,
                    ragRepository = ragRepo,
                    liveVoiceManager = GeminiLiveVoiceManager(ragRepo),
                    currentUserId = currentUserId,
                    userEmail = userEmail,
                    userDisplayName = userDisplayName
                )
            }
        }
    )

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val userProfileState by viewModel.userProfileState.collectAsStateWithLifecycle()
    val dispatchesState by viewModel.dispatchesState.collectAsStateWithLifecycle()
    val hospitals by viewModel.hospitalsState.collectAsStateWithLifecycle()
    val selectedHospitalId by viewModel.selectedHospitalId.collectAsStateWithLifecycle()
    val triageMessagesState by viewModel.triageMessagesState.collectAsStateWithLifecycle()
    val selectedCategory by viewModel.selectedCategory.collectAsStateWithLifecycle()
    val selectedTriageLevel by viewModel.selectedTriageLevel.collectAsStateWithLifecycle()
    val dispatchNotes by viewModel.dispatchNotes.collectAsStateWithLifecycle()
    val liveHeartRate by viewModel.liveHeartRate.collectAsStateWithLifecycle()
    val liveSpo2 by viewModel.liveSpo2.collectAsStateWithLifecycle()
    val isDispatching by viewModel.isDispatching.collectAsStateWithLifecycle()
    val aiAssessmentState by viewModel.aiAssessmentState.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingReply.collectAsStateWithLifecycle()
    val isChatStreaming by viewModel.isChatStreaming.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val autoRecordedBanner by viewModel.autoRecordedBanner.collectAsStateWithLifecycle()
    val liveVoiceState by viewModel.liveVoiceState.collectAsStateWithLifecycle()
    val sbarBriefState by viewModel.sbarBriefState.collectAsStateWithLifecycle()
    val hospitalAlertState by viewModel.hospitalAlertState.collectAsStateWithLifecycle()
    val isSavingProfile by viewModel.isSavingProfile.collectAsStateWithLifecycle()
    val currentLocation by viewModel.currentLocation.collectAsStateWithLifecycle()
    val isLiveGps by viewModel.isLiveGpsFix.collectAsStateWithLifecycle()
    val nearbyNodes by viewModel.nearbyNodes.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()
    val healthDocumentsState by viewModel.healthDocumentsState.collectAsStateWithLifecycle()
    val isUploadingDocuments by viewModel.isUploadingDocuments.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val navigateToTab: (Any) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = GridBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopTacticalBar(
                    title = "Hoscodagama",
                    userEmail = userEmail,
                    isLiveGps = isLiveGps,
                    roleLabel = "CITIZEN",
                    roleColor = CitizenAmethyst,
                    onSignOutClick = {
                        signOutUser(context = context, scope = scope)
                    },
                    modifier = Modifier.statusBarsPadding()
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        modifier = Modifier.navigationBarsPadding(),
                        containerColor = GridSurfaceLow,
                        contentColor = GridOnSurface
                    ) {
                        GRID_DESTINATIONS.forEach { item ->
                            val selected = currentDestination?.hasRoute(item.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(item.route) },
                                modifier = Modifier.testTag(item.testTag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = if (item.route is SosDispatchRoute) GridPrimaryContainer else ClinicalCyan,
                                    selectedTextColor = GridOnSurface,
                                    indicatorColor = GridSurfaceContainer,
                                    unselectedIconColor = GridOnSurfaceMuted,
                                    unselectedTextColor = GridOnSurfaceMuted
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = GridSurfaceLow,
                        contentColor = GridOnSurface
                    ) {
                        GRID_DESTINATIONS.forEach { item ->
                            val selected = currentDestination?.hasRoute(item.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(item.route) },
                                modifier = Modifier.testTag(item.testTag),
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = { Text(item.label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = if (item.route is SosDispatchRoute) GridPrimaryContainer else CitizenAmethyst,
                                    selectedTextColor = GridOnSurface,
                                    indicatorColor = GridSurfaceContainer,
                                    unselectedIconColor = GridOnSurfaceMuted,
                                    unselectedTextColor = GridOnSurfaceMuted
                                )
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = SosDispatchRoute,
                    modifier = Modifier.weight(1f)
                ) {
                    composable<SosDispatchRoute> {
                        SosDispatchScreen(
                            dispatchesState = dispatchesState,
                            hospitals = hospitals,
                            selectedHospitalId = selectedHospitalId,
                            selectedCategory = selectedCategory,
                            selectedTriageLevel = selectedTriageLevel,
                            dispatchNotes = dispatchNotes,
                            liveHeartRate = liveHeartRate,
                            liveSpo2 = liveSpo2,
                            isDispatching = isDispatching,
                            aiAssessmentState = aiAssessmentState,
                            hospitalAlertState = hospitalAlertState,
                            currentLocation = currentLocation,
                            isLiveGps = isLiveGps,
                            onSelectHospital = viewModel::selectHospital,
                            onSelectCategory = viewModel::selectCategory,
                            onSelectTriageLevel = viewModel::selectTriageLevel,
                            onNotesChange = viewModel::updateDispatchNotes,
                            onAdjustVitals = viewModel::adjustLiveVitals,
                            onSyncVitalsToDispatch = viewModel::pushVitalsToActiveDispatch,
                            onRunAiTriage = viewModel::runAiSymptomTriage,
                            onSendAssessmentToHospital = { assessment ->
                                viewModel.sendTriageToHospitalWebPortal(
                                    summaryText = "${assessment.headline}: ${assessment.responderSummary}",
                                    urgencyOverride = assessment.triageLevel,
                                    doctorBriefOverride = assessment.doctorClinicalSummary.ifBlank { null }
                                )
                            },
                            onConfirmSosHold = viewModel::triggerSosDispatch,
                            onCancelDispatch = viewModel::cancelDispatch,
                            onOpenMap = { navigateToTab(LiveMapRoute) }
                        )
                    }

                    composable<LiveMapRoute> {
                        val activeDispatch = (dispatchesState as? UiState.Success)?.data
                            ?.firstOrNull { !it.statusEnum.isTerminal }
                        EmergencyMapScreen(
                            currentLocation = currentLocation,
                            isLiveGps = isLiveGps,
                            nearbyNodes = nearbyNodes,
                            onRefreshLocation = { viewModel.refreshDeviceLocation(context) },
                            activeDispatch = activeDispatch,
                            onStartLocationStream = { viewModel.startCitizenLocationStream(context) },
                            onStopLocationStream = { viewModel.stopCitizenLocationStream() }
                        )
                    }

                    composable<TriageChatRoute> {
                        val profile = (userProfileState as? UiState.Success)?.data
                        TriageChatScreen(
                            messagesState = triageMessagesState,
                            streamingReply = streamingReply,
                            isStreaming = isChatStreaming,
                            chatError = chatError,
                            liveVoiceState = liveVoiceState,
                            hospitalAlertState = hospitalAlertState,
                            userProfile = profile,
                            hospitals = hospitals,
                            selectedHospitalId = selectedHospitalId,
                            autoRecordedBanner = autoRecordedBanner,
                            onDismissAutoRecordedBanner = viewModel::clearAutoRecordedBanner,
                            onSelectHospital = viewModel::selectHospital,
                            onSendMessage = viewModel::sendTriageChatMessage,
                            onClearChat = viewModel::clearTriageChat,
                            onStartLiveVoice = { viewModel.startLiveVoiceTriage() },
                            onStopLiveVoice = viewModel::stopLiveVoiceTriage,
                            onContactHospitalWebApp = { summary, hospQuery, urgency ->
                                viewModel.sendTriageToHospitalWebPortal(
                                    summaryText = summary,
                                    targetHospitalQuery = hospQuery,
                                    urgencyOverride = urgency
                                )
                            }
                        )
                    }

                    composable<MedicalIdRoute> {
                        MedicalIdScreen(
                            profileState = userProfileState,
                            isSavingProfile = isSavingProfile,
                            sbarBriefState = sbarBriefState,
                            onSaveProfile = viewModel::saveMedicalId,
                            onGenerateSbarBrief = viewModel::generateSbarBrief,
                            healthDocumentsState = healthDocumentsState,
                            isUploadingDocuments = isUploadingDocuments,
                            onAttachPortfolioUris = { uris, category, note, shared ->
                                viewModel.attachHealthPortfolioUris(
                                    context = context,
                                    uris = uris,
                                    category = category,
                                    note = note,
                                    sharedWithHospitals = shared
                                )
                            },
                            onToggleDocumentSharing = viewModel::toggleDocumentSharing,
                            onDeleteDocument = viewModel::deleteHealthDocument
                        )
                    }
                }
            }
        }
    }
}
