package com.example.solardesigner.strings

data class SolarString(
    val id: String,
    val name: String,
    val colorHex: Long,
    val panelCount: Int,
    val panelIds: List<String> = emptyList()
)
