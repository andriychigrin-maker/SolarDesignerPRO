package com.example.solardesigner.strings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun SelectedStringActionBar(
    selectedString: SolarString,
    onEdit: (SolarString) -> Unit,
    onDelete: (SolarString) -> Unit,
    onClearSelection: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        tonalElevation = 3.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Обрано: ${selectedString.name} (${selectedString.panelCount} шт.)",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f)
            )
            Row {
                IconButton(onClick = { onEdit(selectedString) }) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Редагувати стрінг"
                    )
                }
                IconButton(onClick = { onDelete(selectedString) }) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Видалити стрінг"
                    )
                }
                IconButton(onClick = onClearSelection) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Зняти вибір"
                    )
                }
            }
        }
    }
}

@Composable
fun EditSolarStringDialog(
    target: SolarString,
    onDismiss: () -> Unit,
    onSave: (id: String, name: String, panelCount: Int) -> Unit
) {
    var nameInput by remember(target.id) { mutableStateOf(target.name) }
    var countInput by remember(target.id) { mutableStateOf(target.panelCount.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Редагувати стрінг") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Назва стрінга") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = countInput,
                    onValueChange = { countInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Кількість панелей") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val updatedCount = countInput.toIntOrNull() ?: target.panelCount
                    onSave(target.id, nameInput, updatedCount)
                }
            ) {
                Text("Зберегти")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Скасувати")
            }
        }
    )
}
