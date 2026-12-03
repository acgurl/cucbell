package com.acgurl.cucbell

import android.content.Context
import com.acgurl.cucbell.data.db.AppDatabase
import com.acgurl.cucbell.data.settings.SettingsRepository
import com.acgurl.cucbell.net.BkjwClient
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.DataStoreCookiePersistence
import com.acgurl.cucbell.net.LmsClient
import com.acgurl.cucbell.net.SessionGuard
import com.acgurl.cucbell.net.UpstreamHttp
import com.acgurl.cucbell.reminder.AlarmLedgerManager
import com.acgurl.cucbell.reminder.SystemAlarmWriter
import com.acgurl.cucbell.reminder.TodoReminderScheduler
import com.acgurl.cucbell.sync.SyncCoordinator
import com.acgurl.cucbell.sync.SyncScheduler
import com.acgurl.cucbell.sync.TodoDetailRepository
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * 手工服务图（v2.0：无 DI 框架，进程内单例）。
 * 随 BellApplication 初始化，涵盖协议层、持久化、提醒引擎与同步调度。
 */
object AppGraph {

    @Volatile private var initialized = false

    lateinit var database: AppDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var cookieStore: CookieStore
        private set
    lateinit var bkjwClient: BkjwClient
        private set
    lateinit var lmsClient: LmsClient
        private set
    lateinit var sessionGuard: SessionGuard
        private set
    lateinit var systemAlarmWriter: SystemAlarmWriter
        private set
    lateinit var alarmLedgerManager: AlarmLedgerManager
        private set
    lateinit var todoReminderScheduler: TodoReminderScheduler
        private set
    lateinit var todoDetailRepository: TodoDetailRepository
        private set
    lateinit var syncCoordinator: SyncCoordinator
        private set
    lateinit var syncScheduler: SyncScheduler
        private set

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appContext = context.applicationContext
            database = AppDatabase.build(appContext)
            settingsRepository = SettingsRepository(appContext)
            cookieStore = CookieStore(DataStoreCookiePersistence(appContext))

            val businessClient = UpstreamHttp.newClient(cookieStore, followRedirects = true)
            val probeClient = UpstreamHttp.newClient(
                object : CookieJar {
                    override fun loadForRequest(url: HttpUrl): List<Cookie> =
                        cookieStore.loadForRequest(url)

                    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
                },
                followRedirects = false,
            )

            bkjwClient = BkjwClient(businessClient)
            lmsClient = LmsClient(businessClient)
            todoDetailRepository = TodoDetailRepository(cookieStore, lmsClient)
            sessionGuard = SessionGuard(probeClient)
            systemAlarmWriter = SystemAlarmWriter(appContext)
            alarmLedgerManager = AlarmLedgerManager(
                alarmLedgerDao = database.alarmLedgerDao(),
                classEventDao = database.classEventDao(),
                semesterDao = database.semesterDao(),
                todoDao = database.todoDao(),
                settingsRepository = settingsRepository,
                alarmWriter = systemAlarmWriter,
            )
            todoReminderScheduler = TodoReminderScheduler(
                context = appContext,
                todoDao = database.todoDao(),
                settingsRepository = settingsRepository,
            )
            syncCoordinator = SyncCoordinator(
                cookieStore = cookieStore,
                bkjwClient = bkjwClient,
                lmsClient = lmsClient,
                database = database,
                alarmLedgerManager = alarmLedgerManager,
                todoReminderScheduler = todoReminderScheduler,
            )
            syncScheduler = SyncScheduler(
                context = appContext,
                settingsRepository = settingsRepository,
            )
            initialized = true
        }
    }
}
