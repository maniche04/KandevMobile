package ca.mslab.forge.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.mslab.forge.data.SavedConnection
import ca.mslab.forge.data.routing.serverRoutes
import ca.mslab.forge.push.RelayClient
import ca.mslab.forge.security.*
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.*
import kotlinx.coroutines.*

@Composable
internal fun ReceivePhoneSetup(busy: Boolean, approve: (PhoneSetup, Boolean) -> Unit) {
    val context = LocalContext.current
    val relay = remember { RelayClient.get(context) }
    val scope = rememberCoroutineScope()
    var invite by remember { mutableStateOf<Invitation?>(null) }
    var setup by remember { mutableStateOf<PhoneSetup?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    fun read(text: String) {
        error = null
        invite = runCatching { Invitation.parse(text) }.getOrNull()
        if (invite == null) error = "Use a Forge setup code or invitation file from your administrator."
    }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(::read)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            working = true
            try {
                read(withContext(Dispatchers.IO) {
                    requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use {
                        val buffer = CharArray(2049)
                        var n = 0
                        while (n < buffer.size) {
                            val count = it.read(buffer, n, buffer.size - n)
                            if (count < 0) break
                            n += count
                        }
                        String(buffer, 0, n)
                    }
                })
            } catch (_: Exception) { error = "Could not read the invitation file." }
            finally { working = false }
        }
    }
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = !busy && !working, onClick = {
                scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                    .setBeepEnabled(false).setPrompt("Scan the code on your other phone"))
            }) { Text("Scan setup QR") }
            TextButton(enabled = !busy && !working, onClick = {
                picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }) { Text("Open invite") }
        }
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { ErrorNotice(it) }
    }
    invite?.let { code ->
        AlertDialog(onDismissRequest = { invite = null }, title = { Text("Open invitation?") },
            text = { Text("Only open a code you trust. Forge will contact ${code.relay} and use this invitation once. You can review the routes before connecting.") },
            dismissButton = { TextButton(onClick = { invite = null }) { Text("Cancel") } },
            confirmButton = { Button(onClick = {
                invite = null
                working = true
                scope.launch {
                    try { setup = relay.claim(code) }
                    catch (_: Exception) { error = "Check your LAN or Tailscale connection. Expired or used codes need a new invitation." }
                    finally { working = false }
                }
            }) { Text("Review") } })
    }
    setup?.let { value ->
        val status by relay.status.collectAsStateWithLifecycle()
        val available = relay.fcmAvailable && !status.registered
        var alerts by remember(value) { mutableStateOf(available) }
        AlertDialog(onDismissRequest = { setup = null }, title = { Text("Set up this phone") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    value.profile.serverRoutes().forEach { Text(it.url.toString()) }
                    if (available) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(alerts, { alerts = it })
                        Text("Pair away alerts and send a test via ${value.relay}")
                    } else Text(if (status.registered) "Your current alert pairing will stay in place."
                        else "Server access only. Away alerts need a Firebase build and Google Play services.")
                }
            },
            dismissButton = { TextButton(onClick = { setup = null }) { Text("Cancel") } },
            confirmButton = { Button(enabled = !busy, onClick = {
                setup = null
                approve(value, available && alerts)
            }) { Text("Connect") } })
    }
}

@Composable
internal fun ManagePhones(saved: SavedConnection) {
    val relay = RelayClient.get(LocalContext.current)
    val status by relay.status.collectAsStateWithLifecycle()
    if (!status.registered || !relay.canInvite) return
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var phones by remember { mutableStateOf<List<RelayClient.Phone>?>(null) }
    var revoke by remember { mutableStateOf<RelayClient.Phone?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    fun load(remove: String? = null) {
        working = true
        error = null
        scope.launch {
            try {
                if (remove != null) relay.revoke(remove)
                phones = relay.phones()
            } catch (_: Exception) { error = "Check relay connectivity and update the relay to manage phones." }
            finally { working = false }
        }
    }
    SettingsCard {
        Text("Paired phones", style = MaterialTheme.typography.titleMedium)
        Row {
            FilledTonalButton(onClick = { creating = true }) { Text("Add another phone") }
            TextButton(enabled = !working, onClick = { load() }) { Text("List phones") }
        }
        error?.let { ErrorNotice(it) }
        phones?.forEach { phone ->
            HorizontalDivider()
            val current = phone.id == relay.deviceId
            Text(if (current) "${phone.name} (this phone)" else phone.name)
            Text("Added ${phone.added.take(10)} · ID …${phone.id.takeLast(6)}", style = MaterialTheme.typography.bodySmall)
            Text("Last relay send attempt · ${phone.last ?: "Unknown"}", style = MaterialTheme.typography.bodySmall)
            if (!current) TextButton(enabled = !working, onClick = { revoke = phone }) { Text("Revoke alerts") }
        }
    }
    revoke?.let { phone ->
        AlertDialog(onDismissRequest = { revoke = null }, title = { Text("Revoke alerts for ${phone.name}?") },
            text = { Text("This removes the alert registration. Revoke Kandev and Cloudflare access separately.") },
            confirmButton = { TextButton(onClick = { revoke = null; load(phone.id) }) { Text("Revoke alerts") } },
            dismissButton = { TextButton(onClick = { revoke = null }) { Text("Cancel") } })
    }
    if (creating) InvitePhone(saved, relay) { creating = false }
}

@Composable
private fun InvitePhone(saved: SavedConnection, relay: RelayClient, close: () -> Unit) {
    var remote by remember { mutableStateOf<RemoteEnrollment?>(null) }
    val picker = rememberConnectionImport { remote = it }
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf<String?>(null) }
    val profile = remember(saved, remote) {
        runCatching { saved.forNewPhone(remote).also { it.serverRoutes() } }.getOrNull()
    }
    LaunchedEffect(code) { if (code != null) { delay(300_000); close() } }
    AlertDialog(properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = close, title = { Text("Add another phone") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val qr = code
                if (qr != null) {
                    val bitmap = remember(qr) { BarcodeEncoder().encodeBitmap(qr, BarcodeFormat.QR_CODE, 720, 720) }
                    Image(bitmap.asImageBitmap(), "One-time Forge invitation", Modifier.fillMaxWidth().aspectRatio(1f))
                    Text("On the new phone, tap Scan setup QR. Keep this code private. It works once for five minutes, even if you close this screen.")
                } else {
                    Text("Share the listed routes and their API tokens. The new phone gets its own relay credential.")
                    profile?.serverRoutes()?.forEach { Text(it.url.toString()) }
                    Text("For Cloudflare, import a fresh connection file issued for the new phone.")
                    TextButton(enabled = !working && !picker.busy, onClick = {
                        if (remote == null) picker.launch() else remote = null
                    }) { Text(if (remote == null) "Include new remote access" else "Remove remote access") }
                    if (profile == null) Text(if (remote == null) "A new remote file or a direct route is required."
                        else "Use a different file issued for this phone and the same server.")
                    if (remote == null) picker.notice?.let { Text(it) }
                    if (working) LinearProgressIndicator()
                    error?.let { ErrorNotice(it) }
                }
            }
        },
        confirmButton = {
            if (code == null) Button(enabled = profile != null && !working && !picker.busy, onClick = {
                working = true
                scope.launch {
                    try { code = relay.invite(requireNotNull(profile)) }
                    catch (_: Exception) { error = "Could not create an invitation. Check the relay address and version." }
                    finally { working = false }
                }
            }) { Text("Create code") }
        },
        dismissButton = { TextButton(onClick = close) { Text("Close") } })
}
