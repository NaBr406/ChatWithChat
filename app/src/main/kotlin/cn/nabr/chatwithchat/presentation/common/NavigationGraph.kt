package cn.nabr.chatwithchat.presentation.common

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.navigation.navigation
import cn.nabr.chatwithchat.R
import cn.nabr.chatwithchat.data.textskill.PendingTextSkillSelection
import cn.nabr.chatwithchat.presentation.ui.account.AccountConnectionScreen
import cn.nabr.chatwithchat.presentation.ui.account.AccountDevicesScreen
import cn.nabr.chatwithchat.presentation.ui.account.AccountHomeScreen
import cn.nabr.chatwithchat.presentation.ui.account.AccountMemoryScreen
import cn.nabr.chatwithchat.presentation.ui.account.AccountProfileScreen
import cn.nabr.chatwithchat.presentation.ui.account.AccountSecurityScreen
import cn.nabr.chatwithchat.presentation.ui.account.AccountSyncScreen
import cn.nabr.chatwithchat.presentation.ui.chat.AttachmentPreviewScreen
import cn.nabr.chatwithchat.presentation.ui.chat.ChatScreen
import cn.nabr.chatwithchat.presentation.ui.chat.ChatShellScreen
import cn.nabr.chatwithchat.presentation.ui.chat.ChatViewModel
import cn.nabr.chatwithchat.presentation.ui.chat.EmptyChatScreen
import cn.nabr.chatwithchat.presentation.ui.chat.encodePendingTextSkillSelections
import cn.nabr.chatwithchat.presentation.ui.debug.DeveloperDebugScreen
import cn.nabr.chatwithchat.presentation.ui.debug.PromptTraceScreen
import cn.nabr.chatwithchat.presentation.ui.debug.VisualAssetDebugScreen
import cn.nabr.chatwithchat.presentation.ui.home.HomeViewModel
import cn.nabr.chatwithchat.presentation.ui.main.MainLaunchDestination
import cn.nabr.chatwithchat.presentation.ui.migrate.MigrateScreen
import cn.nabr.chatwithchat.presentation.ui.setting.AboutScreen
import cn.nabr.chatwithchat.presentation.ui.setting.AddMcpServerScreen
import cn.nabr.chatwithchat.presentation.ui.setting.AddPlatformScreen
import cn.nabr.chatwithchat.presentation.ui.setting.EditStickerScreen
import cn.nabr.chatwithchat.presentation.ui.setting.LicenseScreen
import cn.nabr.chatwithchat.presentation.ui.setting.McpServersScreen
import cn.nabr.chatwithchat.presentation.ui.setting.McpServersViewModel
import cn.nabr.chatwithchat.presentation.ui.setting.ModelManagementScreen
import cn.nabr.chatwithchat.presentation.ui.setting.PlatformSettingScreen
import cn.nabr.chatwithchat.presentation.ui.setting.SCHEDULED_TASK_SCOPE_CLOUD
import cn.nabr.chatwithchat.presentation.ui.setting.SCHEDULED_TASK_SCOPE_LOCAL
import cn.nabr.chatwithchat.presentation.ui.setting.ScheduledTaskDetailScreen
import cn.nabr.chatwithchat.presentation.ui.setting.ScheduledTaskEditorScreen
import cn.nabr.chatwithchat.presentation.ui.setting.ScheduledTasksScreen
import cn.nabr.chatwithchat.presentation.ui.setting.SettingScreen
import cn.nabr.chatwithchat.presentation.ui.setting.SettingViewModelV2
import cn.nabr.chatwithchat.presentation.ui.setting.SkillsScreen
import cn.nabr.chatwithchat.presentation.ui.setting.StickerLibraryScreen
import cn.nabr.chatwithchat.presentation.ui.setting.StickerLibraryViewModel
import cn.nabr.chatwithchat.presentation.ui.setting.ToolSettingsScreen
import cn.nabr.chatwithchat.presentation.ui.setting.UsageStatisticsScreen
import cn.nabr.chatwithchat.presentation.ui.setup.SetupCompleteScreen
import cn.nabr.chatwithchat.presentation.ui.setup.SetupPlatformListScreen
import cn.nabr.chatwithchat.presentation.ui.setup.SetupPlatformTypeScreen
import cn.nabr.chatwithchat.presentation.ui.setup.SetupPlatformWizardScreen
import cn.nabr.chatwithchat.presentation.ui.setup.SetupViewModelV2

