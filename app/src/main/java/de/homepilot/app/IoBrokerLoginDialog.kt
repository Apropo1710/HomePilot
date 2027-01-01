package de.homepilot.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Fragt Benutzer und Passwort für den ioBroker-WebSocket-Adapter ab; erscheint auch, wenn ioBroker die Anmeldung ablehnt. */
@Composable
internal fun IoBrokerLoginDialog(onSaved: () -> Unit = {}) {
    if (!IoBrokerLogin.prompt) return
    var user by remember { mutableStateOf(IoBrokerLogin.username) }
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val remove = user.isBlank() && password.isEmpty()
    HomePilotDialog(
        onDismissRequest = { IoBrokerLogin.dismiss() },
        title = { Text("ioBroker-Anmeldung") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    (IoBrokerLogin.problem?.let { "$it " } ?: "") +
                        "Gib den ioBroker-Benutzer ein, nicht dein HomePilot-Konto. Die Daten bleiben verschlüsselt auf diesem Handy.",
                    fontSize = 13.sp
                )
                OutlinedTextField(user, { user = it }, label = { Text("ioBroker-Benutzer") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    password, { password = it }, label = { Text("ioBroker-Passwort") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (visible) "Passwort verbergen" else "Passwort anzeigen"
                            )
                        }
                    }
                )
                if (remove && IoBrokerLogin.username.isNotEmpty()) Text("Beide Felder leer: Die gespeicherte Anmeldung wird entfernt.", fontSize = 12.sp)
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(
                enabled = (user.isNotBlank() && password.isNotEmpty()) || (remove && IoBrokerLogin.username.isNotEmpty()),
                onClick = {
                    if (IoBrokerLogin.save(user, password)) onSaved()
                    else error = "Die Zugangsdaten konnten nicht sicher gespeichert werden."
                }
            ) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = { IoBrokerLogin.dismiss() }) { Text("Später") } }
    )
}
