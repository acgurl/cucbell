package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.MailAttachment
import com.acgurl.cucbell.parsing.MailDetail
import com.acgurl.cucbell.parsing.MailFolder
import com.acgurl.cucbell.parsing.MailSummary
import com.acgurl.cucbell.parsing.formatFileSize
import com.acgurl.cucbell.parsing.maskMailMobile
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellDetailTopBar
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellRenewBanner
import com.acgurl.cucbell.ui.components.bellEntrance
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates

/**
 * 校内邮箱（网易企业邮 Coremail JS6，只读）：
 * 文件夹未读数 → 收件列表（分页）→ 邮件详情（BottomSheet）。
 *
 * 附件不在 App 内下载或渲染，只提供「在邮箱网页中打开」入口，
 * 由应用内 CampusWebScreen 带着邮箱会话打开官方网页；读信永远 markRead=false。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailScreen(
    onBack: () -> Unit,
    onOpenWeb: (String, String) -> Unit,
    onNeedsRenew: () -> Unit,
    viewModel: MailViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MailScreenContent(
        state = state,
        onBack = onBack,
        onRefresh = viewModel::refresh,
        onSelectFolder = viewModel::selectFolder,
        onLoadMore = viewModel::loadMore,
        onOpenMessage = viewModel::openMessage,
        onCloseDetail = viewModel::closeMessageDetail,
        onRetryDetail = viewModel::refreshSelectedDetail,
        onSendSmsCode = viewModel::sendSmsCode,
        onSubmitSmsCode = viewModel::submitSmsCode,
        onClearError = viewModel::clearError,
        onNeedsRenew = onNeedsRenew,
        onOpenWeb = onOpenWeb,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailScreenContent(
    state: MailUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSelectFolder: (String) -> Unit,
    onLoadMore: () -> Unit,
    onOpenMessage: (MailSummary) -> Unit,
    onCloseDetail: () -> Unit,
    onRetryDetail: () -> Unit,
    onSendSmsCode: () -> Unit,
    onSubmitSmsCode: (String) -> Unit,
    onClearError: () -> Unit,
    onNeedsRenew: () -> Unit,
    onOpenWeb: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val folderSubtitle = state.selectedFolderName?.let { name ->
        val unread = state.selectedFolder?.unreadCount ?: 0
        if (unread > 0) "$name · ${stringResource(R.string.mail_folder_unread, unread)}" else name
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            BellDetailTopBar(
                title = stringResource(R.string.mail_title),
                subtitle = folderSubtitle,
                onBack = onBack,
                actions = {
                    BellRefreshAction(
                        refreshing = state.loading,
                        contentDescription = stringResource(R.string.mail_refresh),
                        onClick = onRefresh,
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (state.sessionExpired) {
                    item(key = "mail_renew") {
                        BellRenewBanner(onRenew = onNeedsRenew)
                    }
                }

                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "mail_error") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = onRefresh) {
                                    Text(stringResource(R.string.mail_error_retry))
                                }
                                TextButton(onClick = onClearError) {
                                    Text(stringResource(R.string.mail_error_dismiss))
                                }
                            }
                        }
                    }
                }

                state.twoFactor?.let { challenge ->
                    item(key = "mail_two_factor") {
                        MailTwoFactorCard(
                            challenge = challenge,
                            sending = state.smsSending,
                            submitting = state.smsSubmitting,
                            status = state.smsStatus,
                            onSendSmsCode = onSendSmsCode,
                            onSubmitSmsCode = onSubmitSmsCode,
                            modifier = Modifier.bellEntrance(index = 0, key = "mail_2fa"),
                        )
                    }
                }

                if (state.folders.isNotEmpty()) {
                    item(key = "mail_folders") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.folders, key = { it.id }) { folder ->
                                FilterChip(
                                    selected = state.selectedFolderId == folder.id,
                                    onClick = { onSelectFolder(folder.id) },
                                    label = {
                                        Text(
                                            folderLabel(folder),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }

                if (state.messages.isEmpty() && !state.loading &&
                    state.twoFactor == null && state.errorMessage.isNullOrBlank()
                ) {
                    item(key = "mail_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.MarkEmailUnread,
                                title = stringResource(R.string.mail_empty_title),
                                subtitle = stringResource(R.string.mail_empty_subtitle),
                            )
                        }
                    }
                } else {
                    items(items = state.messages, key = { it.id }) { message ->
                        MailMessageCard(
                            message = message,
                            onClick = { onOpenMessage(message) },
                            modifier = Modifier.bellEntrance(index = 1, key = "mail_${message.id}"),
                        )
                    }
                }

                if (state.messages.isNotEmpty() && state.messages.size < state.total) {
                    item(key = "mail_load_more") {
                        OutlinedButton(
                            onClick = onLoadMore,
                            enabled = !state.loadingMore,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            if (state.loadingMore) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(
                                stringResource(
                                    R.string.mail_load_more,
                                    state.messages.size,
                                    state.total,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    state.selectedMessage?.let { _ ->
        MailDetailSheet(
            loadState = state.detailLoadState,
            webmailUrl = state.webmailUrl,
            onDismiss = onCloseDetail,
            onRetry = onRetryDetail,
            onNeedsRenew = onNeedsRenew,
            onOpenWeb = onOpenWeb,
        )
    }
}

@Composable
private fun folderLabel(folder: MailFolder): String {
    val base = folder.name?.takeIf { it.isNotBlank() } ?: folder.id
    val unread = folder.unreadCount ?: 0
    return if (unread > 0) {
        "$base · ${stringResource(R.string.mail_folder_unread, unread)}"
    } else {
        base
    }
}

@Composable
private fun MailMessageCard(
    message: MailSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unread = message.read == false
    val date = message.receivedAtEpochMillis ?: message.sentAtEpochMillis
    BellCard(onClick = onClick, modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        if (unread) {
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
                    Text(
                        text = message.from?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.mail_unknown_sender),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (message.hasAttachment == true) {
                        Icon(
                            imageVector = Icons.Default.AttachFile,
                            contentDescription = stringResource(R.string.mail_detail_attachment),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    if (message.flagged == true) {
                        BellPill(
                            text = stringResource(R.string.mail_flag_important),
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
                Text(
                    text = message.subject?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.mail_detail_no_subject),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(
                    date?.let { Dates.formatLocalDateTime(it) },
                    formatFileSize(message.sizeBytes),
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
    }
}

@Composable
private fun MailTwoFactorCard(
    challenge: com.acgurl.cucbell.net.MailClient.SmsChallenge,
    sending: Boolean,
    submitting: Boolean,
    status: String?,
    onSendSmsCode: () -> Unit,
    onSubmitSmsCode: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var code by remember { mutableStateOf("") }
    LaunchedEffect(challenge.url) { code = "" }
    val maskedMobile = maskMailMobile(challenge.mobile)

    BellCard(modifier = modifier) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.mail_2fa_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (maskedMobile != null) {
                    stringResource(R.string.mail_2fa_body, maskedMobile)
                } else {
                    stringResource(R.string.mail_2fa_body_unknown)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = code,
                onValueChange = { raw -> code = raw.filter { it.isDigit() }.take(6) },
                label = { Text(stringResource(R.string.mail_2fa_code_label)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onSendSmsCode,
                    enabled = !sending && !submitting,
                    modifier = Modifier.weight(1f),
                ) {
                    if (sending) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.mail_2fa_send))
                    }
                }
                Button(
                    onClick = { onSubmitSmsCode(code) },
                    enabled = code.length == 6 && !submitting && !sending,
                    modifier = Modifier.weight(1f),
                ) {
                    if (submitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Text(stringResource(R.string.mail_2fa_submit))
                    }
                }
            }
            status?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = stringResource(R.string.mail_2fa_privacy),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MailDetailSheet(
    loadState: MailDetailLoadState,
    webmailUrl: String?,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onNeedsRenew: () -> Unit,
    onOpenWeb: (String, String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val webTitle = stringResource(R.string.mail_web_title)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.mail_detail_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            when (loadState) {
                MailDetailLoadState.Idle, MailDetailLoadState.Loading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(stringResource(R.string.mail_detail_loading))
                    }
                }

                is MailDetailLoadState.Error -> {
                    Text(
                        text = loadState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (loadState.sessionExpired) {
                            TextButton(onClick = onNeedsRenew) {
                                Text(stringResource(R.string.home_renew_action))
                            }
                        }
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.mail_detail_retry))
                        }
                    }
                }

                is MailDetailLoadState.Loaded -> {
                    MailDetailBody(
                        detail = loadState.detail,
                        webmailUrl = webmailUrl,
                        webTitle = webTitle,
                        onOpenWeb = onOpenWeb,
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun MailDetailBody(
    detail: MailDetail,
    webmailUrl: String?,
    webTitle: String,
    onOpenWeb: (String, String) -> Unit,
) {
    Text(
        text = detail.subject?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.mail_detail_no_subject),
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.SemiBold,
    )
    Text(
        text = detail.from.orEmpty(),
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
    )
    val meta = listOfNotNull(
        (detail.receivedAtEpochMillis ?: detail.sentAtEpochMillis)?.let {
            Dates.formatLocalDateTime(it)
        },
        detail.to?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.mail_detail_to, it) },
        detail.cc?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.mail_detail_cc, it) },
    ).joinToString(" · ")
    if (meta.isNotBlank()) {
        Text(
            text = meta,
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    HorizontalDivider(
        modifier = Modifier.padding(vertical = 6.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
    )

    Text(
        text = detail.bodyText?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.mail_detail_no_body),
        style = MaterialTheme.typography.bodyMedium,
        color = if (detail.bodyText.isNullOrBlank()) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    )

    if (detail.attachments.isNotEmpty()) {
        Text(
            text = stringResource(R.string.mail_detail_attachment),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 6.dp),
        )
        detail.attachments.forEach { attachment ->
            MailAttachmentRow(
                attachment = attachment,
                enabled = webmailUrl != null,
                onClick = {
                    webmailUrl?.let { onOpenWeb(it, webTitle) }
                },
            )
        }
    }

    if (webmailUrl != null) {
        OutlinedButton(
            onClick = { onOpenWeb(webmailUrl, webTitle) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.mail_detail_open_web))
        }
    }
}

@Composable
private fun MailAttachmentRow(
    attachment: MailAttachment,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.AttachFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = attachment.fileName ?: stringResource(R.string.mail_detail_attachment),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(
                formatFileSize(attachment.sizeBytes),
                attachment.contentType?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = stringResource(R.string.mail_attachment_open_web),
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}