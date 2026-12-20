package cn.nabr.chatwithchat.presentation.ui.main

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import cn.nabr.chatwithchat.data.database.dao.ChatRoomV2Dao
import cn.nabr.chatwithchat.data.tool.ToolRegistry
import cn.nabr.chatwithchat.presentation.common.LocalDynamicTheme
import cn.nabr.chatwithchat.presentation.common.LocalNotificationPermissionRequester
import cn.nabr.chatwithchat.presentation.common.LocalThemeMode
import cn.nabr.chatwithchat.presentation.common.LocalToolPermissionRequester
import cn.nabr.chatwithchat.presentation.common.NotificationPermissionRequester
import cn.nabr.chatwithchat.presentation.common.Route
import cn.nabr.chatwithchat.presentation.common.SetupNavGraph
import cn.nabr.chatwithchat.presentation.common.ThemeSettingProvider
import cn.nabr.chatwithchat.presentation.common.ToolPermissionRequester
import cn.nabr.chatwithchat.presentation.common.navigateToChatRoom
import cn.nabr.chatwithchat.presentation.common.settingsMaterialColors
import cn.nabr.chatwithchat.presentation.theme.ChatWithChatTheme
import cn.nabr.chatwithchat.presentation.ui.chat.ChatTurnCoordinator
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var toolRegistry: ToolRegistry

    @Inject
    lateinit var chatTurnCoordinator: ChatTurnCoordinator

    @Inject
    lateinit var chatRooms: ChatRoomV2Dao

    private val mainViewModel: MainViewModel by viewModels()
    private lateinit var toolPermissionLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var notificationPermissionLauncher: ActivityResultLauncher<String>
    private val navigationRequests = createNavigationRequestChannel()
    private var pendingToolPermissionRequest: PendingToolPermissionRequest? = null
    private var notificationPermissionInFlight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        intent.startRoute()?.let(::enqueueNavigationRequest)
        installSplashScreen().apply {
            setKeepOnScreenCondition {
                mainViewModel.launchState.value is MainLaunchState.Loading
            }
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        configureHyperOsNavigationBar()
        toolPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) {
            completePendingToolPermissionRequest()
        }
        notificationPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) {
            notificationPermissionInFlight = false
            // Denial leaves generation and maintenance work unaffected.
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                chatTurnCoordinator.generationState.collect { state ->
                    if (state.activeCount > 0 && !getPreferences(MODE_PRIVATE).getBoolean(NOTIFICATIONS_REQUESTED, false)) {
                        requestPostNotificationsPermission()
                    }
                }
            }
        }

        // Prevent keyboard from pushing the entire view up - composable handles insets via imePadding()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        setContent {
            val launchState by mainViewModel.launchState.collectAsStateWithLifecycle()

            ThemeSettingProvider {
                CompositionLocalProvider(
                    LocalNotificationPermissionRequester provides NotificationPermissionRequester(
                        ::requestPostNotificationsPermission
                    ),
                    LocalToolPermissionRequester provides ToolPermissionRequester(::requestToolRuntimePermissions)
                ) {
                    ChatWithChatTheme(
                        dynamicTheme = LocalDynamicTheme.current,
                        themeMode = LocalThemeMode.current
                    ) {
                        when (val state = launchState) {
                            MainLaunchState.Loading -> {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(settingsMaterialColors().canvas)
                                )
                            }

                            is MainLaunchState.AccountIntro -> FirstAccountScreen(mainViewModel::finishAccountIntro)

                            is MainLaunchState.Resolved -> {
                                AccountConnectionOffer()
                                key(launchNavigationStateKey(state.destination)) {
                                    val navController = rememberNavController()
                                    SetupNavGraph(
                                        navController = navController,
                                        startDestination = state.destination
                                    )
                                    navController.navigateFromNotificationIntents()
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Reapply after returning from system settings, where navigation mode can change.
        configureHyperOsNavigationBar()
    }

    @Suppress("DEPRECATION")
    private fun configureHyperOsNavigationBar() {
        val isXiaomiDevice = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true) ||
            Build.BRAND.equals("Redmi", ignoreCase = true) ||
            Build.BRAND.equals("POCO", ignoreCase = true)
        if (!isXiaomiDevice) return

        val navigationMode = runCatching {
            Settings.Global.getInt(contentResolver, "force_fsg_nav_bar", -1)
        }.getOrNull() ?: return
        // Custom ROMs without Xiaomi's navigation setting keep standard edge-to-edge behavior.
        if (navigationMode < 0) return

        val isGestureNavigation = navigationMode != 0
        // HyperOS requires this legacy flag for a transparent gesture bar:
        // https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2043
        if (isGestureNavigation) {
            window.addFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
        }
        window.isNavigationBarContrastEnforced = !isGestureNavigation
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.startRoute()?.let(::enqueueNavigationRequest)
    }

    private fun requestToolRuntimePermissions(toolName: String, onResult: (Boolean) -> Unit) {
        if (pendingToolPermissionRequest != null) {
            onResult(false)
            return
        }
        val requirements = toolRegistry.permissionRequirementsFor(toolName)
        if (requirements.isEmpty() || areToolPermissionsGranted(toolName)) {
            onResult(true)
            return
        }

        val missingPermissions = requirements
            .flatMap { requirement -> requirement.requestedPermissions() }
            .distinct()
            .filterNot(::isToolPermissionGranted)
        if (missingPermissions.isNotEmpty()) {
            pendingToolPermissionRequest = PendingToolPermissionRequest(toolName, onResult)
            toolPermissionLauncher.launch(missingPermissions.toTypedArray())
        } else {
            onResult(areToolPermissionsGranted(toolName))
        }
    }

    private fun areToolPermissionsGranted(toolName: String): Boolean =
        toolRegistry.permissionRequirementsFor(toolName).all { requirement ->
            requirement.isSatisfied { permission ->
                isToolPermissionGranted(permission)
            }
        }

    private fun isToolPermissionGranted(permission: String): Boolean = when (permission) {
        Manifest.permission.POST_NOTIFICATIONS ->
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        else -> ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun completePendingToolPermissionRequest() {
        val pendingRequest = pendingToolPermissionRequest
        pendingToolPermissionRequest = null
        pendingRequest?.onResult?.invoke(areToolPermissionsGranted(pendingRequest.toolName))
    }

    private fun requestPostNotificationsPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        if (notificationPermissionInFlight) return
        getPreferences(MODE_PRIVATE).edit().putBoolean(NOTIFICATIONS_REQUESTED, true).apply()
        notificationPermissionInFlight = true
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Composable
    private fun NavHostController.navigateFromNotificationIntents() {
        LaunchedEffect(this) {
            navigationRequests.receiveAsFlow().collect { route -> navigateToStartRoute(route) }
        }
    }

    private fun enqueueNavigationRequest(route: String) {
        navigationRequests.trySend(route).getOrThrow()
    }

    private suspend fun NavHostController.navigateToStartRoute(route: String) {
        val chatId = notificationChatId(route)
        if (chatId != null) {
            chatRooms.getHistoryByIds(listOf(chatId)).singleOrNull()?.let { navigateToChatRoom(it.id, it.enabledPlatform) }
            return
        }
        if (route != Route.MEMORY) return
        navigate(Route.MEMORY) {
            launchSingleTop = true
        }
    }

    private fun Intent?.startRoute(): String? =
        this?.getStringExtra(EXTRA_START_ROUTE)?.takeIf { route -> route == Route.MEMORY || notificationChatId(route) != null }

    private fun notificationChatId(route: String): Int? =
        route.takeIf { it.startsWith("chat_room/") }?.substringAfter('/')?.toIntOrNull()?.takeIf { it > 0 }

    companion object {
        const val EXTRA_START_ROUTE = "cn.nabr.chatwithchat.extra.START_ROUTE"
        private const val NOTIFICATIONS_REQUESTED = "generation_notifications_requested"
    }

    private data class PendingToolPermissionRequest(
        val toolName: String,
        val onResult: (Boolean) -> Unit
    )
}

internal fun launchNavigationStateKey(destination: MainLaunchDestination): String =
    "launch-${destination.name}"

internal fun createNavigationRequestChannel(): Channel<String> = Channel(Channel.UNLIMITED)
