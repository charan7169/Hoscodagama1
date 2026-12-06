package com.hoscodagama.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.hoscodagama.R
import com.hoscodagama.data.repository.GoogleSignInButton
import com.hoscodagama.data.repository.signInStaffWithEmailPassword
import com.hoscodagama.ui.components.RoleStatusBadge
import com.hoscodagama.ui.components.TriageSpineCard
import com.hoscodagama.ui.theme.CitizenAmethyst
import com.hoscodagama.ui.theme.ClinicalCyan
import com.hoscodagama.ui.theme.ClinicalTeal
import com.hoscodagama.ui.theme.GridBackground
import com.hoscodagama.ui.theme.GridBorderStructural
import com.hoscodagama.ui.theme.GridError
import com.hoscodagama.ui.theme.GridErrorContainer
import com.hoscodagama.ui.theme.GridOnErrorContainer
import com.hoscodagama.ui.theme.GridOnSurface
import com.hoscodagama.ui.theme.GridOnSurfaceMuted
import com.hoscodagama.ui.theme.GridPrimaryContainer
import com.hoscodagama.ui.theme.GridSurfaceContainer
import com.hoscodagama.ui.theme.GridSurfaceLow
import com.hoscodagama.ui.theme.ParamedicAmber
import com.hoscodagama.ui.theme.TelemetryTabularLabelStyle

import androidx.compose.material.icons.filled.CheckCircle
import com.hoscodagama.data.model.AppRole

