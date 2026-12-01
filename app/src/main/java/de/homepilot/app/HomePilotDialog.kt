package de.homepilot.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Ablage für offene [HomePilotDialog]s. Die Dialoge werden nicht als eigenes Android-Fenster,
 * sondern als Ebene über der App gezeichnet ([HomePilotDialogHost]). Dadurch gelten dieselben
 * Abstände zu Statusleiste, Android-Navigation und Tastatur wie im Rest der App.
 */
internal class HomePilotDialogHostState {
    val dialogs = mutableStateListOf<Pair<Any, State<@Composable () -> Unit>>>()
}

internal val LocalHomePilotDialogHost = staticCompositionLocalOf<HomePilotDialogHostState?> { null }

/** Einmal um den App-Inhalt (innerhalb von MaterialTheme) legen; zeichnet alle offenen Dialoge darüber. */
@Composable
internal fun HomePilotDialogHost(content: @Composable () -> Unit) {
    val state = remember { HomePilotDialogHostState() }
    CompositionLocalProvider(LocalHomePilotDialogHost provides state) {
        Box(Modifier.fillMaxSize()) {
            content()
            state.dialogs.forEach { (token, dialog) -> key(token) { dialog.value() } }
        }
    }
}

/**
 * Dialog für die ganze App (statt `AlertDialog`): bleibt mit Tastatur bedienbar, Inhalt und Knöpfe
 * scrollen gemeinsam, unten bleibt der Abstand zur Android-Navigation, die aussieht wie überall in
 * der App. Parameter wie bei `AlertDialog`. Im [text]-Inhalt kein eigenes `verticalScroll`/`heightIn`
 * verwenden – gescrollt wird hier.
 */
@Composable
internal fun HomePilotDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    dismissOnClickOutside: Boolean = true
) {
    val host = LocalHomePilotDialogHost.current
    val layer: @Composable () -> Unit = {
        HomePilotDialogLayer(onDismissRequest, confirmButton, modifier, dismissButton, icon, title, text, dismissOnClickOutside)
    }
    val content = rememberUpdatedState(layer)
    if (host == null) {
        // Nur als Rückfall (sollte nicht vorkommen): direkt an Ort und Stelle zeichnen.
        content.value()
        return
    }
    val token = remember { Any() }
    DisposableEffect(host, token) {
        val entry = token to content
        host.dialogs.add(entry)
        onDispose { host.dialogs.remove(entry) }
    }
}

@Composable
private fun HomePilotDialogLayer(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier,
    dismissButton: (@Composable () -> Unit)?,
    icon: (@Composable () -> Unit)?,
    title: (@Composable () -> Unit)?,
    text: (@Composable () -> Unit)?,
    dismissOnClickOutside: Boolean
) {
    BackHandler { onDismissRequest() }
    val outside = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            // Statusleiste und Android-Navigation bleiben frei und unverdunkelt wie im Rest der App.
            .systemBarsPadding()
            .background(Color.Black.copy(alpha = 0.40f))
            .clickable(interactionSource = outside, indication = null) { if (dismissOnClickOutside) onDismissRequest() }
            .imePadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier.widthIn(max = 560.dp).fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
            shadowElevation = 6.dp
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp)) {
                if (icon != null) {
                    Box(Modifier.fillMaxWidth().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.iconContentColor) { icon() }
                    }
                }
                if (title != null) {
                    Box(
                        Modifier.fillMaxWidth().padding(bottom = 16.dp),
                        contentAlignment = if (icon != null) Alignment.Center else Alignment.CenterStart
                    ) {
                        CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.titleContentColor) {
                            ProvideTextStyle(MaterialTheme.typography.headlineSmall) { title() }
                        }
                    }
                }
                if (text != null) {
                    Box(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
                        CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.textContentColor) {
                            ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    if (dismissButton != null) {
                        dismissButton()
                        Spacer(Modifier.width(8.dp))
                    }
                    confirmButton()
                }
            }
        }
    }
}

/**
 * Ganze Seite als Ebene über der App (z. B. Formulare mit vielen Feldern wie „Neues ToDo“).
 * Nutzt dieselbe Ablage wie [HomePilotDialog]: oben Kopfzeile mit Schließen, Titel und Aktionen
 * (z. B. „Speichern“), darunter scrollender Inhalt. Hält Abstand zu Statusleiste, Android-Navigation
 * und Tastatur, sodass die volle Höhe über der Tastatur genutzt wird. Zurück schließt die Seite.
 */
@Composable
internal fun HomePilotFullScreenPage(
    title: String,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    val host = LocalHomePilotDialogHost.current
    val layer: @Composable () -> Unit = { HomePilotFullScreenLayer(title, onClose, actions, content) }
    val current = rememberUpdatedState(layer)
    if (host == null) {
        current.value()
        return
    }
    val token = remember { Any() }
    DisposableEffect(host, token) {
        val entry = token to current
        host.dialogs.add(entry)
        onDispose { host.dialogs.remove(entry) }
    }
}

@Composable
private fun HomePilotFullScreenLayer(
    title: String,
    onClose: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    BackHandler { onClose() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Schließen")
                }
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1)
                actions()
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        }
    }
}
