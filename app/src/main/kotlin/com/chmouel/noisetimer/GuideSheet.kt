package com.chmouel.noisetimer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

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
internal fun GuideSheet(guide: SleepGuide, accent: Color, onDismiss: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf(guide) }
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
                Button(
                    onClick = {
                        NoiseEngine.setGuide(selected)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.done)) }
            }
        }
    }
}