@Composable
fun AuthScreen(
    externalError: String?,
    onClearExternalError: () -> Unit,
    onAuthSuccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    var staffExpanded by rememberSaveable { mutableStateOf(false) }
    var selectedStaffRoleName by rememberSaveable { mutableStateOf(AppRole.DOCTOR.name) }
    val selectedStaffRole = remember(selectedStaffRoleName) { AppRole.fromRaw(selectedStaffRoleName) }
    var staffEmail by rememberSaveable { mutableStateOf("") }
    var staffPassword by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var isStaffSigningIn by remember { mutableStateOf(false) }
    var localAuthError by remember { mutableStateOf<String?>(null) }

    val activeError = externalError ?: localAuthError

    val submitStaffLogin: () -> Unit = {
        keyboardController?.hide()
        onClearExternalError()
        localAuthError = null
        signInStaffWithEmailPassword(
            email = staffEmail,
            password = staffPassword,
            scope = scope,
            onStart = { isStaffSigningIn = true },
            onAuthSuccess = {
                isStaffSigningIn = false
                localAuthError = null
                onAuthSuccess()
            },
            onAuthError = { message ->
                isStaffSigningIn = false
                localAuthError = message
            }
        )
    }

    val selectRoleAndExpand: (AppRole) -> Unit = { role ->
        selectedStaffRoleName = role.name
        staffExpanded = true
        localAuthError = null
        onClearExternalError()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(GridBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 580.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Tactical Hero Artwork Banner
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = GridSurfaceLow,
                border = BorderStroke(1.dp, GridBorderStructural)
            ) {
                Box(modifier = Modifier.height(176.dp)) {
                    Image(
                        painter = painterResource(id = R.drawable.img_grid_hero),
                        contentDescription = "Hoscodagama tactical radar visualization",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        GridBackground.copy(alpha = 0.25f),
                                        GridBackground.copy(alpha = 0.92f)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RoleStatusBadge(
                                text = "GRID ONLINE · 24/7",
                                accentColor = ClinicalTeal
                            )
                            RoleStatusBadge(
                                text = "ROLE-BASED ACCESS",
                                accentColor = CitizenAmethyst
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.displaySmall,
                                color = GridOnSurface
                            )
                            Text(
                                text = "UNIFIED HOSPITAL · AMBULANCE · CITIZEN GRID",
                                style = TelemetryTabularLabelStyle,
                                color = ClinicalTeal
                            )
                        }
                    }
                }
            }

            if (activeError != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("auth_error_banner"),
                    shape = MaterialTheme.shapes.small,
                    color = GridErrorContainer,
                    border = BorderStroke(1.dp, GridError)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = "Authentication Error",
                            tint = GridOnErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = activeError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = GridOnErrorContainer
                        )
                    }
                }
            }

            // (a) Citizen Portal: Sign in with Google
            TriageSpineCard(
                spineColor = CitizenAmethyst,
                containerColor = GridSurfaceContainer
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Person,
                            contentDescription = "Citizen Portal",
                            tint = CitizenAmethyst,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Citizen Emergency Portal",
                            style = MaterialTheme.typography.headlineSmall,
                            color = GridOnSurface
                        )
                    }
                    RoleStatusBadge(
                        text = "CITIZEN",
                        accentColor = CitizenAmethyst
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Sign in with Google to request emergency ambulances, share live GPS & vitals telemetry, view MapTiler satellite tracking, and run Gemini Voice + RAG triage.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = GridOnSurfaceMuted
                )

                Spacer(modifier = Modifier.height(14.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CapabilityRow(
                        icon = Icons.Filled.LocalHospital,
                        accent = GridPrimaryContainer,
                        title = "Request Emergency Ambulance & Live CAD",
                        subtitle = "GPS pickup routing to registered Firebase hospitals"
                    )
                    CapabilityRow(
                        icon = Icons.Filled.Map,
                        accent = ClinicalCyan,
                        title = "MapTiler Hybrid-v4 Live Radar",
                        subtitle = "Satellite-hybrid tiles, ER centers & unit telemetry"
                    )
                    CapabilityRow(
                        icon = Icons.Filled.GraphicEq,
                        accent = ClinicalTeal,
                        title = "Gemini Live Voice + RAG Memory",
                        subtitle = "Real-time voice triage grounded in your Medical ID"
                    )
                    CapabilityRow(
                        icon = Icons.Filled.Badge,
                        accent = CitizenAmethyst,
                        title = "Citizen Medical ID & Vitals Vault",
                        subtitle = "Share heart rate, blood type & SBAR brief on SOS"
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                GoogleSignInButton(
                    onAuthSuccess = {
                        onClearExternalError()
                        localAuthError = null
                        onAuthSuccess()
                    },
                    onAuthError = { message ->
                        localAuthError = message
                    },
                    enabled = !isStaffSigningIn,
                    buttonLabel = "Sign in with Google"
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = "Zero-Trust Security",
                        tint = ClinicalTeal,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "First-time Google users are registered automatically as CITIZEN",
                        style = MaterialTheme.typography.labelMedium,
                        color = GridOnSurfaceMuted
                    )
                }
            }

            // (b) Expandable Hospital Staff Login (Doctors & Drivers)
            TriageSpineCard(
                spineColor = ClinicalTeal,
                containerColor = GridSurfaceContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .clickable {
                            staffExpanded = !staffExpanded
                        }
                        .padding(vertical = 4.dp)
                        .testTag("staff_login_expand_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MedicalServices,
                            contentDescription = "Hospital Staff Login",
                            tint = ClinicalTeal,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Hospital Staff Login (Doctors & Drivers)",
                                style = MaterialTheme.typography.titleMedium,
                                color = GridOnSurface
                            )
                            Text(
                                text = "Email & password provisioned by Hospital Admin Web Portal",
                                style = MaterialTheme.typography.labelMedium,
                                color = GridOnSurfaceMuted
                            )
                        }
                    }
                    Icon(
                        imageVector = if (staffExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (staffExpanded) "Collapse staff login" else "Expand staff login",
                        tint = ClinicalTeal
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StaffRoleSelectButton(
                        icon = Icons.Filled.MedicalServices,
                        label = "DOCTOR",
                        subtitle = "ER Command",
                        accent = ClinicalTeal,
                        selected = staffExpanded && selectedStaffRole == AppRole.DOCTOR,
                        testTagName = "staff_role_doctor_button",
                        onClick = { selectRoleAndExpand(AppRole.DOCTOR) },
                        modifier = Modifier.weight(1f)
                    )
                    StaffRoleSelectButton(
                        icon = Icons.Filled.LocalShipping,
                        label = "DRIVER",
                        subtitle = "EMS Dispatch",
                        accent = ParamedicAmber,
                        selected = staffExpanded && selectedStaffRole == AppRole.DRIVER,
                        testTagName = "staff_role_driver_button",
                        onClick = { selectRoleAndExpand(AppRole.DRIVER) },
                        modifier = Modifier.weight(1f)
                    )
                }

                AnimatedVisibility(visible = staffExpanded) {
                    val isDoctorSelected = selectedStaffRole == AppRole.DOCTOR
                    val roleAccent = if (isDoctorSelected) ClinicalTeal else ParamedicAmber
                    val roleLabel = if (isDoctorSelected) "Doctor" else "Driver"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HorizontalDivider(color = GridBorderStructural)

                        Text(
                            text = if (isDoctorSelected) {
                                "Doctor Portal: Sign in with your Hospital-provisioned credentials to view live patient vitals, inbound ambulances & trauma bays."
                            } else {
                                "Driver Portal: Sign in with your Hospital-provisioned credentials for MapTiler navigation, duty pause & trip status updates."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = roleAccent
                        )

                        OutlinedTextField(
                            value = staffEmail,
                            onValueChange = {
                                staffEmail = it
                                localAuthError = null
                                onClearExternalError()
                            },
                            label = { Text("$roleLabel Email") },
                            placeholder = {
                                Text(
                                    if (isDoctorSelected) "sarah.chen@hoscodagama.med"
                                    else "carlos.rivera@hoscodagama.med"
                                )
                            },
                            singleLine = true,
                            enabled = !isStaffSigningIn,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ClinicalTeal,
                                unfocusedBorderColor = GridBorderStructural,
                                focusedLabelColor = ClinicalTeal,
                                unfocusedLabelColor = GridOnSurfaceMuted,
                                focusedTextColor = GridOnSurface,
                                unfocusedTextColor = GridOnSurface,
                                cursorColor = ClinicalTeal,
                                focusedContainerColor = GridSurfaceLow,
                                unfocusedContainerColor = GridSurfaceLow
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_email_input")
                        )

                        OutlinedTextField(
                            value = staffPassword,
                            onValueChange = {
                                staffPassword = it
                                localAuthError = null
                                onClearExternalError()
                            },
                            label = { Text("Password") },
                            placeholder = { Text("Enter assigned password") },
                            singleLine = true,
                            enabled = !isStaffSigningIn,
                            visualTransformation = if (passwordVisible) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.testTag("staff_password_visibility_toggle")
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) {
                                            Icons.Filled.VisibilityOff
                                        } else {
                                            Icons.Filled.Visibility
                                        },
                                        contentDescription = if (passwordVisible) {
                                            "Hide password"
                                        } else {
                                            "Show password"
                                        },
                                        tint = GridOnSurfaceMuted
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { submitStaffLogin() }
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ClinicalTeal,
                                unfocusedBorderColor = GridBorderStructural,
                                focusedLabelColor = ClinicalTeal,
                                unfocusedLabelColor = GridOnSurfaceMuted,
                                focusedTextColor = GridOnSurface,
                                unfocusedTextColor = GridOnSurface,
                                cursorColor = ClinicalTeal,
                                focusedContainerColor = GridSurfaceLow,
                                unfocusedContainerColor = GridSurfaceLow
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("staff_password_input")
                        )

                        val roleAccentBtn = if (selectedStaffRole == AppRole.DOCTOR) ClinicalTeal else ParamedicAmber
                        val roleTitleBtn = if (selectedStaffRole == AppRole.DOCTOR) "Doctor" else "Driver"

                        Button(
                            onClick = submitStaffLogin,
                            enabled = !isStaffSigningIn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("staff_sign_in_button"),
                            shape = MaterialTheme.shapes.medium,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = roleAccentBtn,
                                contentColor = Color.White,
                                disabledContainerColor = roleAccentBtn.copy(alpha = 0.45f),
                                disabledContentColor = Color.White.copy(alpha = 0.7f)
                            )
                        ) {
                            if (isStaffSigningIn) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    color = Color.White,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "AUTHENTICATING $roleTitleBtn...".uppercase(),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Sign In as $roleTitleBtn",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Sign In as $roleTitleBtn",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        GoogleSignInButton(
                            onAuthSuccess = {
                                onClearExternalError()
                                localAuthError = null
                                onAuthSuccess()
                            },
                            onAuthError = { message ->
                                localAuthError = message
                            },
                            enabled = !isStaffSigningIn,
                            buttonLabel = "Staff Google Sign-In ($roleTitleBtn)",
                            modifier = Modifier.testTag("staff_google_sign_in_button")
                        )

                        Text(
                            text = "Verified against your Hospital Admin Firestore profile (DOCTOR / DRIVER).",
                            style = MaterialTheme.typography.labelMedium,
                            color = GridOnSurfaceMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StaffRoleSelectButton(
    icon: ImageVector,
    label: String,
    subtitle: String,
    accent: Color,
    selected: Boolean,
    testTagName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.testTag(testTagName),
        shape = MaterialTheme.shapes.small,
        color = if (selected) accent.copy(alpha = 0.24f) else GridSurfaceLow,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) accent else accent.copy(alpha = 0.55f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = if (selected) Icons.Filled.CheckCircle else icon,
                contentDescription = "$label login option",
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) GridOnSurface else accent,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = GridOnSurfaceMuted
                )
            }
        }
    }
}

@Composable
private fun CapabilityRow(
    icon: ImageVector,
    accent: Color,
    title: String,
    subtitle: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(GridSurfaceLow)
            .border(1.dp, GridBorderStructural, MaterialTheme.shapes.small)
            .padding(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(MaterialTheme.shapes.small)
                .background(accent.copy(alpha = 0.16f))
                .border(1.dp, accent.copy(alpha = 0.6f), MaterialTheme.shapes.small),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = GridOnSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = GridOnSurfaceMuted
            )
        }
    }
}
