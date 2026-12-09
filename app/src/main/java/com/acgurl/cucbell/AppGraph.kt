package com.acgurl.cucbell

import com.acgurl.cucbell.sync.*

import android.content.Context
import com.acgurl.cucbell.data.db.AppDatabase
import com.acgurl.cucbell.data.settings.SettingsRepository
import com.acgurl.cucbell.net.ActivityClient
import com.acgurl.cucbell.net.ActivityCoverLoader
import com.acgurl.cucbell.net.AndroidKeystoreCipherProvider
import com.acgurl.cucbell.net.BkjwClient
import com.acgurl.cucbell.net.CardClient
import com.acgurl.cucbell.net.ClassroomClient
import com.acgurl.cucbell.net.CookieStore
import com.acgurl.cucbell.net.DataStoreCookiePersistence
import com.acgurl.cucbell.net.DataStoreInetCredentialPersistence
import com.acgurl.cucbell.net.IdentityQrCodeClient
import com.acgurl.cucbell.net.InetClient
import com.acgurl.cucbell.net.InetCredentialStore
import com.acgurl.cucbell.net.LibraryClient
import com.acgurl.cucbell.net.LibrarySeatClient
import com.acgurl.cucbell.net.LibrarySpaceClient
import com.acgurl.cucbell.net.LmsClient
import com.acgurl.cucbell.net.MailClient
import com.acgurl.cucbell.net.MessageClient
import com.acgurl.cucbell.net.OpacClient
import com.acgurl.cucbell.net.PortalClient
import com.acgurl.cucbell.net.SessionGuard
import com.acgurl.cucbell.net.UpstreamHttp
import com.acgurl.cucbell.reminder.AlarmLedgerManager
import com.acgurl.cucbell.reminder.CampusReminderScheduler
import com.acgurl.cucbell.reminder.CourseReminderScheduler
import com.acgurl.cucbell.reminder.ReminderPersistence
import com.acgurl.cucbell.reminder.SystemAlarmWriter
import com.acgurl.cucbell.reminder.TodoReminderScheduler
import com.acgurl.cucbell.sync.AcademicRepository
import com.acgurl.cucbell.sync.CampusRepository
import com.acgurl.cucbell.sync.DataStoreAcademicPersistence
import com.acgurl.cucbell.sync.DataStoreCampusPersistence
import com.acgurl.cucbell.sync.DataStoreLmsCoursePersistence
import com.acgurl.cucbell.sync.LmsCourseRepository
import com.acgurl.cucbell.sync.SyncCoordinator
import com.acgurl.cucbell.sync.SyncScheduler
import com.acgurl.cucbell.sync.TodoDetailRepository
import com.acgurl.cucbell.update.UpdateClient
import com.acgurl.cucbell.update.UpdateDownloader
import com.acgurl.cucbell.util.DiagnosticsLog
import okhttp3.Cookie
import java.io.File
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
    lateinit var inetCredentialStore: InetCredentialStore
        private set
    lateinit var bkjwClient: BkjwClient
        private set
    lateinit var lmsClient: LmsClient
        private set
    lateinit var cardClient: CardClient
        private set
    lateinit var inetClient: InetClient
        private set
    lateinit var portalClient: PortalClient
        private set
    lateinit var messageClient: MessageClient
        private set
    lateinit var mailClient: MailClient
        private set
    lateinit var identityQrCodeClient: IdentityQrCodeClient
        private set
    lateinit var libraryClient: LibraryClient
        private set
    lateinit var librarySeatClient: LibrarySeatClient
        private set
    lateinit var librarySpaceClient: LibrarySpaceClient
        private set
    lateinit var opacClient: OpacClient
        private set
    lateinit var classroomClient: ClassroomClient
        private set
    lateinit var activityClient: ActivityClient
        private set
    lateinit var activityRepository: ActivityRepository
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
    lateinit var adminTodoRepository: AdminTodoRepository
        private set
    lateinit var campusRepository: CampusRepository
        private set
    lateinit var academicRepository: AcademicRepository
        private set
    lateinit var lmsCourseRepository: LmsCourseRepository
        private set
    lateinit var syncCoordinator: SyncCoordinator
        private set
    lateinit var syncScheduler: SyncScheduler
        private set
    lateinit var reminderPersistence: ReminderPersistence
        private set
    lateinit var diagnosticsLog: DiagnosticsLog
        private set
    lateinit var campusReminderScheduler: CampusReminderScheduler
        private set
    lateinit var courseReminderScheduler: CourseReminderScheduler
        private set
    lateinit var updateClient: UpdateClient
        private set
    lateinit var updateDownloader: UpdateDownloader
        private set

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appContext = context.applicationContext
            ActivityCoverLoader.initialize(appContext)
            database = AppDatabase.build(appContext)
            settingsRepository = SettingsRepository(appContext)
            cookieStore = CookieStore(
                persistence = DataStoreCookiePersistence(appContext),
                cipher = AndroidKeystoreCipherProvider(keyAlias = "cucbell_session_cookies_v1"),
            )
            inetCredentialStore = InetCredentialStore(
                persistence = DataStoreInetCredentialPersistence(appContext),
                cipher = AndroidKeystoreCipherProvider(),
            )

            val readOnlyCookieJar = object : CookieJar {
                override fun loadForRequest(url: HttpUrl): List<Cookie> =
                    cookieStore.loadForRequest(url)

                override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
            }
            val businessClient = UpstreamHttp.newClient(cookieStore, followRedirects = true)
            val noSaveRedirectClient = UpstreamHttp.newClient(readOnlyCookieJar, followRedirects = true)
            // 启动探测单独收紧超时：启动页最多等 2.5s，弱网时不至于被默认 20s 拖住。
            val probeClient = UpstreamHttp.newClient(readOnlyCookieJar, followRedirects = false)
                .newBuilder()
                .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val publicClient = UpstreamHttp.newClient(CookieJar.NO_COOKIES, followRedirects = true)

            bkjwClient = BkjwClient(businessClient, cookieStore = cookieStore)
            lmsClient = LmsClient(businessClient, cookieStore = cookieStore)
            cardClient = CardClient(businessClient, noSaveRedirectClient, cookieStore)
            inetClient = InetClient(businessClient, cookieStore)
            portalClient = PortalClient(businessClient, cookieStore = cookieStore)
            messageClient = MessageClient(businessClient, cookieStore = cookieStore)
            mailClient = MailClient(businessClient, cookieStore = cookieStore)
            identityQrCodeClient = IdentityQrCodeClient(businessClient)
            libraryClient = LibraryClient(publicClient)
            librarySeatClient = LibrarySeatClient(businessClient, cookieStore = cookieStore)
            librarySpaceClient = LibrarySpaceClient(businessClient, cookieStore = cookieStore)
            opacClient = OpacClient(businessClient, cookieStore = cookieStore)
            classroomClient = ClassroomClient(businessClient, cookieStore = cookieStore)
            activityClient = ActivityClient(businessClient, cookieStore = cookieStore)
            todoDetailRepository = TodoDetailRepository(cookieStore, lmsClient)
            adminTodoRepository = AdminTodoRepository(cookieStore, portalClient)
            campusRepository = CampusRepository(
                persistence = DataStoreCampusPersistence(appContext),
                cookieStore = cookieStore,
                inetCredentialStore = inetCredentialStore,
                cardClient = cardClient,
                inetClient = inetClient,
                portalClient = portalClient,
                identityQrCodeClient = identityQrCodeClient,
                libraryClient = libraryClient,
                classroomClient = classroomClient,
                librarySeatClient = librarySeatClient,
                librarySpaceClient = librarySpaceClient,
                messageClient = messageClient,
            )
            academicRepository = AcademicRepository(
                persistence = DataStoreAcademicPersistence(appContext),
                cookieStore = cookieStore,
                bkjwClient = bkjwClient,
            )
            lmsCourseRepository = LmsCourseRepository(
                persistence = DataStoreLmsCoursePersistence(appContext),
                cookieStore = cookieStore,
                lmsClient = lmsClient,
            )
            activityRepository = ActivityRepository(
                persistence = DataStoreActivityPersistence(appContext),
                cookieStore = cookieStore,
                client = activityClient,
            )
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
            courseReminderScheduler = CourseReminderScheduler(
                context = appContext,
                settingsRepository = settingsRepository,
                classEventDao = database.classEventDao(),
            )
            syncCoordinator = SyncCoordinator(
                cookieStore = cookieStore,
                bkjwClient = bkjwClient,
                lmsClient = lmsClient,
                database = database,
                alarmLedgerManager = alarmLedgerManager,
                todoReminderScheduler = todoReminderScheduler,
                courseReminderScheduler = courseReminderScheduler,
            )
            syncScheduler = SyncScheduler(
                context = appContext,
                settingsRepository = settingsRepository,
            )
            reminderPersistence = ReminderPersistence(appContext)
            diagnosticsLog = DiagnosticsLog(File(appContext.filesDir, "diagnostics"))
            campusReminderScheduler = CampusReminderScheduler(
                context = appContext,
                settingsRepository = settingsRepository,
                campusRepository = campusRepository,
                academicRepository = academicRepository,
                messageClient = messageClient,
                opacClient = opacClient,
                cookieStore = cookieStore,
                persistence = reminderPersistence,
            )
            updateClient = UpdateClient(publicClient)
            updateDownloader = UpdateDownloader(publicClient)
            initialized = true
        }
    }
}
