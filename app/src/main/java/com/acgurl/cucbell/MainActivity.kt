package com.acgurl.cucbell

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.acgurl.cucbell.data.settings.AppSettings
import com.acgurl.cucbell.ui.CucBellApp
import com.acgurl.cucbell.ui.theme.CucBellTheme

/**
 * 单 Activity + Navigation Compose（设计 §2.1）。
 * Edge-to-edge 为 Android 15+ 强制行为，主动启用（设计 §8.4）。
 */
class MainActivity : ComponentActivity() {

    private val pendingNavTab = mutableStateOf<String?>(null)
    private val pendingTodoId = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // 品牌启动浮层（BrandSplash）的第一帧与系统启动画面逐像素重合，
        // 所以系统启动画面在首帧画出后立即移除，跳过平台默认的「图标先淡出」退场动画
        splashScreen.setOnExitAnimationListener { provider ->
            window.decorView.post { provider.remove() }
        }
        AppGraph.initialize(this)
        consumeIntentExtras(intent)
        enableEdgeToEdge()
        setContent {
            val settings by AppGraph.settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())
            CucBellTheme(dynamicColor = settings.dynamicColor) {
                CucBellApp(
                    deepLinkTab = pendingNavTab.value,
                    deepLinkTodoId = pendingTodoId.value,
                    onConsumeDeepLink = { pendingNavTab.value = null },
                    onConsumeDeepLinkTodo = { pendingTodoId.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntentExtras(intent)
    }

    private fun consumeIntentExtras(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_CAMPUS_QR) {
            pendingNavTab.value = TAB_CAMPUS_QR
        }
        intent?.getStringExtra(EXTRA_NAV_TAB)?.let { tab ->
            pendingNavTab.value = tab
        }
        val todoId = intent?.getLongExtra(EXTRA_TODO_ID, -1L) ?: -1L
        if (todoId > 0L) {
            pendingTodoId.value = todoId
        }
    }

    companion object {
        const val EXTRA_NAV_TAB = "extra_nav_tab"
        const val EXTRA_TODO_ID = "extra_todo_id"
        const val TAB_TODOS = "todos"
        const val TAB_TIMETABLE = "timetable"
        const val TAB_CAMPUS_QR = "campus_qr"
        const val TAB_EXAMS = "exams"
        const val TAB_CAMPUS_NOTICES = "campus_notices"
        const val TAB_CAMPUS_LIBRARY = "campus_library"
        const val TAB_CAMPUS_MESSAGES = "campus_messages"
        const val TAB_CAMPUS_CARD = "campus_card"
        const val TAB_CAMPUS_NET = "campus_net"
        const val ACTION_OPEN_CAMPUS_QR = "com.acgurl.cucbell.ACTION_OPEN_CAMPUS_QR"
    }
}
