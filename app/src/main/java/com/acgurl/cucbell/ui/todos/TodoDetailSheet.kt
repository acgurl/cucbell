package com.acgurl.cucbell.ui.todos

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.filled.AssignmentTurnedIn
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Grade
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.acgurl.cucbell.R
import com.acgurl.cucbell.data.db.TodoEntity
import com.acgurl.cucbell.parsing.TodoDetail
import com.acgurl.cucbell.parsing.TodoUpload
import com.acgurl.cucbell.parsing.formatFileSize
import com.acgurl.cucbell.parsing.formatScorePercentage
import com.acgurl.cucbell.parsing.todoTypeLabel
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellMetaRow
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.ui.theme.BellMotion
import com.acgurl.cucbell.util.Dates

sealed interface TodoDetailLoadState {
    data object Loading : TodoDetailLoadState
    data class Loaded(val detail: TodoDetail) : TodoDetailLoadState
    data class Error(val message: String, val sessionExpired: Boolean = false) : TodoDetailLoadState
}

/**
 * 畅课待办详情底部面板：FlowRow 标签 + 结构化元数据卡 + 清晰主次操作区。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodoDetailSheet(
    todo: TodoEntity,
    loadState: TodoDetailLoadState,
    openingUploadId: Long?,
    onDismiss: () -> Unit,
    onRefreshDetail: () -> Unit,
    onToggleImportant: () -> Unit,
    onShowLiveIsland: () -> Unit = {},
    onOpenInBrowser: () -> Unit,
    onOpenUpload: (TodoUpload) -> Unit,
    onNeedsRenew: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val detail = (loadState as? TodoDetailLoadState.Loaded)?.detail
    val nowEpoch = System.currentTimeMillis()
    val isOverdue = todo.endAtEpoch != null && todo.endAtEpoch <= nowEpoch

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
            // 顶部元数据行
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    todo.courseName?.takeIf { it.isNotBlank() }?.let { course ->
                        Text(
                            text = course,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        BellPill(
                            text = todoTypeLabel(detail?.type ?: todo.type),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        if (todo.isLocked == true) {
                            BellPill(
                                text = stringResource(R.string.ui_inet_026),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = null,
                                        modifier = Modifier.size(12.dp),
                                    )
                                },
                            )
                        }
                        if (detail?.isClosed == true) {
                            BellPill(
                                text = stringResource(R.string.ui_inet_022),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        } else if (isOverdue) {
                            BellPill(
                                text = stringResource(R.string.ui_todo_001),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onRefreshDetail,
                    enabled = loadState !is TodoDetailLoadState.Loading,
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.todos_detail_refresh),
                    )
                }
            }

            // 标题
            Text(
                text = detail?.title ?: todo.title,
                style = MaterialTheme.typography.headlineSmall,
            )

            // 关键时间与要求卡片
            BellCard(shape = RoundedCornerShape(18.dp)) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val dueText = todo.endAtEpoch?.let { Dates.formatFullLocalDateTime(it) } ?: stringResource(R.string.ui_todo_002)
                    val relText = Dates.formatRelativeRemaining(todo.endAtEpoch, nowEpoch)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.ui_todo_003),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = dueText,
                                style = MaterialTheme.typography.titleSmall.tabular(),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        BellPill(
                            text = relText,
                            containerColor = if (isOverdue) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            contentColor = if (isOverdue) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                        )
                    }

                    if (detail != null) {
                        val startEpoch = detail.startTime?.let { Dates.parseUtcInstant(it)?.toEpochMilli() }
                        val scoreText = formatScorePercentage(detail.scorePercentage)
                        val criterionText = detail.completionCriterion?.let { crit ->
                            if (detail.submitByGroup == true) stringResource(R.string.ui_todo_004, crit) else crit
                        }
                        val submitText = detail.userSubmitCount?.let { count ->
                            val limit = detail.submitTimes?.takeIf { it > 0 }
                            if (limit != null) stringResource(R.string.ui_todo_005, count, limit) else stringResource(R.string.ui_todo_006, count)
                        }

                        if (startEpoch != null || scoreText != null || criterionText != null || submitText != null) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            )
                            startEpoch?.let {
                                BellMetaRow(
                                    icon = Icons.Default.PlayArrow,
                                    label = stringResource(R.string.ui_todo_007),
                                    value = Dates.formatFullLocalDateTime(it),
                                )
                            }
                            scoreText?.let {
                                BellMetaRow(
                                    icon = Icons.Default.Grade,
                                    label = stringResource(R.string.ui_todo_008),
                                    value = it,
                                )
                            }
                            criterionText?.let {
                                BellMetaRow(
                                    icon = Icons.Default.AssignmentTurnedIn,
                                    label = stringResource(R.string.ui_todo_009),
                                    value = it,
                                )
                            }
                            submitText?.let {
                                BellMetaRow(
                                    icon = Icons.Default.UploadFile,
                                    label = stringResource(R.string.ui_todo_010),
                                    value = it,
                                )
                            }
                        }
                    }
                }
            }

            // 任务说明正文区
            Text(
                text = stringResource(R.string.todos_detail_section_desc),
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
                label = "todoDetail",
            ) { state -> when (state) {
                is TodoDetailLoadState.Loading -> {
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
                            text = stringResource(R.string.todos_detail_loading),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                is TodoDetailLoadState.Error -> {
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

                is TodoDetailLoadState.Loaded -> {
                    val desc = state.detail.description
                    if (desc.isNotBlank()) {
                        BellCard(shape = RoundedCornerShape(16.dp)) {
                            SelectionContainer {
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    } else {
                        Text(
                            text = if (state.detail.uploads.isNotEmpty()) {
                                stringResource(R.string.ui_todo_011)
                            } else {
                                stringResource(R.string.todos_detail_empty_desc)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (state.detail.uploads.isNotEmpty()) {
                        Text(
                            text = stringResource(R.string.ui_notice_012, state.detail.uploads.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.detail.uploads.forEachIndexed { index, upload ->
                                AttachmentRow(
                                    upload = upload,
                                    loading = openingUploadId == upload.id,
                                    onClick = { onOpenUpload(upload) },
                                    modifier = Modifier.bellEntrance(index = index, key = "todo_att_${upload.id}"),
                                )
                            }
                        }
                    }
                }
            } }

            // 底部主次操作区
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FilledTonalButton(
                        onClick = onToggleImportant,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Icon(
                            imageVector = if (todo.isImportant) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (todo.isImportant) stringResource(R.string.ui_todo_012) else stringResource(R.string.ui_todo_013))
                    }

                    if (!isOverdue && todo.endAtEpoch != null) {
                        OutlinedButton(
                            onClick = onShowLiveIsland,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.todo_live_pin_button))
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
                    Text(stringResource(R.string.todos_detail_open_web))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AttachmentRow(
    upload: TodoUpload,
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BellCard(
        onClick = if (loading) null else onClick,
        modifier = modifier,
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
                imageVector = if (upload.type == "image") Icons.Default.Image else Icons.Default.AttachFile,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = upload.name,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                formatFileSize(upload.size)?.let { sizeText ->
                    Text(
                        text = sizeText,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            } else {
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

/** 调起系统浏览器或支持的应用打开外部链接。 */
fun openExternalUrl(context: Context, url: String): Boolean {
    return runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            if (context !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
