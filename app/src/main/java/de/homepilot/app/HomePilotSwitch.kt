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
            modifier = Modifier.wrapContentSize(unbounded = true).scale(0.8f)
        )
    }
}
