package com.acgurl.cucbell.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.acgurl.cucbell.AppGraph
import com.acgurl.cucbell.MainActivity
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.campus.AcademicScreen
import com.acgurl.cucbell.ui.campus.ActivityScreen
import com.acgurl.cucbell.ui.campus.ActivityWebScreen
import com.acgurl.cucbell.ui.campus.CampusQrScreen
import com.acgurl.cucbell.ui.campus.CampusScreen
import com.acgurl.cucbell.ui.campus.CampusWebScreen
import com.acgurl.cucbell.ui.campus.CardScreen
import com.acgurl.cucbell.ui.campus.ClassroomsScreen
import com.acgurl.cucbell.ui.campus.CoursesScreen
import com.acgurl.cucbell.ui.campus.ExamsScreen
import com.acgurl.cucbell.ui.campus.InetScreen
import com.acgurl.cucbell.ui.campus.InetWebLoginScreen
import com.acgurl.cucbell.ui.campus.LibraryScreen
import com.acgurl.cucbell.ui.campus.MailScreen
import com.acgurl.cucbell.ui.campus.MessagesScreen
import com.acgurl.cucbell.ui.campus.NoticesScreen
import com.acgurl.cucbell.ui.home.HomeScreen
import com.acgurl.cucbell.ui.ledger.LedgerScreen
import com.acgurl.cucbell.ui.login.LoginScreen
import com.acgurl.cucbell.ui.reminders.ReminderCenterScreen
import com.acgurl.cucbell.ui.settings.SettingsScreen
import com.acgurl.cucbell.ui.splash.BrandSplash
import com.acgurl.cucbell.sync.refreshOverviewIfStale
import com.acgurl.cucbell.util.catchingNonCancellation
import com.acgurl.cucbell.ui.theme.BellMotion
import com.acgurl.cucbell.ui.timetable.TimetableScreen
import com.acgurl.cucbell.ui.todos.TodosScreen
import com.acgurl.cucbell.ui.todos.openExternalUrl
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
    const val REMINDER_CENTER = "reminder_center"
    const val CAMPUS_QR = "campus_qr"
    const val CAMPUS_CARD = "campus_card"
    const val CAMPUS_NET = "campus_net"
    const val CAMPUS_NET_WEB_LOGIN = "campus_net_web_login"
    const val CAMPUS_NOTICES = "campus_notices"
    const val CAMPUS_EXAMS = "campus_exams"
    const val CAMPUS_ACADEMIC = "campus_academic"
    const val CAMPUS_LIBRARY = "campus_library"
    const val CAMPUS_CLASSROOMS = "campus_classrooms"
    const val CAMPUS_COURSES = "campus_courses"
    const val CAMPUS_MESSAGES = "campus_messages"
    const val CAMPUS_MAIL = "campus_mail"
    const val CAMPUS_ACTIVITY = "campus_activity"
    const val CAMPUS_ACTIVITY_WEB = "campus_activity_web/{activityId}"
    const val CAMPUS_WEB = "campus_web/{encodedUrl}/{encodedTitle}"

    fun activityWeb(activityId: Long): String = "campus_activity_web/$activityId"

    /** 通用校园网页：URL 与标题先 Uri 编码，避免路径与 query 里的斜杠、问号被当成导航分隔符。 */
    fun campusWeb(url: String, title: String): String =
        "campus_web/${android.net.Uri.encode(url)}/${android.net.Uri.encode(title)}"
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

/** 每次重组都 map 一遍列表太浪费，路由集合只算一次。 */
private val MAIN_TAB_ROUTES = MAIN_TABS.map { it.route }.toSet()

