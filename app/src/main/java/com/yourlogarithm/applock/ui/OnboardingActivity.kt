package com.yourlogarithm.applock.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yourlogarithm.applock.AppGraph
import com.yourlogarithm.applock.R
import com.yourlogarithm.applock.lock.PinSetupActivity
import com.yourlogarithm.applock.service.AppLockAccessibilityService

/**
 * Launcher screen. Doubles as setup checklist and as the entry point to the settings screen, so
 * there is only ever one tile on the TV home screen.
 */
class OnboardingActivity : ComponentActivity() {

    /** Bumped in [onResume] to re-read state that can change while we are in the background. */
    private var refreshToken by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppGraph.init(this)

        setContent {
            val token = refreshToken
            val locked by AppGraph.lockRepository.lockedPackages.collectAsState()
            AppLockTheme {
                Surface(Modifier.fillMaxSize()) {
                    key(token) {
                        Checklist(
                            hasPin = AppGraph.pinStore.hasPin(),
                            serviceRunning = AppLockAccessibilityService.isRunning,
                            lockedCount = locked.size,
                            onSetPin = { startActivity(PinSetupActivity.intent(this)) },
                            onOpenAccessibility = ::openAccessibilitySettings,
                            onOpenApps = {
                                startActivity(Intent(this, SettingsActivity::class.java))
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshToken++
    }

    private fun openAccessibilitySettings() {
        val opened = runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.isSuccess
        if (!opened) {
            Toast.makeText(this, R.string.onboarding_step_service_body, Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
private fun Checklist(
    hasPin: Boolean,
    serviceRunning: Boolean,
    lockedCount: Int,
    onSetPin: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenApps: () -> Unit,
) {
    val firstRow = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstRow.requestFocus() } }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 48.dp, vertical = 40.dp),
    ) {
        ScreenTitle(text = stringResource(R.string.onboarding_title))

        if (hasPin && !serviceRunning) {
            Text(
                stringResource(R.string.onboarding_service_missing),
                color = Color(0xFFFF6B6B),
                fontSize = 15.sp,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }

        TvRow(
            title = stringResource(R.string.onboarding_step_pin_title),
            subtitle = stringResource(R.string.onboarding_step_pin_body),
            trailing = { StateBadge(hasPin, checkedLabel = "SET", uncheckedLabel = "TODO") },
            modifier = Modifier.focusRequester(firstRow),
            onClick = onSetPin,
        )

        TvRow(
            title = stringResource(R.string.onboarding_step_service_title),
            subtitle = stringResource(R.string.onboarding_step_service_body),
            trailing = { StateBadge(serviceRunning) },
            onClick = onOpenAccessibility,
        )

        TvRow(
            title = stringResource(R.string.onboarding_step_apps_title),
            subtitle = stringResource(R.string.onboarding_step_apps_body),
            trailing = {
                StateBadge(
                    lockedCount > 0,
                    checkedLabel = "$lockedCount",
                    uncheckedLabel = "NONE",
                )
            },
            enabled = hasPin,
            onClick = onOpenApps,
        )
    }
}
