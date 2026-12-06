package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.AcademicNormalizer
import com.acgurl.cucbell.parsing.CardNormalizer
import com.acgurl.cucbell.parsing.NoticeItem
import com.acgurl.cucbell.sync.AcademicRepository
import com.acgurl.cucbell.sync.CampusRepository
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellHeroSurface
import com.acgurl.cucbell.ui.components.BellKpiTile
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates
import java.util.Locale

/**
 * 校园服务聚合页（4 层视觉节奏）：
 * Tier 0 校园码 Hero → Tier 1 2×2 实时仪表盘 Bento（校园卡 / 校园网 / 图书馆 / 考试安排）
 * → Tier 2 2×2 紧凑功能卡（成绩与学业 / 空闲教室 / 畅课课程 / 消息中心） → Tier 3 最新校园公告 → Tier 4 2×2 刷新状态底栏。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusScreen(
    onOpenCampusQr: () -> Unit = {},
    onOpenCard: () -> Unit,
    onOpenInet: () -> Unit,
    onOpenNotices: () -> Unit,
    onOpenExams: () -> Unit = {},
    onOpenAcademic: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    onOpenClassrooms: () -> Unit = {},
    onOpenCourses: () -> Unit = {},
    onOpenMessages: () -> Unit = {},
    onNeedsRenew: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CampusViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val snap = state.snapshot
    val academicSnap = state.academicSnapshot
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.campus_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = "教务 · 自习 · 校园码 · 生活服务",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    BellRefreshAction(
                        refreshing = state.refreshing,
                        contentDescription = stringResource(R.string.campus_refresh),
                        onClick = viewModel::refresh,
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (snap.casNeedsRenew || academicSnap.casNeedsRenew) {
                    item(key = "cas_renew_banner") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(imageVector = Icons.Default.Warning, contentDescription = null)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.home_renew_banner),
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = onNeedsRenew,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.home_renew_action),
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    item(key = "campus_status_msg") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.statusMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = viewModel::clearStatusMessage) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "关闭提示",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // Tier 0: 校园码高频主入口 Hero 卡
                item(key = "campus_qr_hero") {
                    CampusQrHeroCard(
                        snapshot = snap,
                        onClick = onOpenCampusQr,
                        modifier = Modifier.bellEntrance(index = 0, key = "campus_qr_hero"),
                    )
                }

                // Tier 1: 2×2 实时仪表盘 Bento
                item(key = "campus_bento_grid") {
                    CampusBentoGrid(
                        snapshot = snap,
                        academicSnapshot = academicSnap,
                        hasSavedInetCredentials = state.hasSavedInetCredentials,
                        onOpenCard = onOpenCard,
                        onOpenInet = onOpenInet,
                        onOpenLibrary = onOpenLibrary,
                        onOpenExams = onOpenExams,
                        modifier = Modifier.bellEntrance(index = 1, key = "campus_bento"),
                    )
                }

                // Tier 2: 2×2 紧凑功能入口（成绩与学业 / 空闲教室 / 畅课课程 / 消息中心）
                item(key = "campus_tools_row") {
                    CampusCompactToolsRow(
                        snapshot = snap,
                        academicSnapshot = academicSnap,
                        onOpenAcademic = onOpenAcademic,
                        onOpenClassrooms = onOpenClassrooms,
                        onOpenCourses = onOpenCourses,
                        onOpenMessages = onOpenMessages,
                        modifier = Modifier.bellEntrance(index = 2, key = "campus_tools"),
                    )
                }

                // Tier 3: 最新校园公告预览
                item(key = "campus_notices_preview") {
                    val unreadCount = snap.latestNotices.count { !it.read }
                    Column(
                        modifier = Modifier.bellEntrance(index = 3, key = "campus_notices"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BellSectionHeader(
                            title = "最新校园公告",
                            count = snap.noticesTotal.takeIf { it > 0 } ?: snap.latestNotices.size.takeIf { it > 0 },
                            accentColor = if (unreadCount > 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.secondary
                            },
                            actionLabel = stringResource(R.string.campus_notices_all),
                            onAction = onOpenNotices,
                        )
                        NoticePreviewCard(
                            notices = snap.latestNotices.take(5),
                            onSelectNotice = viewModel::openNotice,
                        )
                    }
                }

                // Tier 4: 2×2 数据刷新状态底栏
                item(key = "campus_sync_footer") {
                    Column(
                        modifier = Modifier.bellEntrance(index = 4, key = "campus_footer"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BellSectionHeader(title = "数据刷新状态")
                        CampusSyncFooterCard(
                            snapshot = snap,
                            academicSnapshot = academicSnap,
                            hasSavedInetCredentials = state.hasSavedInetCredentials,
                        )
                    }
                }
            }
        }
    }

    state.selectedNotice?.let { notice ->
        NoticeDetailSheet(
            notice = notice,
            loadState = state.detailLoadState,
            onDismiss = viewModel::closeNoticeDetail,
            onRefreshDetail = viewModel::refreshSelectedNotice,
            onOpenInBrowser = { viewModel.openNoticeInBrowser(notice, context) },
            onOpenAttachment = { att -> viewModel.openAttachment(att, context) },
            onNeedsRenew = onNeedsRenew,
        )
    }
}

@Composable
private fun CampusQrHeroCard(
    snapshot: CampusRepository.CampusSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val defaultScene = snapshot.identityQrInfo?.scenes?.firstOrNull { it.status == 1 }
        ?: snapshot.identityQrInfo?.scenes?.firstOrNull()
    val subtitle = defaultScene?.name?.takeIf { it.isNotBlank() }
        ?: "门禁通行 · 食堂消费 · 校医院就医"

    BellHeroSurface(
        modifier = modifier,
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 76.dp)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(46.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = null,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = stringResource(R.string.campus_qr_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BellPill(
                text = "出示",
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun CampusBentoGrid(
    snapshot: CampusRepository.CampusSnapshot,
    academicSnapshot: AcademicRepository.AcademicSnapshot,
    hasSavedInetCredentials: Boolean,
    onOpenCard: () -> Unit,
    onOpenInet: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenExams: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardAccount = snapshot.cardAccount
    val cardValue = cardAccount?.let { "¥${CardNormalizer.formatYuan(it.balance)}" } ?: "--"
    val latestMonth = snapshot.cardBills?.months?.lastOrNull()
    val cardSubtitle = when {
        cardAccount == null -> "点击查询余额与流水"
        latestMonth != null -> "${cardAccount.status.label} · 本月 ¥${CardNormalizer.formatYuan(latestMonth.amount)}"
        else -> "状态：${cardAccount.status.label} · 点击查看明细"
    }

    val inetHome = snapshot.inetHome
    val inetLoggedIn = snapshot.inetLoggedIn && inetHome != null
    val inetCachedWithCreds = !inetLoggedIn && inetHome != null && hasSavedInetCredentials
    val inetValue = when {
        inetLoggedIn || inetCachedWithCreds ->
            inetHome.account.availableTraffic ?: snapshot.inetPackages?.remainingTraffic ?: "--"
        hasSavedInetCredentials -> "待续期"
        else -> "未登录"
    }
    val inetSubtitle = when {
        inetLoggedIn -> {
            val online = inetHome.account.onlineCount ?: inetHome.onlineDevices.size
            val status = inetHome.account.status ?: "正常"
            "$status · 在线 $online 台设备"
        }
        inetCachedWithCreds -> "会话待续期 · 点击快速刷新"
        hasSavedInetCredentials -> "点击验证并刷新流量"
        else -> "点击登录查询流量"
    }

    val lib = snapshot.libraryOverview
    val libValue = lib?.occupancy?.let {
        if (lib.occupancyEstimatedFromSeats) "约${it.current}人" else "${it.current}/${it.total}"
    } ?: lib?.seats?.let { "余${it.remaining}座" }
        ?: "--"
    val libSubtitle = buildList {
        lib?.seats?.let { add("空座 ${it.remaining}") }
        lib?.avgTemperature?.takeIf { it.isNotBlank() }?.let { add("${it}°C") }
    }.joinToString(" · ").ifBlank { "点击查看馆内人数与资讯" }

    val nowEpoch = System.currentTimeMillis()
    val examSnap = academicSnapshot.examSnapshot
    val upcomingExams = examSnap?.exams?.filter { it.endAtEpoch == null || it.endAtEpoch > nowEpoch }.orEmpty()
    val nearestExam = upcomingExams.firstOrNull()
    val examValue = when {
        examSnap == null -> "--"
        upcomingExams.isNotEmpty() -> "${upcomingExams.size} 场待考"
        examSnap.exams.isNotEmpty() -> "已全部结束"
        else -> "暂无排考"
    }
    val examSubtitle = when {
        nearestExam != null -> {
            val timeDesc = listOfNotNull(nearestExam.date?.substring(5), nearestExam.startTime)
                .joinToString(" ")
            if (timeDesc.isNotBlank()) "${nearestExam.courseName} · $timeDesc" else nearestExam.courseName
        }
        examSnap != null && examSnap.unscheduledCount > 0 -> "未排考 ${examSnap.unscheduledCount} 门 · 点击查看"
        else -> "点击查看考场与座位号"
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BellKpiTile(
                title = stringResource(R.string.campus_card_title),
                value = cardValue,
                subtitle = cardSubtitle,
                icon = Icons.Default.CreditCard,
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenCard,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            BellKpiTile(
                title = stringResource(R.string.campus_inet_title),
                value = inetValue,
                subtitle = inetSubtitle,
                icon = Icons.Default.Wifi,
                containerColor = if (inetLoggedIn || inetCachedWithCreds) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                contentColor = if (inetLoggedIn || inetCachedWithCreds) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                accentColor = if (inetLoggedIn || inetCachedWithCreds) {
                    MaterialTheme.colorScheme.secondary
                } else {
                    MaterialTheme.colorScheme.primary
                },
                onClick = onOpenInet,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BellKpiTile(
                title = "图书馆",
                value = libValue,
                subtitle = libSubtitle,
                icon = Icons.Default.LocalLibrary,
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                contentColor = MaterialTheme.colorScheme.onSurface,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenLibrary,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            BellKpiTile(
                title = "考试安排",
                value = examValue,
                subtitle = examSubtitle,
                icon = Icons.AutoMirrored.Filled.EventNote,
                containerColor = if (upcomingExams.isNotEmpty()) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                contentColor = if (upcomingExams.isNotEmpty()) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                accentColor = if (upcomingExams.isNotEmpty()) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.primary
                },
                onClick = onOpenExams,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun CampusCompactToolsRow(
    snapshot: CampusRepository.CampusSnapshot,
    academicSnapshot: AcademicRepository.AcademicSnapshot,
    onOpenAcademic: () -> Unit,
    onOpenClassrooms: () -> Unit,
    onOpenCourses: () -> Unit,
    onOpenMessages: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val gpaSummary = academicSnapshot.grades.takeIf { it.isNotEmpty() }?.let {
        AcademicNormalizer.computeGpaSummary(it)
    }
    val academicSubtitle = when {
        gpaSummary?.gpa != null -> "GPA %.2f · %.0f 学分".format(Locale.US, gpaSummary.gpa, gpaSummary.earnedCredits)
        academicSnapshot.progress != null -> "已修 %.0f / %.0f 学分".format(
            Locale.US,
            academicSnapshot.progress.completedCredits,
            academicSnapshot.progress.requiredCredits,
        )
        else -> "查成绩与培养进度"
    }
    val classroomSubtitle = if (snapshot.classroomBuildings.isNotEmpty()) {
        "${snapshot.classroomBuildings.size} 个教室分区可查"
    } else {
        "按教学楼查空教室"
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactToolCard(
                icon = Icons.Default.School,
                title = stringResource(R.string.campus_academic_title),
                subtitle = academicSubtitle,
                onClick = onOpenAcademic,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CompactToolCard(
                icon = Icons.Default.MeetingRoom,
                title = stringResource(R.string.campus_classrooms_title),
                subtitle = classroomSubtitle,
                onClick = onOpenClassrooms,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactToolCard(
                icon = Icons.AutoMirrored.Filled.MenuBook,
                title = "畅课课程",
                subtitle = "成绩构成与公告",
                onClick = onOpenCourses,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CompactToolCard(
                icon = Icons.Default.MarkEmailUnread,
                title = "消息中心",
                subtitle = "学校推送给你的消息",
                onClick = onOpenMessages,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun CompactToolCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .defaultMinSize(minHeight = 64.dp)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.size(32.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun NoticePreviewCard(
    notices: List<NoticeItem>,
    onSelectNotice: (NoticeItem) -> Unit,
) {
    BellCard {
        if (notices.isEmpty()) {
            BellEmptyState(
                icon = Icons.Default.Campaign,
                title = "暂无校园公告",
                subtitle = "下拉刷新即可从 i.cuc.edu.cn 拉取最新通知",
            )
        } else {
            Column {
                notices.forEachIndexed { index, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 64.dp)
                            .clickable { onSelectNotice(item) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 7.dp)
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (!item.read) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    },
                                ),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (item.pinned) {
                                    BellPill(
                                        text = "置顶",
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Default.PushPin,
                                                contentDescription = null,
                                                modifier = Modifier.size(11.dp),
                                            )
                                        },
                                    )
                                }
                                item.columnName?.takeIf { it.isNotBlank() }?.let { col ->
                                    BellPill(
                                        text = col,
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (item.attachments.isNotEmpty()) {
                                    Icon(
                                        imageVector = Icons.Default.AttachFile,
                                        contentDescription = "含附件",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Text(
                                text = item.title.orEmpty().ifBlank { "无标题公告" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (!item.read) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val meta = listOfNotNull(
                                item.department?.takeIf { it.isNotBlank() },
                                item.publishTime?.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(
                                    text = meta,
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (index < notices.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 34.dp, end = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CampusSyncFooterCard(
    snapshot: CampusRepository.CampusSnapshot,
    academicSnapshot: AcademicRepository.AcademicSnapshot,
    hasSavedInetCredentials: Boolean,
) {
    val libOrExamStamp = listOfNotNull(
        snapshot.libraryUpdatedAt,
        academicSnapshot.examSnapshot?.updatedAt?.takeIf { it > 0L },
    ).maxOrNull()

    BellCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CampusStampColumn(
                    label = "校园卡",
                    epoch = snapshot.cardUpdatedAt,
                    modifier = Modifier.weight(1f),
                )
                CampusStampColumn(
                    label = "校园网",
                    epoch = snapshot.inetUpdatedAt,
                    fallback = when {
                        snapshot.inetLoggedIn -> "未刷新"
                        hasSavedInetCredentials -> "待续期"
                        else -> "未登录"
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CampusStampColumn(
                    label = "校园公告",
                    epoch = snapshot.noticesUpdatedAt,
                    modifier = Modifier.weight(1f),
                )
                CampusStampColumn(
                    label = "图书馆与教务",
                    epoch = libOrExamStamp,
                    modifier = Modifier.weight(1f),
                )
            }
            snapshot.lastError?.takeIf { it.isNotBlank() }?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "最近异常：$err",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CampusStampColumn(
    label: String,
    epoch: Long?,
    modifier: Modifier = Modifier,
    fallback: String = "未同步",
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = epoch?.let { Dates.formatLocalDateTime(it) } ?: fallback,
            style = MaterialTheme.typography.bodySmall.tabular(),
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
