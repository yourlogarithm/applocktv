package com.yourlogarithm.applock.ui

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yourlogarithm.applock.AppGraph
import com.yourlogarithm.applock.R
import com.yourlogarithm.applock.data.AppEntry
import com.yourlogarithm.applock.data.InstalledApps
import com.yourlogarithm.applock.data.LockRepository
import com.yourlogarithm.applock.lock.LockActivity
import com.yourlogarithm.applock.lock.PinSetupActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Lock list and options. Gated behind the PIN — an editable lock list that anyone can open would
 * defeat the point.
 */
class SettingsActivity : ComponentActivity() {

    private var authorized by mutableStateOf(false)

    private val authLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) authorized = true else finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppGraph.init(this)

        authorized = !AppGraph.pinStore.hasPin() || AppGraph.isAuthenticated()
        if (!authorized) authLauncher.launch(LockActivity.authIntent(this))

        setContent {
            AppLockTheme {
                Surface(Modifier.fillMaxSize()) {
                    if (authorized) {
                        SettingsScreen(
                            repository = AppGraph.lockRepository,
                            onChangePin = { startActivity(PinSetupActivity.intent(this)) },
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        // Leaving settings drops the proof of PIN entry, so re-entering asks again.
        AppGraph.clearAuthentication()
        super.onDestroy()
    }
}

private val GRACE_PRESETS = longArrayOf(0L, 10_000L, 30_000L, 60_000L, 300_000L)

@Composable
private fun SettingsScreen(
    repository: LockRepository,
    onChangePin: () -> Unit,
) {
    val context = LocalContext.current
    val locked by repository.lockedPackages.collectAsState()
    val grace by repository.graceMillis.collectAsState()
    var protectSettings by remember { mutableStateOf(repository.protectSystemSettings) }
    var confirmProtect by remember { mutableStateOf(false) }

    val apps by produceState<List<AppEntry>?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { InstalledApps.list(context) }
    }

    val firstRow = remember { FocusRequester() }
    LaunchedEffect(apps) { if (apps != null) runCatching { firstRow.requestFocus() } }

    if (confirmProtect) {
        ProtectSettingsDialog(
            onConfirm = {
                confirmProtect = false
                protectSettings = true
                repository.setProtectSystemSettings(
                    enabled = true,
                    settingsPackages = InstalledApps.systemSettingsPackages(context),
                )
            },
            onDismiss = { confirmProtect = false },
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 40.dp),
    ) {
        item {
            ScreenTitle(
                text = stringResource(R.string.settings_title),
                subtitle = stringResource(
                    R.string.settings_locked_count,
                    locked.size,
                    apps?.size ?: 0,
                ),
            )
        }

        item { SectionHeader(stringResource(R.string.settings_section_options)) }

        item {
            TvRow(
                title = stringResource(R.string.settings_change_pin),
                onClick = onChangePin,
            )
        }

        item {
            TvRow(
                title = stringResource(R.string.settings_grace),
                subtitle = graceLabel(grace),
                onClick = {
                    val next = GRACE_PRESETS.indexOfFirst { it == grace }
                        .let { current -> GRACE_PRESETS[(current + 1) % GRACE_PRESETS.size] }
                    repository.setGraceMillis(next)
                },
            )
        }

        item {
            TvRow(
                title = stringResource(R.string.settings_protect_settings),
                subtitle = stringResource(R.string.settings_protect_settings_body),
                trailing = { StateBadge(protectSettings) },
                onClick = {
                    if (protectSettings) {
                        protectSettings = false
                        repository.setProtectSystemSettings(
                            enabled = false,
                            settingsPackages = InstalledApps.systemSettingsPackages(context),
                        )
                    } else {
                        confirmProtect = true
                    }
                },
            )
        }

        item { SectionHeader(stringResource(R.string.settings_section_apps)) }

        val list = apps
        if (list == null) {
            item { CircularProgressIndicator(Modifier.padding(16.dp)) }
        } else if (list.isEmpty()) {
            item { Text(stringResource(R.string.settings_no_apps)) }
        } else {
            items(list, key = { it.packageName }) { entry ->
                val isLocked = entry.packageName in locked
                TvRow(
                    title = entry.label,
                    subtitle = entry.packageName,
                    leading = { AppIcon(entry.icon) },
                    trailing = {
                        StateBadge(isLocked, checkedLabel = "LOCKED", uncheckedLabel = "OPEN")
                    },
                    modifier = if (entry == list.first()) {
                        Modifier.focusRequester(firstRow)
                    } else {
                        Modifier
                    },
                    onClick = { repository.setLocked(entry.packageName, !isLocked) },
                )
            }
        }
    }
}

@Composable
private fun ProtectSettingsDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { confirmFocus.requestFocus() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_protect_settings)) },
        text = { Text(stringResource(R.string.settings_protect_settings_body)) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.focusRequester(confirmFocus)) {
                Text(stringResource(R.string.settings_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_cancel))
            }
        },
    )
}

@Composable
private fun graceLabel(millis: Long): String {
    val context = LocalContext.current
    return when {
        millis <= 0L -> context.getString(R.string.settings_grace_immediate)
        millis < 60_000L -> context.getString(
            R.string.settings_grace_seconds,
            (millis / 1000L).toInt(),
        )
        else -> context.getString(R.string.settings_grace_minutes, (millis / 60_000L).toInt())
    }
}