@Composable
fun SetupNavGraph(
    navController: NavHostController,
    startDestination: MainLaunchDestination
) {
    val attachmentPreviewLauncher = remember(navController) {
        AttachmentPreviewLauncher { filePath -> navController.navigateToAttachmentPreview(filePath) }
    }
    CompositionLocalProvider(LocalAttachmentPreviewLauncher provides attachmentPreviewLauncher) {
        NavHost(
            modifier = Modifier
                .fillMaxSize()
                .background(settingsMaterialColors().canvas),
            navController = navController,
            startDestination = startDestination.route,
            enterTransition = NavEnterTransition,
            exitTransition = NavExitTransition,
            popEnterTransition = NavPopEnterTransition,
            popExitTransition = NavPopExitTransition
        ) {
            homeScreenNavigation(navController)
            migrationScreenNavigation(navController)
            setupNavigation(navController)
            settingNavigation(navController)
            chatScreenNavigation(navController)
            attachmentPreviewNavigation(navController)
        }
    }
}

private val MainLaunchDestination.route: String
    get() = when (this) {
        MainLaunchDestination.Setup -> Route.SETUP_ROUTE
        MainLaunchDestination.Home -> Route.CHAT_LIST
        MainLaunchDestination.Migrate -> Route.MIGRATE_V2
    }

fun NavGraphBuilder.migrationScreenNavigation(navController: NavHostController) {
    composable(Route.MIGRATE_V2) {
        MigrateScreen {
            navController.navigate(Route.CHAT_LIST) {
                popUpTo(Route.MIGRATE_V2) { inclusive = true }
            }
        }
    }
}

