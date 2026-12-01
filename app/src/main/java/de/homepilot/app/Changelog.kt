package de.homepilot.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Changelog aus `assets/changelog.md` (verständlich geschrieben, neueste Version oben).
 * Format: `## <Version> – <Datum>` als Überschrift, darunter Punkte mit `- `.
 * Der App-Build bricht ab, wenn für die aktuelle Version kein Eintrag existiert (siehe app/build.gradle.kts).
 */
internal data class ChangelogVersion(val title: String, val points: List<String>)

internal fun parseChangelog(raw: String): List<ChangelogVersion> {
    val versions = mutableListOf<ChangelogVersion>()
    var title: String? = null
    val points = mutableListOf<String>()
    fun flush() { title?.let { versions += ChangelogVersion(it, points.toList()) }; points.clear() }
    raw.lineSequence().map { it.trimEnd() }.forEach { line ->
        when {
            line.startsWith("## ") -> { flush(); title = line.removePrefix("## ").trim() }
            line.startsWith("- ") && title != null -> points += line.removePrefix("- ").trim()
            line.startsWith("  ") && points.isNotEmpty() && line.isNotBlank() -> points[points.lastIndex] = points.last() + " " + line.trim()
        }
    }
    flush()
    return versions
}

@Composable
internal fun ChangelogSection(text: Color) {
    val context = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val versions = remember {
        runCatching { context.assets.open("changelog.md").bufferedReader().use { it.readText() } }
            .map { parseChangelog(it) }
            .getOrDefault(emptyList())
    }
    // Auf die Bildschirmhöhe begrenzt; darin wird gescrollt.
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.6f).dp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Changelog", color = text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Was sich in den Versionen geändert hat", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            }
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = if (expanded) "Einklappen" else "Ausklappen", tint = Blue)
        }
        if (expanded) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (versions.isEmpty()) Text("Kein Changelog vorhanden.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                versions.forEach { version ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(version.title, color = text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        version.points.forEach { point ->
                            Row {
                                Text("•", color = Blue, fontSize = 12.sp)
                                Spacer(Modifier.width(6.dp))
                                Text(point, color = text, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
