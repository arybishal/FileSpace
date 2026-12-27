package com.arybishal.filespace

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The ONE rename dialog for Browse / Recent / Gallery / Search /
 * categories / preview. MediaStore items (Recent etc.) go through
 * DISPLAY_NAME update; when Android needs write consent for a file
 * another app owns, the system consent sheet is shown and the same
 * rename is retried — never a bare "denied".
 */
@Composable
fun RenameItemDialog(
    state: AppState,
    item: FsItem,
    existingNames: Set<String>,
    onDismiss: () -> Unit,
    onRenamed: (FsItem) -> Unit,
) {
    val context = LocalContext.current
    var newName by remember(item.id) { mutableStateOf(item.name) }
    var nameError by remember(item.id) { mutableStateOf<String?>(null) }
    var busy by remember(item.id) { mutableStateOf(false) }
    var pendingName by remember(item.id) { mutableStateOf<String?>(null) }

    fun finish(name: String) {
        val renamed = item.copy(
            name = name,
            id = if (item.id.startsWith("content://")) item.id
                 else File(File(item.id).parentFile, name).absolutePath)
        // Refresh Recent/Search/Gallery/category caches; scroll anchors
        // are untouched so exact position restores.
        state.invalidateItemCaches(item.id)
        state.resumeTick++
        state.snackbar("Renamed to $name")
        onRenamed(renamed)
        onDismiss()
    }

    // Consent launcher is declared below; attempt() reaches it via this ref.
    val launchConsent = remember { mutableStateOf<((android.content.IntentSender) -> Unit)?>(null) }

    fun attempt(name: String, afterConsent: Boolean = false) {
        busy = true
        state.scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                FileEngine.renameOutcome(context, item, name)
            }
            busy = false
            when (outcome) {
                is FileEngine.RenameOutcome.Success -> finish(name)
                is FileEngine.RenameOutcome.Error -> nameError = outcome.message
                is FileEngine.RenameOutcome.NeedsConsent -> {
                    if (afterConsent) {
                        nameError = "Android still would not rename this file " +
                            "even after consent. Try renaming it from its " +
                            "folder in Browse."
                    } else {
                        pendingName = name
                        launchConsent.value?.invoke(outcome.sender)
                    }
                }
            }
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val name = pendingName
        pendingName = null
        if (result.resultCode == Activity.RESULT_OK && name != null) {
            attempt(name, afterConsent = true)
        } else {
            nameError = "Rename cancelled — Android needs your permission " +
                "to rename a file owned by another app."
        }
    }

    launchConsent.value = { sender ->
        consentLauncher.launch(IntentSenderRequest.Builder(sender).build())
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Rename") },
        text = {
            Column {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it; nameError = null },
                    label = { Text("New name") }, singleLine = true,
                    isError = nameError != null,
                    supportingText = nameError?.let { { Text(it) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (extensionChanged(item.name, newName.trim())) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "You are changing the file extension " +
                            "(.${item.extension}). The file may no longer " +
                            "open in the same apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
                if (isMediaStoreId(item.id)) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Android may ask for permission to rename this " +
                            "file, because another app created it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val name = newName.trim()
                val err = validateName(name, existingNames - item.name)
                if (err != null) { nameError = err; return@Button }
                if (name == item.name) { onDismiss(); return@Button }
                attempt(name)
            }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") }
        },
    )
}