fun NavGraphBuilder.setupNavigation(
    navController: NavHostController
) {
    navigation(startDestination = Route.SETUP_PLATFORM_LIST, route = Route.SETUP_ROUTE) {
        composable(route = Route.SETUP_PLATFORM_LIST) {
            val parentEntry = remember(it) {
                navController.getBackStackEntry(Route.SETUP_ROUTE)
            }
            val setupViewModel: SetupViewModelV2 = hiltViewModel(parentEntry)
            val openHome: () -> Unit = {
                navController.navigate(Route.CHAT_LIST) {
                    popUpTo(Route.SETUP_ROUTE) { inclusive = true }
                    launchSingleTop = true
                }
            }
            SetupPlatformListScreen(
                setupViewModel = setupViewModel,
                onAddPlatform = { navController.navigate(Route.SETUP_PLATFORM_TYPE) },
                onComplete = { navController.navigate(Route.SETUP_COMPLETE) },
                onBrowseWithoutProvider = openHome,
                onUseCloudAccount = {
                    openHome()
                    navController.navigate(Route.ACCOUNT)
                }
            )
        }
        composable(route = Route.SETUP_PLATFORM_TYPE) {
            val parentEntry = remember(it) {
                navController.getBackStackEntry(Route.SETUP_ROUTE)
            }
            val setupViewModel: SetupViewModelV2 = hiltViewModel(parentEntry)
            SetupPlatformTypeScreen(
                setupViewModel = setupViewModel,
                onPlatformTypeSelected = { navController.navigate(Route.SETUP_PLATFORM_WIZARD) },
                onBackAction = { navController.navigateUp() }
            )
        }
        composable(route = Route.SETUP_PLATFORM_WIZARD) {
            val parentEntry = remember(it) {
                navController.getBackStackEntry(Route.SETUP_ROUTE)
            }
            val setupViewModel: SetupViewModelV2 = hiltViewModel(parentEntry)
            SetupPlatformWizardScreen(
                setupViewModel = setupViewModel,
                onComplete = {
                    navController.navigate(Route.CHAT_LIST) {
                        popUpTo(Route.SETUP_ROUTE) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onBackAction = { navController.navigateUp() }
            )
        }
        composable(route = Route.SETUP_COMPLETE) {
            SetupCompleteScreen(
                onNavigate = { route ->
                    navController.navigate(route) {
                        popUpTo(Route.SETUP_ROUTE) { inclusive = true }
                    }
                },
                onBackAction = { navController.navigateUp() }
            )
        }
    }
}

fun NavGraphBuilder.homeScreenNavigation(navController: NavHostController) {
    composable(Route.CHAT_LIST) {
        ChatShellScreen(
            settingOnClick = { navController.navigate(Route.SETTING_ROUTE) { launchSingleTop = true } },
            onAboutClick = { navController.navigate(Route.ABOUT_PAGE) { launchSingleTop = true } },
            onCloudChat = { navController.navigateToChatRoom(0, emptyList(), cloudRoom = true) },
            onNewConversation = {},
            onExistingChatClick = { chatRoom ->
                navController.navigateToChatRoom(chatRoom.id, chatRoom.enabledPlatform)
            },
            navigateToNewChat = { enabledPlatforms, initialQuestion, initialModel, initialAttachmentPaths, initialRequestId, initialTextSkills ->
                navController.navigateToChatRoom(
                    chatRoomId = 0,
                    enabledPlatforms = enabledPlatforms,
                    initialQuestion = initialQuestion,
                    initialModel = initialModel,
                    initialAttachmentPaths = initialAttachmentPaths,
                    initialRequestId = initialRequestId,
                    initialTextSkills = initialTextSkills
                )
            }
        ) { openDrawer, homeViewModel, startNewChat ->
            EmptyChatScreen(
                homeViewModel = homeViewModel,
                onOpenDrawer = openDrawer,
                onStartChat = { prompt, attachmentPaths, textSkills ->
                    startNewChat(prompt, attachmentPaths, textSkills, true)
                },
                onAddProvider = { navController.navigate(Route.ADD_PLATFORM) },
                onCloudChat = { navController.navigateToChatRoom(0, emptyList(), cloudRoom = true) },
                onAccount = { navController.navigate(Route.ACCOUNT) },
                onManageModels = { navController.navigate(Route.MODEL_MANAGEMENT) },
                onOpenRecommendationCreate = { recId ->
                    navController.navigateToScheduledTaskEditor(
                        SCHEDULED_TASK_SCOPE_CLOUD,
                        taskId = null,
                        recommendationId = recId
                    )
                }
            )
        }
    }
}

internal fun NavHostController.navigateToChatRoom(
    chatRoomId: Int,
    enabledPlatforms: List<String>,
    initialQuestion: String? = null,
    initialModel: String? = null,
    initialAttachmentPaths: List<String> = emptyList(),
    initialRequestId: Int = 0,
    initialTextSkills: List<PendingTextSkillSelection> = emptyList(),
    cloudRoom: Boolean = false
) {
    val enabledPlatformString = enabledPlatforms.joinToString(",")
    val encodedInitialQuestion = Uri.encode(initialQuestion.orEmpty())
    val encodedInitialModel = Uri.encode(initialModel.orEmpty())
    val encodedInitialAttachments = Uri.encode(initialAttachmentPaths.joinToString("\n"))
    val encodedInitialTextSkills = Uri.encode(encodePendingTextSkillSelections(initialTextSkills))
    navigate(
        Route.CHAT_ROOM
            .replace("{cloudRoom}", cloudRoom.toString())
            .replace(oldValue = "{chatRoomId}", newValue = "$chatRoomId")
            .replace(oldValue = "{enabledPlatforms}", newValue = enabledPlatformString)
            .replace(oldValue = "{initialQuestion}", newValue = encodedInitialQuestion)
            .replace(oldValue = "{initialModel}", newValue = encodedInitialModel)
            .replace(oldValue = "{initialAttachments}", newValue = encodedInitialAttachments)
            .replace(oldValue = "{initialRequestId}", newValue = "$initialRequestId")
            .replace(oldValue = "{initialTextSkills}", newValue = encodedInitialTextSkills)
    ) {
        // 会话之间是平级的。抽屉在首页和会话页里都开得出来，每次点选又都带着不同的参数，不加约束的话
        // 连开 N 个会话就在返回栈上堆 N 层，返回键得把逛过的历史会话一路倒退完才出得去应用。
        //
        // 弹到 CHAT_LIST 但不含它自身，栈里于是恒为「首页 + 当前会话」两层：从会话里返回总是回到首页，
        // 再返回才退出。不用 popUpTo(CHAT_ROOM) { inclusive = true } 是因为那条要靠带占位符的路由模板
        // 去匹配，而首页这个锚点没有参数，怎么进来的都对得上。
        //
        // 代价：切会话会连着上一个会话的 ViewModel 一起销毁，它那边没跑完的流式回复就断在半路。这跟在
        // 会话里按返回键的行为是一致的（也断），必须留住的副作用——记忆归档、标题生成——本来就跑在
        // applicationScope 上，不受这里影响。
        popUpTo(Route.CHAT_LIST)
    }
}

private fun NavHostController.navigateToAttachmentPreview(filePath: String) {
    // 路径带 `/`，只能进 query 参数；读取端跟本文件其他参数一样再 Uri.decode 一次。
    navigate(Route.ATTACHMENT_PREVIEW.replace(oldValue = "{path}", newValue = Uri.encode(filePath))) {
        launchSingleTop = true
    }
}

private fun NavHostController.navigateToScheduledTaskDetail(scopeType: String, taskId: String) {
    navigate(
        Route.SCHEDULED_TASK_DETAIL
            .replace("{scope}", scopeType)
            .replace("{taskId}", Uri.encode(taskId))
    ) {
        launchSingleTop = true
    }
}

private fun NavHostController.navigateToScheduledTaskEditor(
    scopeType: String,
    taskId: String?,
    recommendationId: String? = null
) {
    navigate(
        Route.SCHEDULED_TASK_EDITOR
            .replace("{scope}", scopeType)
            .replace("{taskId}", Uri.encode(taskId.orEmpty()))
            .replace("{recommendationId}", Uri.encode(recommendationId.orEmpty()))
    ) {
        launchSingleTop = true
    }
}

fun NavGraphBuilder.attachmentPreviewNavigation(navController: NavHostController) {
    composable(
        Route.ATTACHMENT_PREVIEW,
        arguments = listOf(navArgument("path") { defaultValue = "" })
    ) { entry ->
        AttachmentPreviewScreen(
            filePath = Uri.decode(entry.arguments?.getString("path").orEmpty()),
            onNavigationClick = { navController.navigateUp() }
        )
    }
}

fun NavGraphBuilder.chatScreenNavigation(navController: NavHostController) {
    composable(
        Route.CHAT_ROOM,
        arguments = listOf(
            navArgument("cloudRoom") { type = NavType.BoolType; defaultValue = false },
            navArgument("chatRoomId") { type = NavType.IntType },
            navArgument("enabledPlatforms") { defaultValue = "" },
            navArgument("initialQuestion") { defaultValue = "" },
            navArgument("initialModel") { defaultValue = "" },
            navArgument("initialAttachments") { defaultValue = "" },
            navArgument("initialRequestId") {
                type = NavType.IntType
                defaultValue = 0
            },
            navArgument("initialTextSkills") { defaultValue = "" }
        )
    ) {
        // 和 ChatScreen 默认参数取到的是同一个实例——两边的 hiltViewModel() 都落在这个 NavBackStackEntry
        // 上。提到这里是为了在下面比对当前会话 id，顺手显式传下去，免得看着像各建了一个。
        val chatViewModel: ChatViewModel = hiltViewModel()
        ChatShellScreen(
            settingOnClick = { navController.navigate(Route.SETTING_ROUTE) { launchSingleTop = true } },
            onAboutClick = { navController.navigate(Route.ABOUT_PAGE) { launchSingleTop = true } },
            onCloudChat = { navController.navigateToChatRoom(0, emptyList(), cloudRoom = true) },
            onNewConversation = { navController.popBackStack(Route.CHAT_LIST, false) },
            onExistingChatClick = { chatRoom ->
                // 点到的就是正在看的这个会话时什么都不做，抽屉那边已经在关了。否则会走一遍 popUpTo：当前
                // entry 连 ViewModel 一起销毁，再推一个参数完全相同的新 entry，消息重新查一遍、滚动位置
                // 归零，用户看到的是原地闪一下。
                //
                // 比的是 ViewModel 里的实时 id 而不是路由参数：从空白页新建的会话路由参数恒为 0，落库拿到
                // 真 id 之后只有 _chatRoom 跟得上，拿 0 去比会漏掉「刚建完就在抽屉里点它」这一档。
                if (chatRoom.id != chatViewModel.chatRoom.value.id) {
                    navController.navigateToChatRoom(chatRoom.id, chatRoom.enabledPlatform)
                }
            },
            navigateToNewChat = { enabledPlatforms, initialQuestion, initialModel, initialAttachmentPaths, initialRequestId, initialTextSkills ->
                navController.navigateToChatRoom(
                    chatRoomId = 0,
                    enabledPlatforms = enabledPlatforms,
                    initialQuestion = initialQuestion,
                    initialModel = initialModel,
                    initialAttachmentPaths = initialAttachmentPaths,
                    initialRequestId = initialRequestId,
                    initialTextSkills = initialTextSkills
                )
            }
        ) { openDrawer, _, _ ->
            val homeEntry = remember(it) { navController.getBackStackEntry(Route.CHAT_LIST) }
            val home: HomeViewModel = hiltViewModel(homeEntry)
            ChatScreen(
                chatViewModel = chatViewModel,
                onAccount = { navController.navigate(Route.ACCOUNT) },
                onNewConversation = { option ->
                    chatViewModel.cloudConversation.leaveConversation()
                    if (!option.isCloud) home.updateLastSelectedModel(option.platformUid, option.model)
                    navController.popBackStack(Route.CHAT_LIST, false)
                },
                onEditScheduledTask = { taskId ->
                    navController.navigateToScheduledTaskEditor(SCHEDULED_TASK_SCOPE_LOCAL, taskId)
                },
                onBackAction = openDrawer,
                navigationIcon = Icons.Rounded.Menu,
                navigationIconContentDescription = stringResource(R.string.open_chat_history)
            )
        }
    }
}

fun NavGraphBuilder.settingNavigation(navController: NavHostController) {
    composable(Route.ACCOUNT) {
        AccountHomeScreen(
            onBack = { navController.navigateUp() },
            onSignedIn = { navController.popBackStack(Route.CHAT_LIST, false) },
            onOpenProfile = { navController.navigate(Route.ACCOUNT_PROFILE) { launchSingleTop = true } },
            onOpenDevices = { navController.navigate(Route.ACCOUNT_DEVICES) { launchSingleTop = true } },
            onOpenSecurity = { navController.navigate(Route.ACCOUNT_SECURITY) { launchSingleTop = true } },
            onOpenSync = { navController.navigate(Route.ACCOUNT_SYNC) { launchSingleTop = true } },
            onOpenMemory = { navController.navigate(Route.ACCOUNT_MEMORY) { launchSingleTop = true } },
            onOpenConnection = { navController.navigate(Route.ACCOUNT_CONNECTION) { launchSingleTop = true } }
        )
    }
    composable(Route.ACCOUNT_PROFILE) {
        AccountProfileScreen(onBack = { navController.navigateUp() })
    }
    composable(Route.ACCOUNT_DEVICES) {
        AccountDevicesScreen(onBack = { navController.navigateUp() })
    }
    composable(Route.ACCOUNT_SECURITY) {
        AccountSecurityScreen(
            onBack = { navController.navigateUp() },
            onOpenDevices = { navController.navigate(Route.ACCOUNT_DEVICES) { launchSingleTop = true } }
        )
    }
    composable(Route.ACCOUNT_SYNC) {
        AccountSyncScreen(onBack = { navController.navigateUp() })
    }
    composable(Route.ACCOUNT_MEMORY) {
        AccountMemoryScreen(onBack = { navController.navigateUp() })
    }
    composable(Route.ACCOUNT_CONNECTION) {
        AccountConnectionScreen(onBack = { navController.navigateUp() })
    }
    navigation(startDestination = Route.SETTINGS, route = Route.SETTING_ROUTE) {
        composable(Route.SETTINGS) {
            val parentEntry = remember(it) {
                navController.getBackStackEntry(Route.SETTING_ROUTE)
            }
            val settingViewModel: SettingViewModelV2 = hiltViewModel(parentEntry)
            SettingScreen(
                settingViewModel = settingViewModel,
                onAccount = { navController.navigate(Route.ACCOUNT) },
                onNavigationClick = { navController.navigateUp() },
                onNavigateToAddPlatform = { navController.navigate(Route.ADD_PLATFORM) },
                onNavigateToPlatformSetting = { platformUid ->
                    navController.navigate(
                        Route.PLATFORM_SETTINGS.replace("{platformUid}", platformUid)
                    )
                },
                onNavigateToModelManagement = { navController.navigate(Route.MODEL_MANAGEMENT) },
                onNavigateToToolSettings = { navController.navigate(Route.TOOL_SETTINGS) },
                onNavigateToUsageStatistics = { navController.navigate(Route.USAGE_STATISTICS) },
                onNavigateToMemory = { navController.navigate(Route.MEMORY) },
                onNavigateToStickerLibrary = { navController.navigate(Route.STICKER_LIBRARY) },
                onNavigateToSkills = { navController.navigate(Route.SKILLS) },
                onNavigateToScheduledTasks = { navController.navigate(Route.SCHEDULED_TASKS) },
                onNavigateToMcpServers = { navController.navigate(Route.MCP_SERVERS) },
                onNavigateToAboutPage = { navController.navigate(Route.ABOUT_PAGE) }
            )
        }
        composable(Route.TOOL_SETTINGS) {
            val parentEntry = remember(it) {
                navController.getBackStackEntry(Route.SETTING_ROUTE)
            }
            val settingViewModel: SettingViewModelV2 = hiltViewModel(parentEntry)
            ToolSettingsScreen(
                settingViewModel = settingViewModel,
                onNavigationClick = { navController.navigateUp() }
            )
        }
        composable(Route.USAGE_STATISTICS) {
            UsageStatisticsScreen(
                onNavigationClick = { navController.navigateUp() }
            )
        }
        composable(Route.MODEL_MANAGEMENT) {
            val parentEntry = remember(it) {
                navController.getBackStackEntry(Route.SETTING_ROUTE)
            }
            val settingViewModel: SettingViewModelV2 = hiltViewModel(parentEntry)
            ModelManagementScreen(
                settingViewModel = settingViewModel,
                onNavigationClick = { navController.navigateUp() }
            )
        }
        composable(Route.ADD_PLATFORM) {
            val parentEntry = remember(it) {
                navController.getBackStackEntry(Route.SETTING_ROUTE)
            }
            val settingViewModel: SettingViewModelV2 = hiltViewModel(parentEntry)
            AddPlatformScreen(
                settingViewModel = settingViewModel,
                onNavigationClick = { navController.navigateUp() }
            )
        }
        composable(
            Route.PLATFORM_SETTINGS,
            arguments = listOf(navArgument("platformUid") { type = NavType.StringType })
        ) {
            PlatformSettingScreen(
                onNavigationClick = { navController.navigateUp() },
                onNavigateToContextStrategy = { platformUid ->
                    navController.navigate(
                        Route.CONTEXT_STRATEGY_SETTINGS.replace("{platformUid}", platformUid)
                    )
                },
                onNavigateToHeaders = { platformUid ->
                    navController.navigate(
                        Route.PLATFORM_HEADERS.replace("{platformUid}", platformUid)
                    )
                }
            )
        }
        composable(
            Route.PLATFORM_HEADERS,
            arguments = listOf(navArgument("platformUid") { type = NavType.StringType })
        ) {
            RetiredLegacyAiDestination { navController.navigateUp() }
        }
        composable(Route.ABOUT_PAGE) {
            AboutScreen(
                onNavigationClick = { navController.navigateUp() },
                onNavigationToLicense = { navController.navigate(Route.LICENSE) },
                onNavigateToDeveloperDebug = { navController.navigate(Route.DEVELOPER_DEBUG) }
            )
        }
        composable(Route.DEVELOPER_DEBUG) {
            DeveloperDebugScreen(
                onNavigationClick = { navController.navigateUp() },
                onNavigateToPromptTrace = { navController.navigate(Route.PROMPT_TRACE_DEBUG) },
                onNavigateToMemoryMaintenanceFailures = {
                    navController.navigate(Route.MEMORY_MAINTENANCE_FAILURES_DEBUG)
                },
                onNavigateToVisualAssets = { navController.navigate(Route.VISUAL_ASSET_DEBUG) }
            )
        }
        composable(Route.PROMPT_TRACE_DEBUG) {
            PromptTraceScreen(onNavigationClick = { navController.navigateUp() })
        }
        composable(Route.MEMORY_MAINTENANCE_FAILURES_DEBUG) {
            RetiredLegacyAiDestination { navController.navigateUp() }
        }
        composable(Route.VISUAL_ASSET_DEBUG) {
            VisualAssetDebugScreen(onNavigationClick = { navController.navigateUp() })
        }
        composable(Route.MEMORY) {
            RetiredLegacyAiDestination { navController.navigateUp() }
        }
        composable(Route.MEMORY_EXPORT) {
            RetiredLegacyAiDestination { navController.navigateUp() }
        }
        composable(Route.STICKER_LIBRARY) {
            StickerLibraryScreen(
                onNavigationClick = { navController.navigateUp() },
                onEditStickerClick = { stickerId ->
                    navController.navigate(
                        Route.EDIT_STICKER.replace("{stickerId}", Uri.encode(stickerId))
                    )
                }
            )
        }
        composable(
            Route.EDIT_STICKER,
            arguments = listOf(navArgument("stickerId") { type = NavType.StringType })
        ) { backStackEntry ->
            val stickerId = backStackEntry.arguments?.getString("stickerId").orEmpty()
            val parentEntry = remember(backStackEntry) {
                navController.getBackStackEntry(Route.STICKER_LIBRARY)
            }
            val stickerLibraryViewModel: StickerLibraryViewModel = hiltViewModel(parentEntry)
            EditStickerScreen(
                stickerId = stickerId,
                stickerLibraryViewModel = stickerLibraryViewModel,
                onNavigationClick = { navController.navigateUp() }
            )
        }
        composable(Route.SCHEDULED_TASKS) {
            ScheduledTasksScreen(
                onBack = { navController.navigateUp() },
                openNewChat = { navController.navigateToChatRoom(chatRoomId = 0, enabledPlatforms = emptyList()) },
                openChat = { navController.navigateToChatRoom(it, emptyList()) },
                openCloudChat = { navController.navigateToChatRoom(0, emptyList(), cloudRoom = true) },
                onOpenCloudTaskCreate = {
                    navController.navigateToScheduledTaskEditor(SCHEDULED_TASK_SCOPE_CLOUD, null)
                },
                onOpenCloudRecommendationCreate = { recId ->
                    navController.navigateToScheduledTaskEditor(SCHEDULED_TASK_SCOPE_CLOUD, null, recId)
                },
                onOpenCloudTaskDetail = { taskId ->
                    navController.navigateToScheduledTaskDetail(SCHEDULED_TASK_SCOPE_CLOUD, taskId)
                },
                onOpenCloudTaskEditor = { taskId ->
                    navController.navigateToScheduledTaskEditor(SCHEDULED_TASK_SCOPE_CLOUD, taskId)
                },
                onOpenLocalTaskDetail = { taskId ->
                    navController.navigateToScheduledTaskDetail(SCHEDULED_TASK_SCOPE_LOCAL, taskId)
                },
                onOpenLocalTaskEditor = { taskId ->
                    navController.navigateToScheduledTaskEditor(SCHEDULED_TASK_SCOPE_LOCAL, taskId)
                },
                onOpenModelManagement = { navController.navigate(Route.MODEL_MANAGEMENT) }
            )
        }
        composable(
            Route.SCHEDULED_TASK_DETAIL,
            arguments = listOf(
                navArgument("scope") { type = NavType.StringType },
                navArgument("taskId") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val scopeType = backStackEntry.arguments?.getString("scope").orEmpty()
            val taskId = Uri.decode(backStackEntry.arguments?.getString("taskId").orEmpty())
            ScheduledTaskDetailScreen(
                scopeType = scopeType,
                taskId = taskId,
                onBack = { navController.navigateUp() },
                onEditCloudTask = { id ->
                    navController.navigateToScheduledTaskEditor(SCHEDULED_TASK_SCOPE_CLOUD, id)
                },
                onEditLocalTask = { id ->
                    navController.navigateToScheduledTaskEditor(SCHEDULED_TASK_SCOPE_LOCAL, id)
                },
                openChat = { navController.navigateToChatRoom(it, emptyList()) }
            )
        }
        composable(
            Route.SCHEDULED_TASK_EDITOR,
            arguments = listOf(
                navArgument("scope") { type = NavType.StringType },
                navArgument("taskId") {
                    type = NavType.StringType
                    defaultValue = ""
                },
                navArgument("recommendationId") {
                    type = NavType.StringType
                    defaultValue = ""
                }
            )
        ) { backStackEntry ->
            val scopeType = backStackEntry.arguments?.getString("scope").orEmpty()
            val taskId = Uri.decode(backStackEntry.arguments?.getString("taskId").orEmpty())
                .takeIf { it.isNotBlank() }
            val recommendationId = Uri.decode(backStackEntry.arguments?.getString("recommendationId").orEmpty())
                .takeIf { it.isNotBlank() }
            ScheduledTaskEditorScreen(
                scopeType = scopeType,
                taskId = taskId,
                recommendationId = recommendationId,
                onBack = { navController.navigateUp() }
            )
        }
        composable(Route.SKILLS) {
            SkillsScreen(onNavigationClick = { navController.navigateUp() })
        }
        composable(Route.MCP_SERVERS) {
            McpServersScreen(
                onNavigationClick = { navController.navigateUp() },
                onAddServerClick = { hosted ->
                    navController.navigate(
                        Route.ADD_MCP_SERVER.replace("{hosted}", hosted.toString())
                    )
                }
            )
        }
        composable(
            Route.ADD_MCP_SERVER,
            arguments = listOf(
                navArgument("hosted") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            val hosted = backStackEntry.arguments?.getBoolean("hosted") == true
            val parentEntry = remember(backStackEntry) {
                navController.getBackStackEntry(Route.MCP_SERVERS)
            }
            val mcpServersViewModel: McpServersViewModel = hiltViewModel(parentEntry)
            AddMcpServerScreen(
                hosted = hosted,
                viewModel = mcpServersViewModel,
                onNavigationClick = { navController.navigateUp() }
            )
        }
        composable(Route.LICENSE) {
            LicenseScreen(onNavigationClick = { navController.navigateUp() })
        }
    }
}


// Preserve old route identifiers for navigation restores without launching a
// view model that could read, recover, import or mutate the legacy corpus.
@androidx.compose.runtime.Composable
private fun RetiredLegacyAiDestination(onBack: () -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) { onBack() }
}
