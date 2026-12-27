package com.chmouel.noisetimer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.NumberFormat

@Composable
internal fun SleepGuide.label() = stringResource(
    when (this) {
        SleepGuide.OFF -> R.string.timer_off
        SleepGuide.BREATHING -> R.string.breathing
        SleepGuide.WORD_SHUFFLE -> R.string.word_shuffle
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuideSheet(state: NoisePlayerState, accent: Color, onDismiss: () -> Unit) {
    val voice = state.voice
    var selected by rememberSaveable { mutableStateOf(state.guide) }
    var breathing by rememberSaveable { mutableIntStateOf(state.durations.breathing) }
    var shuffle by rememberSaveable { mutableIntStateOf(state.durations.shuffle) }
    var cues by rememberSaveable { mutableStateOf(voice.cues) }
    var language by rememberSaveable { mutableStateOf(voice.language) }
    var volume by rememberSaveable { mutableFloatStateOf(voice.volume) }
    val pending = VoiceSettings(cues, language, volume)
    DisposableEffect(selected, cues, language) {
        onDispose { NoiseEngine.stopPreview() }
    }
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = accent)) {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.sleep_guide),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                }
                Column(Modifier.selectableGroup()) {
                    SleepGuide.entries.forEach { mode ->
                        Row(
                            Modifier.fillMaxWidth().selectable(
                                selected = selected == mode,
                                role = Role.RadioButton,
                                onClick = { selected = mode },
                            ).heightIn(min = 48.dp).padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected == mode, onClick = null)
                            Column {
                                Text(mode.label(), style = MaterialTheme.typography.titleMedium)
                                val hint = when (mode) {
                                    SleepGuide.BREATHING -> R.string.breathing_hint
                                    SleepGuide.WORD_SHUFFLE -> R.string.shuffle_hint
                                    SleepGuide.OFF -> null
                                }
                                if (hint != null) {
                                    Text(
                                        stringResource(hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (selected != SleepGuide.OFF) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    GuideMenu(
                        title = stringResource(R.string.guide_duration),
                        options = selected.durations,
                        value = if (selected == SleepGuide.BREATHING) breathing else shuffle,
                        label = { stringResource(R.string.timer_minutes_short, it) },
                        onSelect = { if (selected == SleepGuide.BREATHING) breathing = it else shuffle = it },
                    )
                }
                if (selected == SleepGuide.BREATHING) {
                    Row(
                        Modifier.fillMaxWidth().toggleable(cues, role = Role.Switch) { cues = it }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.spoken_cues))
                            Text(
                                stringResource(R.string.cues_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = cues, onCheckedChange = null)
                    }
                }
                if (pending.enabled(selected)) {
                    VoiceControls(
                        pending,
                        masterMuted = state.volume == 0f,
                        onLanguage = { language = it },
                        onVolume = {
                            volume = it
                            NoiseEngine.setPreviewVolume(it)
                        },
                    )
                }
                Button(
                    onClick = {
                        NoiseEngine.setGuide(selected, pending, GuideDurations(breathing, shuffle))
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.done)) }
            }
        }
    }
}

@Composable
private fun <T> GuideMenu(
    title: String,
    options: List<T>,
    value: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, modifier = Modifier.weight(1f))
        Box {
            TextButton(onClick = { expanded = true }) {
                Text(label(value))
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(label(option)) },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun VoiceControls(
    settings: VoiceSettings,
    masterMuted: Boolean,
    onLanguage: (VoiceLanguage) -> Unit,
    onVolume: (Float) -> Unit,
) {
    GuideMenu(
        title = stringResource(R.string.voice_language),
        options = VoiceLanguage.entries,
        value = settings.language,
        label = { it.label() },
        onSelect = onLanguage,
    )
    Column {
        val label = stringResource(R.string.voice_volume)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, modifier = Modifier.weight(1f))
            Text(NumberFormat.getPercentInstance().format(settings.volume))
        }
        Slider(
            value = settings.volume,
            onValueChange = onVolume,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
    if (masterMuted) {
        Text(stringResource(R.string.master_muted), style = MaterialTheme.typography.bodySmall)
    }
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = { NoiseEngine.previewVoice(settings) },
            enabled = !masterMuted && settings.volume > 0f,
        ) {
            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
            Text(stringResource(R.string.preview), modifier = Modifier.padding(start = 8.dp))
        }
        Text(
            stringResource(R.string.ai_voice),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VoiceLanguage.label() = stringResource(
    when (this) {
        VoiceLanguage.ENGLISH -> R.string.english
        VoiceLanguage.FRENCH -> R.string.french
        VoiceLanguage.SPANISH -> R.string.spanish
        VoiceLanguage.PORTUGUESE -> R.string.portuguese
        VoiceLanguage.GERMAN -> R.string.german
        VoiceLanguage.ITALIAN -> R.string.italian
        VoiceLanguage.HINDI -> R.string.hindi
    },
)
