package com.acgurl.cucbell.ui.campus

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SportsBasketball
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.acgurl.cucbell.R
import com.acgurl.cucbell.net.ActivityCoverLoader
import com.acgurl.cucbell.parsing.ActivityDetail
import com.acgurl.cucbell.parsing.ActivityFavorite
import com.acgurl.cucbell.parsing.ActivityRegistration
import com.acgurl.cucbell.parsing.ActivitySummary
import com.acgurl.cucbell.parsing.ActivityTicket
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellMetaRow
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.tabular

/** 活动时间展示：同一天只保留一次日期，缺省端点时退化为单值。 */
internal fun activityTimeRange(start: String?, end: String?): String? {
    val from = start?.takeIf { it.isNotBlank() } ?: return end?.takeIf { it.isNotBlank() }
    val to = end?.takeIf { it.isNotBlank() }
    if (to == null || to == from) return from
    return if (from.length >= 16 && to.length >= 16 && from.take(10) == to.take(10)) {
        "$from – ${to.substring(11)}"
    } else {
        "$from – $to"
    }
}

internal fun ActivityRegistration.asSummary(): ActivitySummary = ActivitySummary(
    id = activityId,
    title = title,
    cover = cover,
    startTime = startTime,
    endTime = endTime,
    location = location,
    statusLabel = statusLabel,
)

internal fun ActivityFavorite.asSummary(): ActivitySummary = ActivitySummary(
    id = id,
    title = title,
    cover = cover,
    startTime = startTime,
    endTime = endTime,
    location = location,
    categoryName = categoryName,
)

internal fun ActivityTicket.asSummary(): ActivitySummary = ActivitySummary(
    id = activityId,
    title = title,
    cover = cover,
    startTime = startTime,
    endTime = endTime,
    location = location,
)

private fun categoryIcon(name: String?): ImageVector = when {
    name == null -> Icons.Default.EventAvailable
    name.contains("讲座") || name.contains("学术") || name.contains("论坛") -> Icons.Default.School
    name.contains("文艺") || name.contains("演出") || name.contains("音乐") -> Icons.Default.MusicNote
    name.contains("体育") || name.contains("运动") || name.contains("球") -> Icons.Default.SportsBasketball
    name.contains("志愿") || name.contains("公益") || name.contains("实践") -> Icons.Default.VolunteerActivism
    name.contains("社团") || name.contains("组织") -> Icons.Default.Groups
    name.contains("就业") || name.contains("招聘") || name.contains("职业") -> Icons.Default.Work
    else -> Icons.Default.Campaign
}

@Composable
private fun categoryAccent(item: ActivitySummary): Color {
    val palette = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
    )
    val index = ((item.categoryId ?: item.title?.hashCode()?.toLong() ?: 0L) % palette.size).toInt()
    return palette[(index + palette.size) % palette.size]
}

@Composable
private fun rememberActivityCover(url: String?): ImageBitmap? {
    val key = url?.takeIf { it.isNotBlank() }
    var bitmap by remember(key) {
        mutableStateOf(ActivityCoverLoader.cached(key)?.asImageBitmap())
    }
    LaunchedEffect(key) {
        if (key != null && bitmap == null) {
            bitmap = ActivityCoverLoader.load(key)?.asImageBitmap()
        }
    }
    return bitmap
}

/**
 * 活动封面横幅。加载中/失败时显示低对比占位，不阻塞卡片其余信息。
 *
 * @param shape 默认只裁上方圆角，贴合外层 [BellCard] 的 20dp 圆角。
 */
