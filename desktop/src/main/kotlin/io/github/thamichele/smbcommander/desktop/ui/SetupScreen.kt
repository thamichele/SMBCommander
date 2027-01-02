// SPDX-License-Identifier: LicenseRef-Proprietary
/*
 * SetupScreen.kt - the sign-in to the NAS
 *
 * Only collects what the user types: connecting and storing is the job of AppModel.
 */
package io.github.thamichele.smbcommander.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.thamichele.smbcommander.desktop.AppModel
import io.github.thamichele.smbcommander.desktop.Config
import io.github.thamichele.smbcommander.desktop.Dialog

/**
 * SetupScreen() - asks for address, user and password of the NAS
 * @param model the app
 *
 * Return: nothing.
 */
@Composable
fun SetupScreen(model: AppModel) {
    val saved = model.settings
    var host by remember(saved.host) { mutableStateOf(saved.host) }
    var username by remember(saved.username) { mutableStateOf(saved.username) }
    var domain by remember(saved.domain) { mutableStateOf(saved.domain) }
    var password by remember { mutableStateOf("") }
    var isRemembered by remember { mutableStateOf(true) }
    val connect = { model.connect(host, username, password, domain, isRemembered) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), Alignment.Center) {
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Text(Config.APP_NAME, style = MaterialTheme.typography.headlineMedium)
                Text("Collegati al NAS della tua rete di casa.", color = LocalPalette.current.textSecondary)
                Field("Indirizzo del NAS", host, { host = it }, connect)
                Field("Utente", username, { username = it }, connect)
                Field("Password", password, { password = it }, connect, isSecret = true)
                Field("Dominio (di solito vuoto)", domain, { domain = it }, connect)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(isRemembered, { isRemembered = it })
                    Text("Ricorda la password nel portachiavi del PC")
                }
                model.connectError?.let { Text(it, color = LocalPalette.current.danger) }
                Button(connect, Modifier.fillMaxWidth(), enabled = !model.isConnecting) {
                    Text(if (model.isConnecting) "Collegamento…" else "Collega")
                }
                if (saved.host.isNotEmpty()) {
                    TextButton({ model.dialog = Dialog.Forget }, enabled = !model.isConnecting) { Text("Dimentica questo NAS") }
                }
            }
        }
        VersionLabel(Modifier.padding(16.dp))
    }
}

/**
 * VersionLabel() - the version of the app, at the bottom left of the window
 * @param modifier its place
 *
 * Return: nothing.
 */
@Composable
internal fun VersionLabel(modifier: Modifier = Modifier) {
    Text("Versione ${Config.version}", modifier, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, onEnter: () -> Unit, isSecret: Boolean = false) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = if (isSecret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onEnter() }),
    )
}