@Composable
fun CucBellApp(
    deepLinkTab: String? = null,
    deepLinkTodoId: Long? = null,
    onConsumeDeepLink: () -> Unit = {},
    onConsumeDeepLinkTodo: () -> Unit = {},
) {
    val navController = rememberNavController()
    // 会话失效统一回到登录页并清空返回栈，避免续期后仍停留在已失效的二级页
    val navigateToLogin: () -> Unit = {
        navController.navigate(Routes.LOGIN) {
            popUpTo(0) { inclusive = true }
        }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in MAIN_TAB_ROUTES

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var askedNotificationPermission by rememberSaveable { mutableStateOf(false) }

    // 品牌启动浮层：盖在导航内容之上，判定完成后淡出移除
    var splashVisible by rememberSaveable { mutableStateOf(true) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* 用户拒绝不重复弹窗；可在设置页手动开启 */ }

    // 进入主界面后：场景化申请通知权限（等启动浮层淡出再弹，避免打断品牌动效）
    LaunchedEffect(showBottomBar, splashVisible) {
        if (showBottomBar && !splashVisible && !askedNotificationPermission) {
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
                MainActivity.TAB_TIMETABLE -> {
                    navController.navigateToTab(Routes.TIMETABLE)
                    onConsumeDeepLink()
                }
                MainActivity.TAB_CAMPUS_NOTICES -> {
                    if (currentRoute != Routes.CAMPUS_NOTICES) {
                        navController.navigate(Routes.CAMPUS_NOTICES) { launchSingleTop = true }
                    }
                    onConsumeDeepLink()
                }
                MainActivity.TAB_CAMPUS_LIBRARY -> {
                    if (currentRoute != Routes.CAMPUS_LIBRARY) {
                        navController.navigate(Routes.CAMPUS_LIBRARY) { launchSingleTop = true }
                    }
                    onConsumeDeepLink()
                }
                MainActivity.TAB_CAMPUS_MESSAGES -> {
                    if (currentRoute != Routes.CAMPUS_MESSAGES) {
                        navController.navigate(Routes.CAMPUS_MESSAGES) { launchSingleTop = true }
                    }
                    onConsumeDeepLink()
                }
                MainActivity.TAB_CAMPUS_CARD -> {
                    if (currentRoute != Routes.CAMPUS_CARD) {
                        navController.navigate(Routes.CAMPUS_CARD) { launchSingleTop = true }
                    }
                    onConsumeDeepLink()
                }
                MainActivity.TAB_CAMPUS_NET -> {
                    if (currentRoute != Routes.CAMPUS_NET) {
                        navController.navigate(Routes.CAMPUS_NET) { launchSingleTop = true }
                    }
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
                // 冷启动削峰：先跑课表/待办同步，再补首页依赖的校园概览与考试；
                // 各方法自带 stale 阈值，近期成功过就直接返回。
                AppGraph.syncCoordinator.syncIfStale(context)
                AppGraph.campusRepository.refreshOverviewIfStale()
                AppGraph.academicRepository.refreshExamsIfStale()
                // 建立公告/消息基线，并把考试与借阅提醒排到本地 WorkManager。
                catchingNonCancellation { AppGraph.campusReminderScheduler.refreshAndNotify() }
                com.acgurl.cucbell.widget.CucBellWidgetProvider.refreshAll(context)
            }
            onPauseOrDispose { job.cancel() }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // 宽屏（平板/折叠屏展开）用左侧 Rail，手机继续用底部栏；5 个入口保持一致。
        val useNavigationRail = maxWidth >= 840.dp
        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavigationRail && showBottomBar) {
                BellNavRail(
                    currentRoute = currentRoute,
                    onSelect = { navController.navigateToTab(it) },
                )
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                bottomBar = {
                    if (showBottomBar && !useNavigationRail) {
                        BellBottomBar(
                            currentRoute = currentRoute,
                            onSelect = { navController.navigateToTab(it) },
                        )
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
            // 底部 Tab 之间是平级切换：整页交叉淡入，不做方向性位移
            enterTransition = { tabEnter() },
            exitTransition = { tabExit() },
            popEnterTransition = { tabEnter() },
            popExitTransition = { tabExit() },
        ) {
            // 启动占位：真正的启动画面是叠在 NavHost 之上的 BrandSplash
            composable(Routes.SPLASH) { }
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
                    onOpenReminderCenter = {
                        navController.navigate(Routes.REMINDER_CENTER) { launchSingleTop = true }
                    },
                    onNeedsRenew = navigateToLogin,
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
                    onNeedsRenew = navigateToLogin,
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
                    onOpenCourses = { navController.navigate(Routes.CAMPUS_COURSES) },
                    onOpenMessages = { navController.navigate(Routes.CAMPUS_MESSAGES) },
                    onOpenMail = { navController.navigate(Routes.CAMPUS_MAIL) { launchSingleTop = true } },
                    onOpenActivity = { navController.navigate(Routes.CAMPUS_ACTIVITY) { launchSingleTop = true } },
                    onNeedsRenew = navigateToLogin,
                )
            }
            detail(Routes.CAMPUS_EXAMS) {
                ExamsScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = navigateToLogin,
                )
            }
            detail(Routes.CAMPUS_ACADEMIC) {
                AcademicScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = navigateToLogin,
                )
            }
            detail(Routes.CAMPUS_LIBRARY) {
                LibraryScreen(
                    onBack = { navController.popBackStack() },
                    onOpenWeb = { url, title ->
                        navController.navigate(Routes.campusWeb(url, title)) { launchSingleTop = true }
                    },
                )
            }
            detail(Routes.CAMPUS_CLASSROOMS) {
                ClassroomsScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = navigateToLogin,
                    onOpenWeb = { url, title ->
                        navController.navigate(Routes.campusWeb(url, title)) { launchSingleTop = true }
                    },
                )
            }
            detail(Routes.CAMPUS_MESSAGES) {
                MessagesScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = navigateToLogin,
                )
            }
            detail(Routes.CAMPUS_COURSES) {
                CoursesScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = navigateToLogin,
                )
            }
            detail(Routes.CAMPUS_MAIL) {
                MailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenWeb = { url, title ->
                        navController.navigate(Routes.campusWeb(url, title)) { launchSingleTop = true }
                    },
                    onNeedsRenew = navigateToLogin,
                )
            }
            detail(Routes.CAMPUS_ACTIVITY) {
                ActivityScreen(
                    onBack = { navController.popBackStack() },
                    onOpenWeb = { activityId ->
                        navController.navigate(Routes.activityWeb(activityId))
                    },
                    onOpenBrowser = { url -> openExternalUrl(context, url) },
                    onNeedsRenew = navigateToLogin,
                )
            }
            detail(
                route = Routes.CAMPUS_ACTIVITY_WEB,
                arguments = listOf(navArgument("activityId") { type = NavType.LongType }),
            ) { entry ->
                ActivityWebScreen(
                    activityId = entry.arguments?.getLong("activityId") ?: 0L,
                    onBack = { navController.popBackStack() },
                )
            }
            detail(
                route = Routes.CAMPUS_WEB,
                arguments = listOf(
                    navArgument("encodedUrl") { type = NavType.StringType },
                    navArgument("encodedTitle") { type = NavType.StringType },
                ),
            ) { entry ->
                CampusWebScreen(
                    url = android.net.Uri.decode(entry.arguments?.getString("encodedUrl").orEmpty()),
                    title = android.net.Uri.decode(entry.arguments?.getString("encodedTitle").orEmpty()),
                    onBack = { navController.popBackStack() },
                )
            }
            detail(Routes.CAMPUS_QR) {
                CampusQrScreen(
                    onBack = { navController.popBackStack() },
                    onOpenCard = { navController.navigate(Routes.CAMPUS_CARD) { launchSingleTop = true } },
                    onNeedsRenew = navigateToLogin,
                )
            }
            detail(Routes.CAMPUS_CARD) {
                CardScreen(
                    onBack = { navController.popBackStack() },
                    onOpenCampusQr = { navController.navigate(Routes.CAMPUS_QR) { launchSingleTop = true } },
                    onNeedsRenew = navigateToLogin,
                )
            }
            detail(Routes.CAMPUS_NET) {
                InetScreen(
                    onBack = { navController.popBackStack() },
                    onOpenWebLogin = { navController.navigate(Routes.CAMPUS_NET_WEB_LOGIN) },
                    onNeedsRenew = navigateToLogin,
                )
            }
            composable(Routes.CAMPUS_NET_WEB_LOGIN) {
                InetWebLoginScreen(
                    onBack = { navController.popBackStack() },
                    onLoggedIn = { navController.popBackStack() },
                )
            }
            detail(Routes.CAMPUS_NOTICES) {
                NoticesScreen(
                    onBack = { navController.popBackStack() },
                    onNeedsRenew = navigateToLogin,
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onLoggedOut = navigateToLogin,
                    onOpenReminderCenter = {
                        navController.navigate(Routes.REMINDER_CENTER) { launchSingleTop = true }
                    },
                )
            }
            detail(Routes.REMINDER_CENTER) {
                ReminderCenterScreen(
                    onBack = { navController.popBackStack() },
                    onOpenLedger = { navController.navigate(Routes.LEDGER) { launchSingleTop = true } },
                )
            }
            detail(Routes.LEDGER) {
                LedgerScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }

        if (splashVisible) {
            BrandSplash(
                onDecided = { loggedIn ->
                    navController.leaveSplash(if (loggedIn) Routes.HOME else Routes.LOGIN)
                },
                onExited = { splashVisible = false },
            )
        }
            }
        }
    }
}

