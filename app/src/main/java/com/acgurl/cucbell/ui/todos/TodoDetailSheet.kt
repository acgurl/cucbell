package com.acgurl.cucbell.ui.todos

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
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
import com.acgurl.cucbell.util.Dates

sealed interface TodoDetailLoadState {
    data object Loading : TodoDetailLoadState
    data class Loaded(val detail: TodoDetail) : TodoDetailLoadState
    data class Error(val message: String, val sessionExpired: Boolean = false) : TodoDetailLoadState
}

/**
 * 畅课待办详情底部面板：先即时渲染本地元数据，再异步填充活动说明、附件列表与畅课网页跳转。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 顶部元数据行：课程名 + 类型标签 + 锁定/关闭状态 + 刷新按钮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    todo.courseName?.takeIf { it.isNotBlank() }?.let { course ->
                        Text(
                            text = course,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StatusChip(
                            text = todoTypeLabel(detail?.type ?: todo.type),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        if (todo.isLocked == true) {
                            StatusChip(
                                text = "已锁定",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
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
                            StatusChip(
                                text = "已关闭",
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        } else if (isOverdue) {
                            StatusChip(
                                text = "已截止",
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
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )

            // 关键时间与要求卡片
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val dueText = todo.endAtEpoch?.let { Dates.formatFullLocalDateTime(it) } ?: "无截止时间"
                    val relText = Dates.formatRelativeRemaining(todo.endAtEpoch, nowEpoch)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "截止时间",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = dueText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        StatusChip(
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
                            if (detail.submitByGroup == true) "$crit · 小组提交" else crit
                        }
                        val submitText = detail.userSubmitCount?.let { count ->
                            val limit = detail.submitTimes?.takeIf { it > 0 }
                            if (limit != null) "已提交 $count 次（限 $limit 次）" else "已提交 $count 次"
                        }

                        if (startEpoch != null || scoreText != null || criterionText != null || submitText != null) {
                            HorizontalDivider()
                            startEpoch?.let {
                                DetailMetaRow(label = "开始时间", value = Dates.formatFullLocalDateTime(it))
                            }
                            scoreText?.let {
                                DetailMetaRow(label = "成绩占比", value = it)
                            }
                            criterionText?.let {
                                DetailMetaRow(label = "完成要求", value = it)
                            }
                            submitText?.let {
                                DetailMetaRow(label = "提交记录", value = it)
                            }
                        }
                    }
                }
            }

            // 任务说明正文区
            Text(
                text = stringResource(R.string.todos_detail_section_desc),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )

            when (loadState) {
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
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = loadState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = onRefreshDetail) {
                                    Text(stringResource(R.string.todos_detail_retry))
                                }
                                if (loadState.sessionExpired && onNeedsRenew != null) {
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
                    val desc = loadState.detail.description
                    if (desc.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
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
                            text = if (loadState.detail.uploads.isNotEmpty()) {
                                "暂无文字说明，请查看下方附件"
                            } else {
                                stringResource(R.string.todos_detail_empty_desc)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (loadState.detail.uploads.isNotEmpty()) {
                        Text(
                            text = "附件（${loadState.detail.uploads.size}）",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (upload in loadState.detail.uploads) {
                                AttachmentRow(
                                    upload = upload,
                                    loading = openingUploadId == upload.id,
                                    onClick = { onOpenUpload(upload) },
                                )
                            }
                        }
                    }
                }
            }

            // 底部操作区：实况小窗 + 重要标记 + 在畅课打开
            if (!isOverdue && todo.endAtEpoch != null) {
                OutlinedButton(
                    onClick = onShowLiveIsland,
                    modifier = Modifier
                        .fillMaxWidth()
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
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
                    Text(if (todo.isImportant) "已标重要" else "标记重要")
                }

                Button(
                    onClick = onOpenInBrowser,
                    modifier = Modifier
                        .weight(1f)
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

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
private fun StatusChip(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.extraSmall,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            leadingIcon?.invoke()
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun DetailMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun AttachmentRow(
    upload: TodoUpload,
    loading: Boolean,
    onClick: () -> Unit,
) {
    OutlinedCard(
        onClick = onClick,
        enabled = !loading,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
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
                        style = MaterialTheme.typography.labelSmall,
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
                    contentDescription = "打开附件",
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
