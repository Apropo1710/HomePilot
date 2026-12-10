package de.homepilot.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp

/**
 * App-weiter Schiebeschalter, etwas kleiner als der Material-Standard (Nutzerwunsch 08.12.2026).
 * Liegt im Paket de.homepilot.app und hat daher Vorrang vor `androidx.compose.material3.*` –
 * alle unqualifizierten `Switch(...)`-Aufrufe der App nutzen automatisch diese Variante.
 */
@Composable
internal fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Box(modifier.size(width = 44.dp, height = 32.dp), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            // Seit 1.54.0 feste HomePilot-Farben: im Dark Mode war der Knopf sonst lila (Nutzer will kein Lila).
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = androidx.compose.ui.graphics.Color.White,
                checkedTrackColor = androidx.compose.ui.graphics.Color(0xFF1769AA),
                checkedBorderColor = androidx.compose.ui.graphics.Color(0xFF1769AA),
                checkedIconColor = androidx.compose.ui.graphics.Color(0xFF1769AA)
            ),
            modifier = Modifier.wrapContentSize(unbounded = true).scale(0.8f)
        )
    }
}