/**
 * 离开启动占位页。浮层可能在进程重建后恢复（此时导航栈里已经没有 splash），
 * 所以只在当前目的地仍是占位页时才跳转。
 */
private fun NavHostController.leaveSplash(target: String) {
    if (currentDestination?.route != Routes.SPLASH) return
    navigate(target) {
        popUpTo(Routes.SPLASH) { inclusive = true }
        launchSingleTop = true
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

/* ───────────────────────────── 转场 ───────────────────────────── */

/** Tab 间平级切换：只做交叉淡入，位移留给二级页。 */
private fun tabEnter() = fadeIn(tween(BellMotion.MEDIUM, easing = BellMotion.Emphasized))

private fun tabExit() = fadeOut(tween(BellMotion.SHORT, easing = BellMotion.EmphasizedAccelerate))

/** 二级页推入：从右侧滑入 + 淡入。 */
private fun detailEnter() = slideInHorizontally(
    animationSpec = tween(BellMotion.LONG, easing = BellMotion.EmphasizedDecelerate),
    initialOffsetX = { it / 6 },
) + fadeIn(tween(BellMotion.MEDIUM))

/** 二级页弹出：向右侧滑出 + 淡出。 */
private fun detailExit() = slideOutHorizontally(
    animationSpec = tween(BellMotion.MEDIUM, easing = BellMotion.EmphasizedAccelerate),
    targetOffsetX = { it / 6 },
) + fadeOut(tween(BellMotion.SHORT))

/** 底层页在二级页推入时后退：略微缩暗缩放，制造景深。 */
private fun tabUnderEnter() = fadeIn(tween(BellMotion.MEDIUM)) +
    scaleIn(initialScale = 0.96f, animationSpec = tween(BellMotion.MEDIUM))

private fun tabUnderExit() = fadeOut(tween(BellMotion.SHORT)) +
    scaleOut(targetScale = 0.96f, animationSpec = tween(BellMotion.SHORT))

/** 二级页路由：统一推入/弹出转场。 */
private fun NavGraphBuilder.detail(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) {
    composable(
        route = route,
        arguments = arguments,
        enterTransition = { detailEnter() },
        exitTransition = { detailExit() },
        popEnterTransition = { tabUnderEnter() },
        popExitTransition = { detailExit() },
        content = content,
    )
}

/* ───────────────────────────── 底部导航 ───────────────────────────── */

/**
 * 宽屏导航：平板/折叠屏展开时把 5 个入口移到左侧 Rail，内容区获得完整宽度。
 */
@Composable
internal fun BellNavRail(
    currentRoute: String?,
    onSelect: (String) -> Unit,
) {
    NavigationRail(
        modifier = Modifier.fillMaxHeight(),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        MAIN_TABS.forEach { tab ->
            val selected = tab.route == currentRoute
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(tab.route) },
                icon = {
                    Icon(
                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                        contentDescription = null,
                    )
                },
                label = { Text(text = stringResource(tab.labelRes)) },
                alwaysShowLabel = true,
            )
        }
    }
}

