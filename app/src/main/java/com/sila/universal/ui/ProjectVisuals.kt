package com.sila.universal.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Factory
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Icons a user can pick for a project card. Keys are stored in the database. */
val ProjectIcons: List<Pair<String, ImageVector>> = listOf(
    "dashboard" to Icons.Default.Dashboard,
    "building" to Icons.Default.Apartment,
    "factory" to Icons.Default.Factory,
    "chart" to Icons.Default.BarChart,
    "tasks" to Icons.Default.Assignment,
    "people" to Icons.Default.Groups,
    "inventory" to Icons.Default.Inventory2,
    "maintenance" to Icons.Default.Build,
    "security" to Icons.Default.Security,
    "housekeeping" to Icons.Default.CleaningServices,
    "finance" to Icons.Default.Payments,
    "calendar" to Icons.Default.CalendarMonth,
    "map" to Icons.Default.Map,
    "training" to Icons.Default.School,
    "health" to Icons.Default.LocalHospital,
    "logistics" to Icons.Default.LocalShipping,
)

val ProjectColors: List<Color> = listOf(
    Color(0xFFC62828), Color(0xFF00A3A3), Color(0xFF7C4DFF), Color(0xFFF59E0B),
    Color(0xFF2F6FED), Color(0xFF16A34A), Color(0xFFDB2777), Color(0xFF475569),
)

fun iconFor(key: String): ImageVector = ProjectIcons.firstOrNull { it.first == key }?.second ?: Icons.Default.Dashboard
fun colorFor(index: Int): Color = ProjectColors[Math.floorMod(index, ProjectColors.size)]

@Composable
fun ProjectIconTile(icon: String, color: Int, size: Int = 48) {
    val c = colorFor(color)
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size / 3.2).dp)).background(c.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(iconFor(icon), contentDescription = null, tint = c, modifier = Modifier.size((size * 0.55).dp))
    }
}
