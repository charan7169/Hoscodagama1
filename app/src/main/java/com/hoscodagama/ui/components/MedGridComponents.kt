package com.hoscodagama.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hoscodagama.ui.theme.CitizenAmethyst
import com.hoscodagama.ui.theme.ClinicalTeal
import com.hoscodagama.ui.theme.GridBorderStructural
import com.hoscodagama.ui.theme.GridError
import com.hoscodagama.ui.theme.GridInputWell
import com.hoscodagama.ui.theme.GridOnSurface
import com.hoscodagama.ui.theme.GridOnSurfaceMuted
import com.hoscodagama.ui.theme.GridPrimaryContainer
import com.hoscodagama.ui.theme.GridSurfaceContainer
import com.hoscodagama.ui.theme.GridSurfaceContainerHigh
import com.hoscodagama.ui.theme.GridSurfaceLow
import com.hoscodagama.ui.theme.TelemetryTabularLabelStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun RoleStatusBadge(
    text: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(22.dp)
            .clip(MaterialTheme.shapes.small)
            .background(accentColor.copy(alpha = 0.16f))
            .border(1.dp, accentColor.copy(alpha = 0.85f), MaterialTheme.shapes.small)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = accentColor,
            maxLines = 1
        )
    }
}

@Composable
fun TriageSpineCard(
    spineColor: Color,
    modifier: Modifier = Modifier,
    containerColor: Color = GridSurfaceContainer,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(1.dp, GridBorderStructural)
    ) {
        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(spineColor)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                content = content
            )
        }
    }
}

@Composable
fun TopTacticalBar(
    title: String,
    userEmail: String,
    isLiveGps: Boolean,
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier,
    roleLabel: String = "CITIZEN",
    roleColor: Color = CitizenAmethyst,
    hospitalAffiliation: String? = null
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = GridSurfaceLow,
        border = BorderStroke(1.dp, GridBorderStructural)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(GridPrimaryContainer.copy(alpha = 0.18f))
                        .border(1.dp, GridPrimaryContainer, MaterialTheme.shapes.small),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.HealthAndSafety,
                        contentDescription = "Hoscodagama Emblem",
                        tint = GridPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = GridOnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        RoleStatusBadge(
                            text = roleLabel,
                            accentColor = roleColor
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isLiveGps) ClinicalTeal else roleColor)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = hospitalAffiliation?.takeIf { it.isNotBlank() }
                                ?: userEmail.ifBlank { "Verified Grid Session" },
                            style = MaterialTheme.typography.labelMedium,
                            color = GridOnSurfaceMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            IconButton(
                onClick = onSignOutClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("sign_out_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = "Sign out of Hoscodagama",
                    tint = GridOnSurfaceMuted
                )
            }
        }
    }
}

@Composable
fun EmergencyHoldButton(
    isDispatching: Boolean,
    onConfirmedHold: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var isHolding by remember { mutableStateOf(false) }
    var holdProgress by remember { mutableFloatStateOf(0f) }

    val bgColor by animateColorAsState(
        targetValue = if (isHolding) Color(0xFFB91C1C) else GridPrimaryContainer,
        label = "sosBg"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(bgColor)
            .border(1.dp, Color(0xFFFF8A80), MaterialTheme.shapes.medium)
            .testTag("sos_hold_button")
            .pointerInput(isDispatching) {
                if (isDispatching) return@pointerInput
                detectTapGestures(
                    onPress = {
                        isHolding = true
                        holdProgress = 0f
                        val job = scope.launch {
                            val totalMs = 2000L
                            val stepMs = 40L
                            var elapsed = 0L
                            while (elapsed < totalMs) {
                                delay(stepMs)
                                elapsed += stepMs
                                holdProgress = (elapsed.toFloat() / totalMs).coerceIn(0f, 1f)
                            }
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            isHolding = false
                            holdProgress = 0f
                            onConfirmedHold()
                        }
                        tryAwaitRelease()
                        if (job.isActive) {
                            job.cancel()
                        }
                        isHolding = false
                        holdProgress = 0f
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        if (holdProgress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(holdProgress)
                    .fillMaxHeight()
                    .background(Color.White.copy(alpha = 0.24f))
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (isDispatching) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "DISPATCHING EMERGENCY UNIT...",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.TouchApp,
                    contentDescription = "Press and hold 2 seconds to trigger SOS",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.Start) {
                    Text(
                        text = if (isHolding) "KEEP HOLDING FOR SOS..." else "HOLD 2s TO DISPATCH SOS",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = if (isHolding) {
                            "CONFIRMATION: ${(holdProgress * 100).toInt()}%"
                        } else {
                            "PRESS & HOLD PREVENTING ACCIDENTAL CODE RED"
                        },
                        style = TelemetryTabularLabelStyle,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                }
            }
        }
    }
}

@Composable
fun MedGridTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    errorText: String? = null,
    testTagName: String = "medgrid_input"
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = if (errorText != null) GridError else GridOnSurfaceMuted,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTagName),
            singleLine = singleLine,
            minLines = minLines,
            isError = errorText != null,
            placeholder = {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = GridOnSurfaceMuted.copy(alpha = 0.6f)
                )
            },
            trailingIcon = if (errorText != null) {
                {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = "Validation error",
                        tint = GridError
                    )
                }
            } else {
                null
            },
            shape = MaterialTheme.shapes.small,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = GridInputWell,
                unfocusedContainerColor = GridInputWell,
                errorContainerColor = GridInputWell,
                focusedBorderColor = CitizenAmethyst,
                unfocusedBorderColor = GridBorderStructural,
                errorBorderColor = GridError,
                focusedTextColor = GridOnSurface,
                unfocusedTextColor = GridOnSurface,
                cursorColor = CitizenAmethyst
            )
        )
        if (errorText != null) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.labelMedium,
                color = GridError,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
fun TacticalSectionHeader(
    title: String,
    trailingTag: String? = null,
    trailingColor: Color = GridSurfaceContainerHigh,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium,
            color = GridOnSurfaceMuted
        )
        if (trailingTag != null) {
            RoleStatusBadge(text = trailingTag, accentColor = trailingColor)
        }
    }
}