/**
 * 底部导航：5 个固定入口（首页 / 课表 / 待办 / 校园 / 设置）。
 *
 * 选中态不用整块药丸底色，而是「图标上浮 + 指示条滑到当前项」：
 * 指示条用弹簧在项之间滑动，图标在选中时向上跳一下并换成实心图标。
 */
@Composable
private fun BellBottomBar(
    currentRoute: String?,
    onSelect: (String) -> Unit,
) {
    val selectedIndex = MAIN_TABS.indexOfFirst { it.route == currentRoute }
    // 进入/退出主界面时整条导航上滑/下滑，而不是硬切
    val enter = slideInVertically(tween(BellMotion.LONG, easing = BellMotion.EmphasizedDecelerate)) { it } +
        fadeIn(tween(BellMotion.MEDIUM))
    val exit = slideOutVertically(tween(BellMotion.MEDIUM, easing = BellMotion.EmphasizedAccelerate)) { it } +
        fadeOut(tween(BellMotion.SHORT))

    AnimatedVisibility(
        visible = selectedIndex >= 0,
        enter = enter,
        exit = exit,
    ) {
        Column {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            )
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface),
            ) {
                val slotWidth = maxWidth / MAIN_TABS.size
                val indicatorOffset by animateDpAsState(
                    targetValue = slotWidth * selectedIndex.coerceAtLeast(0) +
                        (slotWidth - INDICATOR_WIDTH) / 2,
                    animationSpec = BellMotion.bouncy(),
                    label = "tabIndicator",
                )
                // 滑动的选中指示条
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(INDICATOR_WIDTH)
                        .height(3.dp)
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(bottomStart = 3.dp, bottomEnd = 3.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
                Row(modifier = Modifier.fillMaxWidth()) {
                    MAIN_TABS.forEachIndexed { index, tab ->
                        val selected = index == selectedIndex
                        val label = stringResource(tab.labelRes)
                        // 选中时图标上浮、字重变粗、颜色切到主色
                        val iconLift by animateDpAsState(
                            targetValue = if (selected) (-3).dp else 0.dp,
                            animationSpec = BellMotion.bouncy(),
                            label = "tabLift",
                        )
                        val tint by animateColorAsState(
                            targetValue = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            animationSpec = tween(BellMotion.MEDIUM),
                            label = "tabTint",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(NAV_BAR_HEIGHT)
                                .selectable(
                                    selected = selected,
                                    onClick = { onSelect(tab.route) },
                                    role = Role.Tab,
                                )
                                .semantics { contentDescription = label },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = null,
                                    tint = tint,
                                    modifier = Modifier
                                        .size(24.dp)
                                        .offset(y = iconLift),
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = tint,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
            )
        }
    }
}

private val INDICATOR_WIDTH = 28.dp
private val NAV_BAR_HEIGHT = 64.dp
