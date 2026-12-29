package com.dipdev.themutemaster.ui.screens.workday

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dipdev.themutemaster.ui.components.CustomTopBar
import com.dipdev.themutemaster.workday.RosterPreview

/** Read-only beta concept. No persistence, scheduler, permissions, or telemetry. */
@Composable
fun RosterPreviewScreen(onBack: () -> Unit, criticalError: Boolean) {
    // Intentionally avoid rememberSaveable: personal roster text must not enter saved-state storage.
    var input by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<RosterPreview.Result?>(null) }
    val example = "2027-01-01 06:00-15:00\n2027-01-02 OFF\n2027-01-03 22:00-06:00"
    Column(
        modifier = Modifier.fillMaxSize().then(if (criticalError) Modifier else Modifier.statusBarsPadding())
    ) {
        CustomTopBar(title = "Workday preview", onBackClick = onBack)
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Your upcoming shifts", style = MaterialTheme.typography.headlineSmall)
            Text("Paste only your own dated shifts. Review them before deciding what your phone should do.")
            Text("Preview only • Nothing is saved or activated. Missing dates are unspecified, not days off.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.take(RosterPreview.MAX_INPUT + 1); result = null },
                label = { Text("Roster (up to 14 days)") },
                placeholder = { Text(example) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                maxLines = 8,
                isError = input.length > RosterPreview.MAX_INPUT,
                supportingText = if (input.length > RosterPreview.MAX_INPUT) {
                    { Text("Input exceeds 4,096 characters.") }
                } else null
            )
            Text("Use YYYY-MM-DD HH:mm-HH:mm or YYYY-MM-DD OFF. Times use 24-hour format.",
                style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { input = example; result = null }) { Text("Try sample roster") }
            Button(onClick = { result = RosterPreview.parse(input) }, modifier = Modifier.fillMaxWidth(),
                enabled = input.isNotBlank() && input.length <= RosterPreview.MAX_INPUT) {
                Text("Review roster")
            }
            result?.let { preview ->
                if (preview.isValid()) {
                    Text("Review ${preview.shifts.size} dated rows", style = MaterialTheme.typography.titleMedium)
                    preview.shifts.forEach { shift ->
                        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(shift.date, style = MaterialTheme.typography.titleMedium)
                                Text(if (shift.off) "Day off" else "${shift.start} – ${shift.end}${if (shift.overnight) " (next day)" else ""}")
                            }
                        }
                    }
                    Text("Preview complete. No routines or alarms were created.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text("Fix these entries first", style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error)
                    preview.errors.forEach { error ->
                        Text(error, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