@Composable
internal fun ActivityCoverBanner(
    url: String?,
    modifier: Modifier = Modifier,
    height: Dp = 132.dp,
    shape: Shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
) {
    val bitmap = rememberActivityCover(url)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                        MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                ),
            ),
    ) {
        Crossfade(targetState = bitmap, label = "activityCover") { image ->
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Campaign,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun ActivityCategoryTile(
    item: ActivitySummary,
    modifier: Modifier = Modifier,
) {
    val accent = categoryAccent(item)
    Box(
        modifier = modifier
            .size(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.95f), accent.copy(alpha = 0.55f)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = categoryIcon(item.categoryName),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(25.dp),
        )
    }
}

@Composable
internal fun activityStatusPill(item: ActivitySummary) {
    val status = item.displayStatus ?: myRegistrationLabel(item.myRegistrationStatus)
    if (status.isNullOrBlank()) return
    val (container, content) = when {
        status.contains("候补") -> MaterialTheme.colorScheme.tertiaryContainer to
            MaterialTheme.colorScheme.onTertiaryContainer
        status.contains("满") || status.contains("截止") -> MaterialTheme.colorScheme.errorContainer to
            MaterialTheme.colorScheme.onErrorContainer
        status.contains("进行") -> MaterialTheme.colorScheme.primaryContainer to
            MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer to
            MaterialTheme.colorScheme.onSecondaryContainer
    }
    BellPill(text = status, containerColor = container, contentColor = content)
}

@Composable
private fun myRegistrationLabel(status: Int?): String? = when (status) {
    0, 6 -> stringResource(R.string.activity_status_registered)
    1 -> stringResource(R.string.activity_status_waitlist)
    2, 3 -> stringResource(R.string.activity_status_completed)
    else -> null
}

@Composable
internal fun activityCapacityText(item: ActivitySummary): String? {
    val max = item.maxParticipants
    val current = item.currentParticipants
    return when {
        max == null -> stringResource(R.string.activity_slots_unknown)
        max == 0 -> stringResource(R.string.activity_slots_unlimited)
        current != null -> stringResource(R.string.activity_slots_fmt, current, max)
        else -> null
    }
}

@Composable
internal fun ActivitySummaryCard(
    item: ActivitySummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, modifier = modifier) {
        item.cover?.let { cover ->
            ActivityCoverBanner(url = cover, height = 124.dp)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                ActivityCategoryTile(item)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = item.title ?: stringResource(R.string.activity_empty),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    item.summary?.takeIf { it.isNotBlank() }?.let { summary ->
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            activityTimeRange(item.startTime, item.endTime)?.let { time ->
                ActivityMetaLine(icon = Icons.Default.Schedule, text = time)
            }
            item.location?.takeIf { it.isNotBlank() }?.let { location ->
                ActivityMetaLine(icon = Icons.Default.LocationOn, text = location)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                item.categoryName?.takeIf { it.isNotBlank() }?.let { name ->
                    BellPill(
                        text = name,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.hasCredit) {
                    BellPill(
                        text = stringResource(R.string.activity_credit_badge),
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                activityStatusPill(item)
            }
        }
    }
}

@Composable
internal fun ActivityFeaturedCard(
    item: ActivitySummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, modifier = modifier.width(256.dp)) {
        item.cover?.let { cover ->
            ActivityCoverBanner(url = cover, height = 104.dp)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ActivityCategoryTile(item, modifier = Modifier.size(42.dp))
                Text(
                    text = item.title ?: stringResource(R.string.activity_empty),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            activityTimeRange(item.startTime, item.endTime)?.let { time ->
                ActivityMetaLine(icon = Icons.Default.Schedule, text = time)
            }
            item.location?.takeIf { it.isNotBlank() }?.let { location ->
                ActivityMetaLine(icon = Icons.Default.LocationOn, text = location, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ActivityMetaLine(icon: ImageVector, text: String, maxLines: Int = 2) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun ActivityRegistrationCard(
    item: ActivityRegistration,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, modifier = modifier) {
        item.cover?.let { cover ->
            ActivityCoverBanner(url = cover, height = 100.dp)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = item.title ?: stringResource(R.string.activity_empty),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    activityTimeRange(item.startTime, item.endTime)?.let { time ->
                        ActivityMetaLine(icon = Icons.Default.Schedule, text = time)
                    }
                    item.location?.takeIf { it.isNotBlank() }?.let { location ->
                        ActivityMetaLine(icon = Icons.Default.LocationOn, text = location, maxLines = 1)
                    }
                }
                val label = item.statusLabel?.takeIf { it.isNotBlank() }
                    ?: when (item.status) {
                        1 -> stringResource(R.string.activity_status_waitlist)
                        2, 3 -> stringResource(R.string.activity_status_completed)
                        0, 6 -> stringResource(R.string.activity_status_registered)
                        else -> null
                    }
                if (label != null) {
                    BellPill(
                        text = label,
                        containerColor = if (item.status == 1) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (item.status == 1) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                    )
                }
            }
            if (item.status == 1 && item.waitlistPosition != null) {
                Text(
                    text = stringResource(R.string.activity_waitlist_position, item.waitlistPosition),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            item.registeredAt?.takeIf { it.isNotBlank() }?.let { registeredAt ->
                Text(
                    text = stringResource(R.string.activity_registered_at, registeredAt),
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun ActivityFavoriteCard(
    item: ActivityFavorite,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, modifier = modifier) {
        item.cover?.let { cover ->
            ActivityCoverBanner(url = cover, height = 96.dp)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActivityCategoryTile(
                ActivitySummary(categoryName = item.categoryName, title = item.title),
                modifier = Modifier.size(44.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.title ?: stringResource(R.string.activity_empty),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                activityTimeRange(item.startTime, item.endTime)?.let { time ->
                    ActivityMetaLine(icon = Icons.Default.Schedule, text = time)
                }
            }
            item.categoryName?.takeIf { it.isNotBlank() }?.let { name ->
                BellPill(
                    text = name,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun ActivityTicketCard(
    item: ActivityTicket,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(onClick = onClick, modifier = modifier) {
        item.cover?.let { cover ->
            ActivityCoverBanner(url = cover, height = 92.dp)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title ?: stringResource(R.string.activity_empty),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                item.checkinStatus?.takeIf { it.isNotBlank() }?.let { status ->
                    BellPill(
                        text = status,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            item.sessionName?.takeIf { it.isNotBlank() }?.let { session ->
                Text(
                    text = session,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            activityTimeRange(item.startTime, item.endTime)?.let { time ->
                ActivityMetaLine(icon = Icons.Default.Schedule, text = time)
            }
            item.location?.takeIf { it.isNotBlank() }?.let { location ->
                ActivityMetaLine(icon = Icons.Default.LocationOn, text = location, maxLines = 1)
            }
            item.ticketNo?.takeIf { it.isNotBlank() }?.let { ticketNo ->
                Text(
                    text = stringResource(R.string.activity_ticket_no, ticketNo),
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ActivityDetailSheet(
    item: ActivitySummary,
    loadState: ActivityDetailLoadState,
    onDismiss: () -> Unit,
    onRefreshDetail: () -> Unit,
    onOpenWeb: () -> Unit,
    onOpenBrowser: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val detail = (loadState as? ActivityDetailLoadState.Loaded)?.detail
    val shown = detail?.summary ?: item

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ActivityDetailHero(shown)

            when (loadState) {
                is ActivityDetailLoadState.Loading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.activity_detail_loading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                is ActivityDetailLoadState.Error -> {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = loadState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onRefreshDetail) {
                                Text(stringResource(R.string.activity_detail_retry))
                            }
                        }
                    }
                }
                is ActivityDetailLoadState.Loaded -> ActivityDetailInfo(loadState.detail)
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Button(
                onClick = onOpenWeb,
                enabled = shown.id != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Campaign,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.activity_detail_open_web))
            }
            TextButton(
                onClick = onOpenBrowser,
                enabled = shown.id != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.activity_detail_open_browser))
            }
            (loadState as? ActivityDetailLoadState.Loaded)?.let { loaded ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                ActivityDetailLongText(loaded.detail)
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActivityDetailHero(item: ActivitySummary) {
    val accent = categoryAccent(item)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (item.cover == null) {
            accent.copy(alpha = 0.12f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        shape = RoundedCornerShape(20.dp),
    ) {
        Column {
            item.cover?.let { cover ->
                ActivityCoverBanner(url = cover, height = 188.dp)
            }
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ActivityCategoryTile(item, modifier = Modifier.size(48.dp))
                    Text(
                        text = item.title ?: stringResource(R.string.activity_empty),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item.categoryName?.takeIf { it.isNotBlank() }?.let { name ->
                        BellPill(
                            text = name,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (item.hasCredit) {
                        BellPill(
                            text = stringResource(R.string.activity_credit_badge),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    activityStatusPill(item)
                }
                item.tags.takeIf { it.isNotEmpty() }?.let { tags ->
                    Text(
                        text = tags.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityDetailInfo(detail: ActivityDetail) {
    val item = detail.summary
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.activity_detail_info),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        activityTimeRange(item.startTime, item.endTime)?.let { time ->
            BellMetaRow(icon = Icons.Default.Schedule, label = stringResource(R.string.activity_detail_time), value = time)
        }
        item.location?.takeIf { it.isNotBlank() }?.let { location ->
            BellMetaRow(icon = Icons.Default.LocationOn, label = stringResource(R.string.activity_detail_location), value = location)
        }
        activityTimeRange(item.registrationStart, item.registrationEnd)?.let { window ->
            BellMetaRow(icon = Icons.Default.EventAvailable, label = stringResource(R.string.activity_detail_registration), value = window)
        }
        activityCapacityText(item)?.let { capacity ->
            BellMetaRow(icon = Icons.Default.Groups, label = stringResource(R.string.activity_detail_capacity), value = capacity)
        }
        item.organizer?.takeIf { it.isNotBlank() }?.let { organizer ->
            BellMetaRow(icon = Icons.Default.School, label = stringResource(R.string.activity_detail_organizer), value = organizer)
        }
        detail.contactPerson?.takeIf { it.isNotBlank() }?.let { contact ->
            BellMetaRow(icon = Icons.Default.Groups, label = stringResource(R.string.activity_detail_contact), value = contact)
        }
        detail.targetAudience?.takeIf { it.isNotBlank() }?.let { target ->
            BellMetaRow(icon = Icons.Default.Groups, label = stringResource(R.string.activity_detail_target), value = target)
        }
        if (detail.requireCheckin || detail.requireCheckout) {
            Text(
                text = listOfNotNull(
                    stringResource(R.string.activity_detail_checkin).takeIf { detail.requireCheckin },
                    stringResource(R.string.activity_detail_checkout).takeIf { detail.requireCheckout },
                ).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ActivityDetailLongText(detail: ActivityDetail) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.activity_detail_description),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SelectionContainer {
            Text(
                text = detail.body ?: stringResource(R.string.activity_detail_no_description),
                style = MaterialTheme.typography.bodyMedium,
                color = if (detail.body == null) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }

        if (detail.sessions.isNotEmpty()) {
            Text(
                text = stringResource(R.string.activity_detail_sessions),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            detail.sessions.forEach { session ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = session.name ?: stringResource(R.string.activity_detail_sessions),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        activityTimeRange(session.startTime, session.endTime)?.let { time ->
                            Text(
                                text = time,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}