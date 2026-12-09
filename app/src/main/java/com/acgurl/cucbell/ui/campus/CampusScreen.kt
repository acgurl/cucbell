package com.acgurl.cucbell.ui.campus

import com.acgurl.cucbell.sync.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.acgurl.cucbell.ui.components.BellRenewBanner
import com.acgurl.cucbell.ui.components.BellStatusBanner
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
    onOpenMail: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    onNeedsRenew: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CampusViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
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
                            text = stringResource(R.string.ui_campus_001),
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
                        BellRenewBanner(onRenew = onNeedsRenew)
                    }
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    item(key = "campus_status_msg") {
                        BellStatusBanner(
                            message = state.statusMessage.orEmpty(),
                            onDismiss = viewModel::clearStatusMessage,
                        )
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

                // Tier 2.5: 校内邮箱入口（只读，邮件域名在 *.cuc.edu.cn 之外）
                item(key = "campus_mail_entry") {
                    CampusMailEntryCard(
                        onClick = onOpenMail,
                        modifier = Modifier.bellEntrance(index = 3, key = "campus_mail"),
                    )
                }

                // Tier 2.6: 校园活动入口（独立只读模块，报名走官方网页）
                item(key = "campus_activity_entry") {
                    CampusActivityEntryCard(
                        onClick = onOpenActivity,
                        modifier = Modifier.bellEntrance(index = 4, key = "campus_activity"),
                    )
                }

                // Tier 3: 最新校园公告预览
                item(key = "campus_notices_preview") {
                    val unreadCount = snap.latestNotices.count { !it.read }
                    Column(
                        modifier = Modifier.bellEntrance(index = 5, key = "campus_notices"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BellSectionHeader(
                            title = stringResource(R.string.ui_campus_002),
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
                        modifier = Modifier.bellEntrance(index = 6, key = "campus_footer"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BellSectionHeader(title = stringResource(R.string.ui_campus_003))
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
internal fun CampusQrHeroCard(
    snapshot: CampusRepository.CampusSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val defaultScene = snapshot.identityQrInfo?.scenes?.firstOrNull { it.status == 1 }
        ?: snapshot.identityQrInfo?.scenes?.firstOrNull()
    val subtitle = defaultScene?.name?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.ui_campus_004)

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
                text = stringResource(R.string.ui_campus_005),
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
internal fun CampusBentoGrid(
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
        cardAccount == null -> stringResource(R.string.ui_campus_006)
        latestMonth != null -> stringResource(R.string.ui_campus_007, cardAccount.status.label, CardNormalizer.formatYuan(latestMonth.amount))
        else -> stringResource(R.string.ui_campus_008, cardAccount.status.label)
    }

    val inetHome = snapshot.inetHome
    val inetLoggedIn = snapshot.inetLoggedIn && inetHome != null
    val inetCachedWithCreds = !inetLoggedIn && inetHome != null && hasSavedInetCredentials
    val inetValue = when {
        inetLoggedIn || inetCachedWithCreds ->
            inetHome.account.availableTraffic ?: snapshot.inetPackages?.remainingTraffic ?: "--"
        hasSavedInetCredentials -> stringResource(R.string.ui_campus_009)
        else -> stringResource(R.string.ui_campus_010)
    }
    val inetSubtitle = when {
        inetLoggedIn -> {
            val online = inetHome.account.onlineCount ?: inetHome.onlineDevices.size
            val status = inetHome.account.status ?: stringResource(R.string.ui_campus_011)
            stringResource(R.string.ui_campus_012, status, online)
        }
        inetCachedWithCreds -> stringResource(R.string.ui_campus_013)
        hasSavedInetCredentials -> stringResource(R.string.ui_campus_014)
        else -> stringResource(R.string.ui_campus_015)
    }

    val lib = snapshot.libraryOverview
    val libValue = lib?.occupancy?.let {
        if (lib.occupancyEstimatedFromSeats) stringResource(R.string.ui_campus_016, it.current) else "${it.current}/${it.total}"
    } ?: lib?.seats?.let { stringResource(R.string.ui_campus_017, it.remaining) }
        ?: "--"
    val libSubtitle = buildList {
        lib?.seats?.let { add(stringResource(R.string.ui_campus_018, it.remaining)) }
        lib?.avgTemperature?.takeIf { it.isNotBlank() }?.let { add("${it}°C") }
    }.joinToString(" · ").ifBlank { stringResource(R.string.ui_campus_019) }

    val nowEpoch = System.currentTimeMillis()
    val examSnap = academicSnapshot.examSnapshot
    val upcomingExams = examSnap?.exams?.filter { it.endAtEpoch == null || it.endAtEpoch > nowEpoch }.orEmpty()
    val nearestExam = upcomingExams.firstOrNull()
    val examValue = when {
        examSnap == null -> "--"
        upcomingExams.isNotEmpty() -> stringResource(R.string.ui_campus_020, upcomingExams.size)
        examSnap.exams.isNotEmpty() -> stringResource(R.string.ui_campus_021)
        else -> stringResource(R.string.ui_campus_022)
    }
    val examSubtitle = when {
        nearestExam != null -> {
            val timeDesc = listOfNotNull(nearestExam.date?.substring(5), nearestExam.startTime)
                .joinToString(" ")
            if (timeDesc.isNotBlank()) "${nearestExam.courseName} · $timeDesc" else nearestExam.courseName
        }
        examSnap != null && examSnap.unscheduledCount > 0 -> stringResource(R.string.ui_campus_023, examSnap.unscheduledCount)
        else -> stringResource(R.string.ui_campus_024)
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
                title = stringResource(R.string.ui_campus_025),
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
                title = stringResource(R.string.campus_exams_title),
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

