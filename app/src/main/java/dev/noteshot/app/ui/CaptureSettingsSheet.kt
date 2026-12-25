@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package dev.noteshot.app.ui

import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.capture.CaptureSessionState
import dev.noteshot.app.capture.CaptureSettings
import dev.noteshot.app.capture.CrossGestureAction
import dev.noteshot.app.capture.EdgeSide
import dev.noteshot.app.capture.EdgeTriggerMode
import kotlin.math.roundToInt

@Composable
fun CaptureSettingsSheet(
    onDismiss: () -> Unit,
    onStartSession: () -> Unit,
    onStopSession: () -> Unit,
    onToggleEdge: (Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val prefs = (context.applicationContext as NoteShotApp).prefs
    val settings by prefs.settings.collectAsState()
    val sessionActive by CaptureSessionState.sessionActive.collectAsState()
    val sessionCount by CaptureSessionState.sessionCaptureCount.collectAsState()
    val sessionProject by CaptureSessionState.sessionProjectName.collectAsState()

    var showOverlayDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(R.string.capture_settings_title), style = MaterialTheme.typography.titleLarge)

            // Session mode card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (sessionActive) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.session_section_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (sessionActive) {
                            stringResource(R.string.session_active_subtitle, sessionProject, sessionCount)
                        } else {
                            stringResource(R.string.session_inactive_subtitle)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (sessionActive) {
                        OutlinedButton(
                            onClick = {
                                Haptics.tick(view, settings.hapticsEnabled)
                                onStopSession()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.session_stop)) }
                    } else {
                        Button(
                            onClick = {
                                Haptics.confirm(view, settings.hapticsEnabled)
                                onDismiss()
                                onStartSession()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.session_start)) }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(stringResource(R.string.session_keep_label), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.session_keep_helper), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = settings.keepSession,
                            onCheckedChange = { checked ->
                                Haptics.tick(view, settings.hapticsEnabled)
                                prefs.update { it.copy(keepSession = checked) }
                            },
                        )
                    }
                }
            }

            HorizontalDivider()

            // Edge handle section
            Text(stringResource(R.string.edge_section_title), style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(stringResource(R.string.edge_enable_label), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.edge_enable_helper), style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = settings.edgeEnabled,
                    onCheckedChange = { wantEnable ->
                        Haptics.tick(view, settings.hapticsEnabled)
                        if (wantEnable && !Settings.canDrawOverlays(context)) {
                            showOverlayDialog = true
                        } else {
                            onToggleEdge(wantEnable)
                        }
                    },
                )
            }

            // Edge mode
            Text(stringResource(R.string.edge_mode_label), style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.edgeTriggerMode == EdgeTriggerMode.Swipe,
                    onClick = {
                        Haptics.tick(view, settings.hapticsEnabled)
                        prefs.update { it.copy(edgeTriggerMode = EdgeTriggerMode.Swipe) }
                    },
                    label = { Text(stringResource(R.string.edge_mode_swipe)) },
                )
                FilterChip(
                    selected = settings.edgeTriggerMode == EdgeTriggerMode.GesturePad,
                    onClick = {
                        Haptics.tick(view, settings.hapticsEnabled)
                        prefs.update { it.copy(edgeTriggerMode = EdgeTriggerMode.GesturePad) }
                    },
                    label = { Text(stringResource(R.string.edge_mode_gesture_pad)) },
                )
            }

            if (settings.edgeTriggerMode == EdgeTriggerMode.GesturePad) {
                Text(stringResource(R.string.edge_cross_action_label), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = settings.crossAction == CrossGestureAction.QuickSave,
                        onClick = {
                            Haptics.tick(view, settings.hapticsEnabled)
                            prefs.update { it.copy(crossAction = CrossGestureAction.QuickSave) }
                        },
                        label = { Text(stringResource(R.string.edge_cross_quick_save)) },
                    )
                    FilterChip(
                        selected = settings.crossAction == CrossGestureAction.OpenEditor,
                        onClick = {
                            Haptics.tick(view, settings.hapticsEnabled)
                            prefs.update { it.copy(crossAction = CrossGestureAction.OpenEditor) }
                        },
                        label = { Text(stringResource(R.string.edge_cross_open_editor)) },
                    )
                    FilterChip(
                        selected = settings.crossAction == CrossGestureAction.Cancel,
                        onClick = {
                            Haptics.tick(view, settings.hapticsEnabled)
                            prefs.update { it.copy(crossAction = CrossGestureAction.Cancel) }
                        },
                        label = { Text(stringResource(R.string.edge_cross_cancel)) },
                    )
                }
                // Only a quick capture skips the editor, so only then is there a note to ask for.
                if (settings.crossAction == CrossGestureAction.QuickSave) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(stringResource(R.string.quick_note_label), style = MaterialTheme.typography.bodyLarge)
                            Text(stringResource(R.string.quick_note_helper), style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(
                            checked = settings.quickNote,
                            onCheckedChange = { checked ->
                                Haptics.tick(view, settings.hapticsEnabled)
                                prefs.update { it.copy(quickNote = checked) }
                            },
                        )
                    }
                }
            }

            // Side
            Text(stringResource(R.string.edge_side_label), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.edgeSide == EdgeSide.Left,
                    onClick = {
                        Haptics.tick(view, settings.hapticsEnabled)
                        prefs.update { it.copy(edgeSide = EdgeSide.Left) }
                    },
                    label = { Text(stringResource(R.string.edge_side_left)) },
                )
                FilterChip(
                    selected = settings.edgeSide == EdgeSide.Right,
                    onClick = {
                        Haptics.tick(view, settings.hapticsEnabled)
                        prefs.update { it.copy(edgeSide = EdgeSide.Right) }
                    },
                    label = { Text(stringResource(R.string.edge_side_right)) },
                )
            }

            SliderRow(
                label = "${stringResource(R.string.edge_position_label)} (${(settings.edgePositionFraction * 100).roundToInt()}%)",
                value = settings.edgePositionFraction,
                range = 0.15f..0.85f,
                onChange = { v -> prefs.update { it.copy(edgePositionFraction = v) } },
            )
            SliderRow(
                label = "${stringResource(R.string.edge_height_label)} (${settings.edgeHeightDp.roundToInt()} dp)",
                value = settings.edgeHeightDp,
                range = 48f..120f,
                onChange = { v -> prefs.update { it.copy(edgeHeightDp = v) } },
            )
            SliderRow(
                label = "${stringResource(R.string.edge_opacity_label)} (${(settings.edgeOpacity * 100).roundToInt()}%)",
                value = settings.edgeOpacity,
                range = 0f..0.85f,
                onChange = { v -> prefs.update { it.copy(edgeOpacity = v) } },
            )

            Text(stringResource(R.string.edge_reposition_hint), style = MaterialTheme.typography.bodySmall)

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.haptics_label), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                Switch(
                    checked = settings.hapticsEnabled,
                    onCheckedChange = { enabled ->
                        prefs.update { it.copy(hapticsEnabled = enabled) }
                        Haptics.tick(view, enabled)
                    },
                )
            }

            HorizontalDivider()

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.share_tip_title), style = MaterialTheme.typography.labelLarge)
                    Text(stringResource(R.string.share_tip_body), style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }

    if (showOverlayDialog) {
        AlertDialog(
            onDismissRequest = { showOverlayDialog = false },
            title = { Text(stringResource(R.string.edge_permission_title)) },
            text = { Text(stringResource(R.string.edge_permission_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showOverlayDialog = false
                    onRequestOverlayPermission()
                }) { Text(stringResource(R.string.edge_permission_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showOverlayDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
