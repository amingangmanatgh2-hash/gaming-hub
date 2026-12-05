package com.amin.robloxbooster.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.amin.robloxbooster.MainViewModel
import com.amin.robloxbooster.R
import com.amin.robloxbooster.ui.screens.DashboardScreen
import com.amin.robloxbooster.ui.screens.FpsScreen
import com.amin.robloxbooster.ui.screens.GraphicsScreen
import com.amin.robloxbooster.ui.screens.LauncherScreen
import com.amin.robloxbooster.ui.screens.MoreScreen
import com.amin.robloxbooster.ui.screens.NetworkScreen
import com.amin.robloxbooster.ui.screens.PerformanceScreen
import com.amin.robloxbooster.ui.screens.SecurityScreen
import com.amin.robloxbooster.ui.screens.SettingsScreen
import kotlinx.coroutines.Job

enum class Tab(val titleRes: Int) {
    HOME(R.string.tab_dashboard),
    PERF(R.string.tab_performance),
    FPS(R.string.tab_fps),
    NET(R.string.tab_network),
    MORE(R.string.tab_more)
}

enum class MoreSub(val titleRes: Int) {
    GRAPHICS(R.string.more_graphics),
    LAUNCHER(R.string.more_launcher),
    SETTINGS(R.string.set_title),
    SECURITY(R.string.more_security)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoosterRoot(viewModel: MainViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME.name) }
    var sub by rememberSaveable { mutableStateOf("") }
    val currentTab = remember(tab) { Tab.valueOf(tab) }
    val currentSub = remember(sub) { MoreSub.values().find { it.name == sub } }

    // FPS meter lives only while the FPS tab is visible.
    LaunchedEffect(currentTab) {
        if (currentTab == Tab.FPS) viewModel.fpsMeter.start()
        else viewModel.fpsMeter.stop()
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.fpsMeter.stop() }
    }

    // Light auto-ping keeps dashboard/network stats fresh while those tabs are open.
    val autoPingJob = remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(currentTab) {
        autoPingJob.value?.cancel()
        autoPingJob.value = when (currentTab) {
            Tab.HOME, Tab.NET -> viewModel.startAutoPing()
            else -> null
        }
    }
    DisposableEffect(Unit) {
        onDispose { autoPingJob.value?.cancel() }
    }

    val title = when {
        currentSub != null -> stringResource(currentSub.titleRes)
        else -> stringResource(currentTab.titleRes)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    if (currentSub != null) {
                        IconButton(onClick = { sub = "" }) {
                            Icon(
                                Icons.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back)
                            )
                        }
                    }
                },
                actions = {
                    if (currentSub != MoreSub.SETTINGS) {
                        IconButton(onClick = {
                            tab = Tab.MORE.name
                            sub = MoreSub.SETTINGS.name
                        }) {
                            Icon(
                                Icons.Filled.Settings,
                                contentDescription = stringResource(R.string.action_settings)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    navigationIconContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.primary
                )
            )
        },
        bottomBar = {
            if (currentSub == null) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    navItem(currentTab, Tab.HOME, Icons.Filled.Home) { tab = it.name; sub = "" }
                    navItem(currentTab, Tab.PERF, Icons.Filled.Memory) { tab = it.name; sub = "" }
                    navItem(currentTab, Tab.FPS, Icons.Filled.Speed) { tab = it.name; sub = "" }
                    navItem(currentTab, Tab.NET, Icons.Filled.Wifi) { tab = it.name; sub = "" }
                    navItem(currentTab, Tab.MORE, Icons.Filled.MoreHoriz) { tab = it.name; sub = "" }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        val mod = Modifier.padding(padding)
        when {
            currentSub != null -> when (currentSub) {
                MoreSub.GRAPHICS -> GraphicsScreen(viewModel, mod)
                MoreSub.LAUNCHER -> LauncherScreen(viewModel, mod)
                MoreSub.SETTINGS -> SettingsScreen(viewModel, mod)
                MoreSub.SECURITY -> SecurityScreen(mod)
            }
            else -> when (currentTab) {
                Tab.HOME -> DashboardScreen(
                    viewModel,
                    mod,
                    onOpenFps = { tab = Tab.FPS.name; sub = "" }
                )
                Tab.PERF -> PerformanceScreen(viewModel, mod)
                Tab.FPS -> FpsScreen(viewModel, mod)
                Tab.NET -> NetworkScreen(viewModel, mod)
                Tab.MORE -> MoreScreen(modifier = mod, onOpen = { sub = it.name })
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.navItem(
    current: Tab,
    tab: Tab,
    icon: ImageVector,
    onSelect: (Tab) -> Unit
) {
    NavigationBarItem(
        selected = current == tab,
        onClick = { onSelect(tab) },
        icon = { Icon(icon, contentDescription = null) },
        label = {
            Text(
                stringResource(tab.titleRes),
                style = MaterialTheme.typography.labelSmall
            )
        },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}
