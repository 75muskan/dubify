package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.core.configureAppCheck
import com.example.core.stringsFor
import com.example.ui.DubifyViewModel
import com.example.ui.UiEvent
import com.example.ui.components.DubifyTopBar
import com.example.ui.screens.AppLanguageScreen
import com.example.ui.screens.HomeTranslateScreen
import com.example.ui.screens.LibraryDownloadsScreen
import com.example.ui.screens.PlayerScreen
import com.example.ui.theme.DubifyAiTheme

const val ROUTE_HOME = "home"
const val ROUTE_DOWNLOADS = "downloads"
const val ROUTE_LANGUAGE = "language"
const val ROUTE_PLAYER = "player/{itemId}"

private data class NavTabItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val badgeCount: Int = 0
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            DubifyAiTheme {
                DubifyAppRoot()
            }
        }
    }
}

@Composable
fun DubifyAppRoot(viewModel: DubifyViewModel = viewModel()) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val uiLanguage by viewModel.uiLanguage.collectAsStateWithLifecycle()
    val targetLanguage by viewModel.targetLanguage.collectAsStateWithLifecycle()
    val outputMode by viewModel.outputMode.collectAsStateWithLifecycle()
    val libraryItems by viewModel.libraryItems.collectAsStateWithLifecycle()
    val selectedInput by viewModel.selectedInput.collectAsStateWithLifecycle()
    val urlInput by viewModel.urlInput.collectAsStateWithLifecycle()
    val translationState by viewModel.translationState.collectAsStateWithLifecycle()
    val activePlayerItem by viewModel.activePlayerItem.collectAsStateWithLifecycle()

    val strings = remember(uiLanguage) { stringsFor(uiLanguage) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.OpenPlayer -> {
                    navController.navigate("player/${event.itemId}") {
                        launchSingleTop = true
                    }
                }
                is UiEvent.ShowMessage -> {
                    snackbarHostState.showSnackbar(event.message)
                }
                is UiEvent.ShareFile -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = event.mimeType
                        putExtra(Intent.EXTRA_STREAM, event.fileUri)
                        putExtra(Intent.EXTRA_SUBJECT, event.title)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, event.title))
                }
            }
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isPlayerRoute = currentRoute?.startsWith("player/") == true

    val navTabs = listOf(
        NavTabItem(
            route = ROUTE_HOME,
            label = strings.navHome,
            selectedIcon = Icons.Rounded.Home,
            unselectedIcon = Icons.Outlined.Home
        ),
        NavTabItem(
            route = ROUTE_DOWNLOADS,
            label = strings.navDownloads,
            selectedIcon = Icons.Rounded.DownloadForOffline,
            unselectedIcon = Icons.Outlined.DownloadForOffline,
            badgeCount = libraryItems.size
        ),
        NavTabItem(
            route = ROUTE_LANGUAGE,
            label = strings.navLanguage,
            selectedIcon = Icons.Rounded.Translate,
            unselectedIcon = Icons.Outlined.Translate
        )
    )

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                DubifyTopBar(
                    uiLanguage = uiLanguage,
                    onSelectUiLanguage = viewModel::setUiLanguage
                )
            },
            bottomBar = {
                if (!useNavRail && !isPlayerRoute) {
                    NavigationBar {
                        navTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (tab.badgeCount > 0) {
                                                Badge { Text(tab.badgeCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    }
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_tab_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail && !isPlayerRoute) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        Spacer(Modifier.weight(0.1f))
                        navTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (tab.badgeCount > 0) {
                                                Badge { Text(tab.badgeCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label
                                        )
                                    }
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_rail_${tab.route}")
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_HOME,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            composable(ROUTE_HOME) {
                                HomeTranslateScreen(
                                    strings = strings,
                                    selectedInput = selectedInput,
                                    urlInput = urlInput,
                                    targetLanguage = targetLanguage,
                                    outputMode = outputMode,
                                    translationState = translationState,
                                    onPickVideoUri = viewModel::selectLocalVideo,
                                    onSelectSampleVideo = viewModel::selectSampleVideo,
                                    onUrlChange = viewModel::updateUrlInput,
                                    onApplyUrl = viewModel::applyWebUrl,
                                    onClearSelection = viewModel::clearSelection,
                                    onSelectTargetLanguage = viewModel::setTargetLanguage,
                                    onSelectOutputMode = viewModel::setOutputMode,
                                    onTranslateNow = viewModel::startTranslation,
                                    onDismissError = viewModel::dismissError
                                )
                            }

                            composable(ROUTE_DOWNLOADS) {
                                LibraryDownloadsScreen(
                                    strings = strings,
                                    items = libraryItems,
                                    onOpenItem = { item ->
                                        viewModel.openPlayer(item.id)
                                        navController.navigate("player/${item.id}") {
                                            launchSingleTop = true
                                        }
                                    },
                                    onDownloadItem = viewModel::downloadPackage,
                                    onDeleteItem = { item -> viewModel.deleteLibraryItem(item.id) },
                                    onGoToTranslate = { navigateToTab(ROUTE_HOME) }
                                )
                            }

                            composable(ROUTE_LANGUAGE) {
                                AppLanguageScreen(
                                    strings = strings,
                                    currentLanguage = uiLanguage,
                                    onSelectLanguage = viewModel::setUiLanguage
                                )
                            }

                            composable(
                                route = ROUTE_PLAYER,
                                arguments = listOf(navArgument("itemId") { type = NavType.StringType })
                            ) { backEntry ->
                                val itemId = backEntry.arguments?.getString("itemId")
                                LaunchedEffect(itemId) {
                                    if (!itemId.isNullOrBlank()) {
                                        viewModel.openPlayer(itemId)
                                    }
                                }
                                val item = activePlayerItem ?: libraryItems.firstOrNull { it.id == itemId }
                                if (item != null) {
                                    PlayerScreen(
                                        item = item,
                                        strings = strings,
                                        onBack = { navController.popBackStack() },
                                        onUpdatePosition = viewModel::updatePlaybackPosition,
                                        onAddBookmark = viewModel::addBookmark,
                                        onRemoveBookmark = viewModel::removeBookmark,
                                        onDownloadPackage = viewModel::downloadPackage,
                                        onShareSrt = viewModel::shareSrtFile
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
