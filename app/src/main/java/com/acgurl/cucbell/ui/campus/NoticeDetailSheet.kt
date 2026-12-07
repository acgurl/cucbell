package com.acgurl.cucbell.ui.campus

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.NoticeAttachment
import com.acgurl.cucbell.parsing.NoticeDetail
import com.acgurl.cucbell.parsing.NoticeItem
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellMetaRow
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.theme.BellMotion

sealed interface NoticeDetailLoadState {
    data object Loading : NoticeDetailLoadState
    data class Loaded(val detail: NoticeDetail) : NoticeDetailLoadState
    data class Error(val message: String, val sessionExpired: Boolean = false) : NoticeDetailLoadState
}

/**
 * 校园公告详情底部面板（供校园聚合页与公告全页共享）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoticeDetailSheet(
    notice: NoticeItem,
    loadState: NoticeDetailLoadState,
    onDismiss: () -> Unit,
    onRefreshDetail: () -> Unit,
    onOpenInBrowser: () -> Unit,
    onOpenAttachment: (NoticeAttachment) -> Unit,
    onNeedsRenew: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val detail = (loadState as? NoticeDetailLoadState.Loaded)?.detail

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (notice.pinned) {
                        BellPill(
                            text = stringResource(R.string.ui_campus_037),
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.PushPin,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                )
                            },
                        )
                    }
                    notice.columnName?.takeIf { it.isNotBlank() }?.let { col ->
                        BellPill(
                            text = col,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    if (!notice.read) {
                        BellPill(
                            text = stringResource(R.string.ui_notice_001),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                IconButton(
                    onClick = onRefreshDetail,
                    enabled = loadState !is NoticeDetailLoadState.Loading,
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.ui_notice_002),
                    )
                }
            }

            Text(
                text = detail?.title ?: notice.title.orEmpty().ifBlank { stringResource(R.string.ui_campus_039) },
                style = MaterialTheme.typography.headlineSmall,
            )

            BellCard(shape = RoundedCornerShape(18.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val dept = detail?.department ?: notice.department
                    val time = detail?.publishTime ?: notice.publishTime
                    val publisher = detail?.publisher ?: notice.publisher
                    val readCount = detail?.readCount
                    val channels = detail?.channels.orEmpty()

                    dept?.let {
                        BellMetaRow(
                            icon = Icons.Default.AccountBalance,
                            label = stringResource(R.string.ui_notice_003),
                            value = it,
                        )
                    }
                    time?.let {
                        BellMetaRow(
                            icon = Icons.Default.Schedule,
                            label = stringResource(R.string.ui_notice_004),
                            value = it,
                        )
                    }
                    publisher?.let {
                        BellMetaRow(
                            icon = Icons.Default.Person,
                            label = stringResource(R.string.ui_notice_005),
                            value = it,
                        )
                    }
                    readCount?.let {
                        BellMetaRow(
                            icon = Icons.Default.Visibility,
                            label = stringResource(R.string.ui_notice_006),
                            value = stringResource(R.string.ui_notice_007, it),
                        )
                    }
                    if (channels.isNotEmpty()) {
                        BellMetaRow(
                            icon = Icons.Default.Campaign,
                            label = stringResource(R.string.ui_notice_008),
                            value = channels.joinToString("、"),
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.ui_notice_009),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // 加载中 / 出错 / 正文三态之间交叉淡入，避免弹层内容整块跳变
            AnimatedContent(
                targetState = loadState,
                transitionSpec = {
                    fadeIn(tween(BellMotion.MEDIUM, easing = BellMotion.EmphasizedDecelerate)) togetherWith
                        fadeOut(tween(BellMotion.SHORT))
                },
                label = "noticeDetail",
            ) { state -> when (state) {
                is NoticeDetailLoadState.Loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Text(
                            text = stringResource(R.string.ui_notice_010),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                is NoticeDetailLoadState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onRefreshDetail) {
                                    Text(stringResource(R.string.todos_detail_retry))
                                }
                                if (state.sessionExpired && onNeedsRenew != null) {
                                    TextButton(onClick = {
                                        onDismiss()
                                        onNeedsRenew()
                                    }) {
                                        Text(stringResource(R.string.home_renew_action))
                                    }
                                }
                            }
                        }
                    }
                }

                is NoticeDetailLoadState.Loaded -> {
                    val content = state.detail.content ?: notice.summary.orEmpty()
                    if (content.isNotBlank()) {
                        BellCard(shape = RoundedCornerShape(16.dp)) {
                            SelectionContainer {
                                Text(
                                    text = content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.ui_notice_011),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    val attachments = state.detail.attachments.ifEmpty { notice.attachments }
                    if (attachments.isNotEmpty()) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                        Text(
                            text = stringResource(R.string.ui_notice_012, attachments.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (att in attachments) {
                                val clickable = !att.url.isNullOrBlank()
                                BellCard(
                                    onClick = if (clickable) { { onOpenAttachment(att) } } else null,
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AttachFile,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                        Text(
                                            text = att.name ?: att.id ?: stringResource(R.string.ui_notice_013),
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (clickable) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                                contentDescription = stringResource(R.string.ui_notice_014),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }

            Button(
                onClick = onOpenInBrowser,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.ui_notice_015))
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
