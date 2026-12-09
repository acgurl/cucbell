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
import androidx.compose.material.icons.filled.MailOutline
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

@Composable
internal fun CampusCompactToolsRow(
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
        gpaSummary?.gpa != null -> stringResource(R.string.ui_campus_026).format(Locale.US, gpaSummary.gpa, gpaSummary.earnedCredits)
        academicSnapshot.progress != null -> stringResource(R.string.ui_campus_027).format(
            Locale.US,
            academicSnapshot.progress.completedCredits,
            academicSnapshot.progress.requiredCredits,
        )
        else -> stringResource(R.string.ui_campus_028)
    }
    val classroomSubtitle = if (snapshot.classroomBuildings.isNotEmpty()) {
        stringResource(R.string.ui_campus_029, snapshot.classroomBuildings.size)
    } else {
        stringResource(R.string.ui_campus_030)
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
                title = stringResource(R.string.ui_campus_031),
                subtitle = stringResource(R.string.ui_campus_032),
                onClick = onOpenCourses,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            CompactToolCard(
                icon = Icons.Default.MarkEmailUnread,
                title = stringResource(R.string.ui_campus_033),
                subtitle = stringResource(R.string.ui_campus_034),
                onClick = onOpenMessages,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
    }
}

/**
 * 校园活动入口：全宽横条，承接 Tier 2 与公告预览之间的视觉层级。
 * 不显示未拉取的数据，避免校园页刷新被活动平台会话拖慢。
 */
@Composable
internal fun CampusActivityEntryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, shape = RoundedCornerShape(20.dp), modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Campaign,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.campus_activity_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.campus_activity_subtitle),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 校内邮箱入口：全宽横条，承接 Tier 2 与活动入口之间的视觉层级。
 * 邮箱域名在 *.cuc.edu.cn 之外，此卡只做只读入口，不显示未拉取的未读数。
 */
@Composable
internal fun CampusMailEntryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, shape = RoundedCornerShape(20.dp), modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.MailOutline,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.mail_entry_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.mail_entry_subtitle),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun CompactToolCard(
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
internal fun NoticePreviewCard(
    notices: List<NoticeItem>,
    onSelectNotice: (NoticeItem) -> Unit,
) {
    BellCard {
        if (notices.isEmpty()) {
            BellEmptyState(
                icon = Icons.Default.Campaign,
                title = stringResource(R.string.ui_campus_035),
                subtitle = stringResource(R.string.ui_campus_036),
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
                                        text = stringResource(R.string.ui_campus_037),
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
                                        contentDescription = stringResource(R.string.ui_campus_038),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                            Text(
                                text = item.title.orEmpty().ifBlank { stringResource(R.string.ui_campus_039) },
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
internal fun CampusSyncFooterCard(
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
                    label = stringResource(R.string.campus_card_title),
                    epoch = snapshot.cardUpdatedAt,
                    modifier = Modifier.weight(1f),
                )
                CampusStampColumn(
                    label = stringResource(R.string.ui_campus_040),
                    epoch = snapshot.inetUpdatedAt,
                    fallback = when {
                        snapshot.inetLoggedIn -> stringResource(R.string.ui_campus_041)
                        hasSavedInetCredentials -> stringResource(R.string.ui_campus_009)
                        else -> stringResource(R.string.ui_campus_010)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CampusStampColumn(
                    label = stringResource(R.string.campus_notices_title),
                    epoch = snapshot.noticesUpdatedAt,
                    modifier = Modifier.weight(1f),
                )
                CampusStampColumn(
                    label = stringResource(R.string.ui_campus_042),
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
                        text = stringResource(R.string.ui_campus_043, err),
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
internal fun CampusStampColumn(
    label: String,
    epoch: Long?,
    modifier: Modifier = Modifier,
    fallback: String = stringResource(R.string.ui_campus_044),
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
