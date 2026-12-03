package com.acgurl.cucbell.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.MainActivity
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.campus.AcademicScreen
import com.acgurl.cucbell.ui.campus.CampusQrScreen
import com.acgurl.cucbell.ui.campus.CampusScreen
import com.acgurl.cucbell.ui.campus.CardScreen
import com.acgurl.cucbell.ui.campus.ClassroomsScreen
import com.acgurl.cucbell.ui.campus.ExamsScreen
import com.acgurl.cucbell.ui.campus.InetScreen
import com.acgurl.cucbell.ui.campus.InetWebLoginScreen
import com.acgurl.cucbell.ui.campus.LibraryScreen
import com.acgurl.cucbell.ui.campus.NoticesScreen
import com.acgurl.cucbell.ui.home.HomeScreen
import com.acgurl.cucbell.ui.ledger.LedgerScreen
import com.acgurl.cucbell.ui.login.LoginScreen
import com.acgurl.cucbell.ui.settings.SettingsScreen
import com.acgurl.cucbell.ui.timetable.TimetableScreen
import com.acgurl.cucbell.ui.todos.TodosScreen
import kotlinx.coroutines.launch

/**
 * 导航图与底部导航（5 项 ≤ 5：首页 / 课表 / 待办 / 校园 / 设置 + 登录页 + 二级详情页）。
 */
object Routes {
    const val SPLASH = "splash"
    const val LOGIN = "login"
    const val HOME = "home"
    const val TIMETABLE = "timetable"
    const val TODOS = "todos"
    const val CAMPUS = "campus"
    const val SETTINGS = "settings"
    const val LEDGER = "ledger"
    const val CAMPUS_QR = "campus_qr"
    const val CAMPUS_CARD = "campus_card"
    const val CAMPUS_NET = "campus_net"
    const val CAMPUS_NET_WEB_LOGIN = "campus_net_web_login"
    const val CAMPUS_NOTICES = "campus_notices"
    const val CAMPUS_EXAMS = "campus_exams"
    const val CAMPUS_ACADEMIC = "campus_academic"
    const val CAMPUS_LIBRARY = "campus_library"
    const val CAMPUS_CLASSROOMS = "campus_classrooms"
}

