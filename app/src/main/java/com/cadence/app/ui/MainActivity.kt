package com.cadence.app.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cadence.app.domain.AppThemeMode
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.ui.screens.AllAppsScreen
import com.cadence.app.ui.screens.AppRuleEditorSheet
import com.cadence.app.ui.screens.MetricsScreen
import com.cadence.app.ui.screens.OnboardingScreen
import com.cadence.app.ui.screens.SchedulesScreen
import com.cadence.app.ui.screens.SettingsScreen
import com.cadence.app.ui.screens.TodayScreen
import com.cadence.app.ui.theme.CadenceTheme

class MainActivity : ComponentActivity() {

    private val viewModel: CadenceViewModel by viewModels()
    private val deepLinkTab = mutableStateOf<String?>(null)
    private val deepLinkPackage = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        consumeIntent(intent)

        setContent {
            val loadedSettings by viewModel.settingsOrNull.collectAsState()
            val settings = loadedSettings ?: return@setContent
            val darkTheme = when (settings.themeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            CadenceTheme(darkTheme = darkTheme) {
                CadenceRoot(
                    viewModel = viewModel,
                    settings = settings,
                    deepLinkTab = deepLinkTab.value,
                    deepLinkPackage = deepLinkPackage.value,
                    onConsumeDeepLink = {
                        deepLinkTab.value = null
                        deepLinkPackage.value = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeIntent(intent)
    }

    private fun consumeIntent(intent: Intent?) {
        deepLinkTab.value = intent?.getStringExtra(EXTRA_OPEN_TAB)
        deepLinkPackage.value = intent?.getStringExtra(EXTRA_EDIT_PACKAGE)
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val EXTRA_EDIT_PACKAGE = "extra_edit_package"
        const val TAB_WEEKLY_INSIGHTS = "weekly_insights"
    }
}

private enum class CadenceRoute {
    HOME,
    METRICS,
    ALL_APPS,
    SCHEDULES,
    SETTINGS
}

@Composable
private fun CadenceRoot(
    viewModel: CadenceViewModel,
    settings: GlobalSettings,
    deepLinkTab: String?,
    deepLinkPackage: String?,
    onConsumeDeepLink: () -> Unit
) {
    val rules by viewModel.rules.collectAsState()
    val perAppSchedules by viewModel.perAppSchedules.collectAsState()
    val permissionHealth by viewModel.permissionHealth.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionsAndScreenTime()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearStatusMessage()
        }
    }

    if (!settings.onboardingCompleted) {
        OnboardingScreen(
            health = permissionHealth,
            onFinish = { viewModel.completeOnboarding() }
        )
        return
    }

    var route by rememberSaveable { mutableStateOf(CadenceRoute.HOME) }
    var editingAppPackage by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = route != CadenceRoute.HOME) {
        route = CadenceRoute.HOME
    }

    LaunchedEffect(deepLinkTab, deepLinkPackage) {
        if (deepLinkTab == MainActivity.TAB_WEEKLY_INSIGHTS) {
            route = CadenceRoute.METRICS
            onConsumeDeepLink()
        } else if (!deepLinkPackage.isNullOrBlank()) {
            editingAppPackage = deepLinkPackage
            onConsumeDeepLink()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            when (route) {
                CadenceRoute.HOME -> TodayScreen(
                    viewModel = viewModel,
                    onEditApp = { pkg -> editingAppPackage = pkg },
                    onOpenMetrics = { route = CadenceRoute.METRICS },
                    onOpenAllApps = { route = CadenceRoute.ALL_APPS },
                    onOpenSchedules = { route = CadenceRoute.SCHEDULES },
                    onOpenSettings = { route = CadenceRoute.SETTINGS }
                )
                CadenceRoute.METRICS -> MetricsScreen(
                    viewModel = viewModel,
                    onBack = { route = CadenceRoute.HOME },
                    onEditApp = { pkg -> editingAppPackage = pkg }
                )
                CadenceRoute.ALL_APPS -> AllAppsScreen(
                    viewModel = viewModel,
                    onBack = { route = CadenceRoute.HOME },
                    onSelectApp = { pkg -> editingAppPackage = pkg }
                )
                CadenceRoute.SCHEDULES -> SchedulesScreen(
                    viewModel = viewModel,
                    onBack = { route = CadenceRoute.HOME }
                )
                CadenceRoute.SETTINGS -> SettingsScreen(
                    viewModel = viewModel,
                    onBack = { route = CadenceRoute.HOME }
                )
            }
        }
    }

    // Shared clean Rule Editor sheet usable from Home, Metrics, or All Apps
    editingAppPackage?.let { pkg ->
        val existingRule = rules.firstOrNull { it.packageName == pkg }
        val appLabel = viewModel.container.installedApps.getAppLabel(pkg)
        val existingSchedules = perAppSchedules.filter { it.packageName == pkg }
        val strictBlocked = viewModel.isStrictLockedForEditing(pkg)

        AppRuleEditorSheet(
            packageName = pkg,
            appLabel = appLabel,
            existingRule = existingRule,
            existingSchedules = existingSchedules,
            defaults = settings,
            strictLocked = strictBlocked,
            onDismiss = { editingAppPackage = null },
            onSave = { updatedRule, updatedSchedules ->
                viewModel.saveAppRule(updatedRule, updatedSchedules)
                editingAppPackage = null
            },
            onDelete = {
                viewModel.deleteAppRule(pkg)
                editingAppPackage = null
            }
        )
    }
}
