package com.example.solardesigner.strings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class SolarStringController(initialStrings: List<SolarString> = emptyList()) {
    var strings by mutableStateOf(initialStrings)
        private set

    var selectedStringId by mutableStateOf<String?>(null)
        private set

    var editingString by mutableStateOf<SolarString?>(null)
        private set

    val selectedString: SolarString?
        get() = strings.find { it.id == selectedStringId }

    fun selectString(id: String?) {
        selectedStringId = id
    }

    fun startEditing(target: SolarString) {
        editingString = target
    }

    fun dismissEditing() {
        editingString = null
    }

    fun updateString(id: String, newName: String, newPanelCount: Int) {
        strings = strings.map { item ->
            if (item.id == id) {
                item.copy(
                    name = newName.trim().ifEmpty { item.name },
                    panelCount = newPanelCount.coerceAtLeast(0)
                )
            } else {
                item
            }
        }
        editingString = null
    }

    fun deleteString(id: String) {
        strings = strings.filterNot { it.id == id }
        if (selectedStringId == id) {
            selectedStringId = null
        }
        if (editingString?.id == id) {
            editingString = null
        }
    }
}