private data class BottomTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val MAIN_TABS = listOf(
    BottomTab(Routes.HOME, R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    BottomTab(Routes.TIMETABLE, R.string.nav_timetable, Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth),
    BottomTab(Routes.TODOS, R.string.nav_todos, Icons.Filled.Checklist, Icons.Outlined.Checklist),
    BottomTab(Routes.CAMPUS, R.string.nav_campus, Icons.Filled.School, Icons.Outlined.School),
    BottomTab(Routes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
)

@Composable
fun CucBellApp(
    deepLinkTab: String? = null,
    deepLinkTodoId: Long? = null,
    onConsumeDeepLink: () -> Unit = {},
    onConsumeDeepLinkTodo: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in MAIN_TABS.map { it.route }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* 用户拒绝不重复弹窗；可在设置页手动开启 */ }

    // 进入主界面后：场景化申请通知权限
    LaunchedEffect(showBottomBar) {
        if (showBottomBar && !askedNotificationPermission) {
            askedNotificationPermission = true
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // 响应通知 / 桌面快捷方式深链（只要已完成启动且不在登录页即可跳转）
    LaunchedEffect(currentRoute, deepLinkTab) {
        if (currentRoute != null && currentRoute != Routes.SPLASH && currentRoute != Routes.LOGIN) {
            when (deepLinkTab) {
                MainActivity.TAB_TODOS -> {
                    navController.navigateToTab(Routes.TODOS)
                    onConsumeDeepLink()
                }
                MainActivity.TAB_CAMPUS_QR -> {
                    if (currentRoute != Routes.CAMPUS_QR) {
                        navController.navigate(Routes.CAMPUS_QR) { launchSingleTop = true }
                    }
                    onConsumeDeepLink()
                }
                MainActivity.TAB_EXAMS -> {
                    if (currentRoute != Routes.CAMPUS_EXAMS) {
                        navController.navigate(Routes.CAMPUS_EXAMS) { launchSingleTop = true }
                    }
                    onConsumeDeepLink()
                }
            }
        }
    }

    // 生命周期回前台钩子（设计 §5.3）：30 分钟节流同步（仅更新课表与待创建闹钟计划，不自动写入系统时钟）
    if (showBottomBar || currentRoute == Routes.LEDGER) {
        LifecycleResumeEffect(Unit) {
            val job = scope.launch {
                AppGraph.syncCoordinator.syncIfStale(context)
            }
            onPauseOrDispose { job.cancel() }
        }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                Column {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        for (tab in MAIN_TABS) {
                            val selected = currentRoute == tab.route
                            val label = stringResource(tab.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navController.navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = label,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        val bottomInsetOnly = PaddingValues(bottom = innerPadding.calculateBottomPadding())
        NavHost(
            navController = navController,
            startDestination = Routes.SPLASH,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottomInsetOnly)
                .consumeWindowInsets(bottomInsetOnly),
        ) {
            composable(Routes.SPLASH) {
                SplashScreen(
                    onDecided = { loggedIn ->
                        val dest = if (loggedIn) Routes.HOME else Routes.LOGIN
                        navController.navigate(dest) {
                            popUpTo(Routes.SPLASH) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.LOGIN) {
                LoginScreen(
                    onLoggedIn = {
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.LOGIN) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.HOME) {
                HomeScreen(
                    onOpenLedger = { navController.navigate(Routes.LEDGER) },
                    onOpenTodos = { navController.navigateToTab(Routes.TODOS) },
                    onOpenTimetable = { navController.navigateToTab(Routes.TIMETABLE) },
                    onOpenCampusQr = { navController.navigate(Routes.CAMPUS_QR) { launchSingleTop = true } },
                    onOpenCard = { navController.navigate(Routes.CAMPUS_CARD) },
                    onOpenInet = { navController.navigate(Routes.CAMPUS_NET) },
                    onOpenNotices = { navController.navigate(Routes.CAMPUS_NOTICES) },
                    onOpenExams = { navController.navigate(Routes.CAMPUS_EXAMS) { launchSingleTop = true } },
                    onOpenAcademic = { navController.navigate(Routes.CAMPUS_ACADEMIC) { launchSingleTop = true } },
                    onOpenLibrary = { navController.navigate(Routes.CAMPUS_LIBRARY) { launchSingleTop = true } },
                    onOpenClassrooms = { navController.navigate(Routes.CAMPUS_CLASSROOMS) { launchSingleTop = true } },
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.TIMETABLE) {
                TimetableScreen(
                    onOpenExams = { navController.navigate(Routes.CAMPUS_EXAMS) { launchSingleTop = true } },
                )
            }
            composable(Routes.TODOS) {
                TodosScreen(
                    deepLinkTodoId = deepLinkTodoId,
                    onConsumeDeepLinkTodo = onConsumeDeepLinkTodo,
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.CAMPUS) {
                CampusScreen(
                    onOpenCampusQr = { navController.navigate(Routes.CAMPUS_QR) { launchSingleTop = true } },
                    onOpenCard = { navController.navigate(Routes.CAMPUS_CARD) },
                    onOpenInet = { navController.navigate(Routes.CAMPUS_NET) },
                    onOpenNotices = { navController.navigate(Routes.CAMPUS_NOTICES) },
                    onOpenExams = { navController.navigate(Routes.CAMPUS_EXAMS) },
                    onOpenAcademic = { navController.navigate(Routes.CAMPUS_ACADEMIC) },
                    onOpenLibrary = { navController.navigate(Routes.CAMPUS_LIBRARY) },
                    onOpenClassrooms = { navController.navigate(Routes.CAMPUS_CLASSROOMS) },
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.CAMPUS_EXAMS) {
                ExamsScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.CAMPUS_ACADEMIC) {
                AcademicScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.CAMPUS_LIBRARY) {
                LibraryScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(Routes.CAMPUS_CLASSROOMS) {
                ClassroomsScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.CAMPUS_QR) {
                CampusQrScreen(
                    onBack = { navController.popBackStack() },
                    onOpenCard = { navController.navigate(Routes.CAMPUS_CARD) { launchSingleTop = true } },
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.CAMPUS_CARD) {
                CardScreen(
                    onBack = { navController.popBackStack() },
                    onOpenCampusQr = { navController.navigate(Routes.CAMPUS_QR) { launchSingleTop = true } },
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.CAMPUS_NET) {
                InetScreen(
                    onBack = { navController.popBackStack() },
                    onOpenWebLogin = { navController.navigate(Routes.CAMPUS_NET_WEB_LOGIN) },
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.CAMPUS_NET_WEB_LOGIN) {
                InetWebLoginScreen(
                    onBack = { navController.popBackStack() },
                    onLoggedIn = { navController.popBackStack() },
                )
            }
            composable(Routes.CAMPUS_NOTICES) {
                NoticesScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onLoggedOut = {
                        navController.navigate(Routes.LOGIN) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                )
            }
            composable(Routes.LEDGER) {
                LedgerScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}

private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun SplashScreen(
    onDecided: (Boolean) -> Unit,
    viewModel: BootViewModel = viewModel(),
) {
    val decision by viewModel.decision.collectAsState()

    LaunchedEffect(decision) {
        when (decision) {
            is BootViewModel.Decision.LoggedIn -> onDecided(true)
            is BootViewModel.Decision.NeedLogin -> onDecided(false)
            is BootViewModel.Decision.Loading -> Unit
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.size(72.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Alarm,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(8.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                strokeWidth = 2.5.dp,
            )
            Text(
                text = stringResource(R.string.boot_checking),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
