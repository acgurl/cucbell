package com.acgurl.cucbell.ui.campus

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.InetAuthLogItem
import com.acgurl.cucbell.parsing.InetDetailLogItem
import com.acgurl.cucbell.parsing.InetMacAuthData
import com.acgurl.cucbell.parsing.InetOnlineDevice
import com.acgurl.cucbell.parsing.InetPackageItem
import com.acgurl.cucbell.parsing.InetPayLogItem
import com.acgurl.cucbell.parsing.InetProduct
import com.acgurl.cucbell.parsing.InetSuspensionData
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellEmptyState
import com.acgurl.cucbell.ui.components.BellHeroSurface
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.util.Dates

/**
 * 深澜校园网流量查询页：
 * - 未登录态：原生账密 + 图形验证码 + 短信二次验证表单 + 网页登录兜底入口；
 * - 已登录态：Hero 流量卡 + 概览（套餐包/在线设备/计费说明）/ 上网明细 / 缴费记录。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InetScreen(
    onBack: () -> Unit,
    onOpenWebLogin: () -> Unit,
    onNeedsRenew: () -> Unit,
    viewModel: InetViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    var showLogoutDialog by remember { mutableStateOf(false) }
    val showDashboard = state.loggedIn || (state.home != null && state.hasSavedCredentials && !state.forceFullLogin)

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.campus_inet_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        if (showDashboard && state.updatedAt != null) {
                            Text(
                                text = "更新于 ${Dates.formatLocalDateTime(state.updatedAt!!)}",
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                        )
                    }
                },
                actions = {
                    if (showDashboard) {
                        BellRefreshAction(
                            refreshing = state.refreshing,
                            contentDescription = "刷新校园网流量",
                            onClick = viewModel::refreshAll,
                        )
                        IconButton(onClick = { showLogoutDialog = true }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "退出校园网",
                            )
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        if (!showDashboard) {
            InetLoginContent(
                state = state,
                onRefreshCaptcha = viewModel::refreshCaptcha,
                onSubmitLogin = viewModel::submitLogin,
                onOpenWebLogin = {
                    viewModel.onWebLoginReturned()
                    onOpenWebLogin()
                },
                onNeedsRenew = onNeedsRenew,
                onClearError = viewModel::clearError,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )
        } else {
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = viewModel::refreshAll,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                InetDashboardContent(
                    state = state,
                    onSelectTab = viewModel::selectTab,
                    onLoadMoreLogs = viewModel::loadMoreLogs,
                    onRefreshAll = viewModel::refreshAll,
                    onNeedsRenew = onNeedsRenew,
                    onClearError = viewModel::clearError,
                )
            }
        }
    }

    state.quickReauth?.let { quick ->
        QuickReauthDialog(
            state = quick,
            onRefreshCaptcha = viewModel::refreshQuickReauthCaptcha,
            onSubmit = viewModel::submitQuickReauthCaptcha,
            onSwitchToFullLogin = viewModel::switchToFullLoginFromQuickReauth,
            onDismiss = viewModel::dismissQuickReauth,
        )
    }

    state.smsRequired?.let { sms ->
        var smsCode by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = viewModel::cancelSms,
            title = { Text("短信二次验证") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = sms.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = smsCode,
                        onValueChange = { smsCode = it },
                        label = { Text("短信验证码") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.submitSms(smsCode) },
                    enabled = !state.submittingLogin && smsCode.isNotBlank(),
                ) {
                    Text("验证并登录")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelSms) {
                    Text("取消")
                }
            },
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text("退出校园网登录") },
            text = { Text("将清理校园网会话 Cookie 并清除本机加密保存的校园网密码，不影响统一身份认证与课表同步。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLogoutDialog = false
                        viewModel.logoutInet()
                    },
                ) {
                    Text("退出校园网", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun QuickReauthDialog(
    state: InetViewModel.QuickReauthState,
    onRefreshCaptcha: () -> Unit,
    onSubmit: (String) -> Unit,
    onSwitchToFullLogin: () -> Unit,
    onDismiss: () -> Unit,
) {
    var verifyCode by remember(state.challenge) { mutableStateOf("") }

    // 提交失败后服务端会换发新的验证码图片，清空已输入的旧码避免直接再提交一次
    LaunchedEffect(state.captchaBitmap) { verifyCode = "" }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("校园网会话续期") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "已使用本机加密保存的账号 ${state.savedUsername}，请输入图形验证码以完成自动刷新。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!state.errorMessage.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = verifyCode,
                        onValueChange = { verifyCode = it },
                        label = { Text("图形验证码") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { onSubmit(verifyCode) }),
                        modifier = Modifier.weight(1f),
                    )
                    CaptchaBox(
                        bitmap = state.captchaBitmap,
                        loading = state.loadingCaptcha,
                        onClick = onRefreshCaptcha,
                    )
                }
                TextButton(
                    onClick = onSwitchToFullLogin,
                    enabled = !state.submitting,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Text("切换账号 / 重输密码")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubmit(verifyCode) },
                enabled = !state.submitting && verifyCode.isNotBlank(),
            ) {
                if (state.submitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
                Text("验证并刷新")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.submitting,
            ) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun InetLoginContent(
    state: InetViewModel.InetUiState,
    onRefreshCaptcha: () -> Unit,
    onSubmitLogin: (String, String, String, Boolean) -> Unit,
    onOpenWebLogin: () -> Unit,
    onNeedsRenew: () -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var verifyCode by remember { mutableStateOf("") }
    var rememberPassword by rememberSaveable { mutableStateOf(true) }
    var passwordVisible by remember { mutableStateOf(false) }

    val preferredUsername = state.savedUsername?.takeIf { it.isNotBlank() } ?: state.defaultUsername
    LaunchedEffect(preferredUsername) {
        if (username.isBlank() && preferredUsername.isNotBlank()) {
            username = preferredUsername
        }
    }
    // 提交失败后服务端会换发新的验证码图片，清空已输入的旧码避免直接再提交一次
    LaunchedEffect(state.captchaBitmap) { verifyCode = "" }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.casNeedsRenew) {
            item(key = "inet_cas_renew") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(imageVector = Icons.Default.Warning, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "校外访问校园网需先续期统一认证",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onNeedsRenew) {
                            Text(stringResource(R.string.home_renew_action))
                        }
                    }
                }
            }
        }

        if (!state.errorMessage.isNullOrBlank()) {
            item(key = "inet_login_err") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onClearError) {
                            Text("知道了")
                        }
                    }
                }
            }
        }

        item(key = "inet_login_card") {
            BellCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Wifi,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text(
                                text = "登录深澜校园网自助平台",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "密码经 RSA 加密提交至 inet.cuc.edu.cn，可选本机硬件加密保存",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("学工号 / 校园网账号") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("校园网密码") },
                        singleLine = true,
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) {
                                        Icons.Default.VisibilityOff
                                    } else {
                                        Icons.Default.Visibility
                                    },
                                    contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = if (state.challengeCaptchaRequired) ImeAction.Next else ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!state.challengeCaptchaRequired) {
                                    onSubmitLogin(username, password, verifyCode, rememberPassword)
                                }
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (state.challengeCaptchaRequired) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedTextField(
                                value = verifyCode,
                                onValueChange = { verifyCode = it },
                                label = { Text("图形验证码") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = { onSubmitLogin(username, password, verifyCode, rememberPassword) },
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            CaptchaBox(
                                bitmap = state.captchaBitmap,
                                loading = state.loadingChallenge,
                                onClick = onRefreshCaptcha,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .toggleable(
                                value = rememberPassword,
                                role = Role.Switch,
                                onValueChange = { rememberPassword = it },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "记住校园网密码",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "使用 Android Keystore 本机硬件加密存储，Cookie 失效时自动或快捷续期",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = rememberPassword,
                            onCheckedChange = null,
                        )
                    }

                    Button(
                        onClick = { onSubmitLogin(username, password, verifyCode, rememberPassword) },
                        enabled = !state.submittingLogin && !state.loadingChallenge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        if (state.submittingLogin) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text("登录校园网")
                    }

                    OutlinedButton(
                        onClick = onOpenWebLogin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Public,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("使用网页登录（兜底）")
                    }
                }
            }
        }

        item(key = "inet_login_tip") {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(
                    0.5.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "校外网络会自动经学校网关转发，若提示需统一认证请先在首页或上方横幅完成续期；开启「记住校园网密码」后，Cookie 过期时将在查询时自动尝试续期（若需图形验证码则弹出快捷验证）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CaptchaBox(
    bitmap: Bitmap?,
    loading: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .width(120.dp)
            .height(54.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            when {
                loading -> CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
                bitmap != null -> Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "点击刷新图形验证码",
                    contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize(),
                )
                else -> Text(
                    text = "点击加载",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun InetDashboardContent(
    state: InetViewModel.InetUiState,
    onSelectTab: (InetTab) -> Unit,
    onLoadMoreLogs: () -> Unit,
    onRefreshAll: () -> Unit,
    onNeedsRenew: () -> Unit,
    onClearError: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!state.loggedIn && state.hasSavedCredentials) {
            item(key = "inet_dash_reauth_hint") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Wifi,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "校园网会话已过期，当前展示上次缓存",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onRefreshAll,
                            enabled = !state.refreshing,
                        ) {
                            Text("立即续期")
                        }
                    }
                }
            }
        }

        if (state.casNeedsRenew) {
            item(key = "inet_dash_renew") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(imageVector = Icons.Default.Warning, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.home_renew_banner),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onNeedsRenew) {
                            Text(stringResource(R.string.home_renew_action))
                        }
                    }
                }
            }
        }

        if (!state.errorMessage.isNullOrBlank()) {
            item(key = "inet_dash_err") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onClearError) {
                            Text("知道了")
                        }
                    }
                }
            }
        }

        item(key = "inet_hero") {
            InetHeroCard(state = state)
        }

        item(key = "inet_tabs") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InetTab.entries.forEach { tab ->
                    FilterChip(
                        selected = state.activeTab == tab,
                        onClick = { onSelectTab(tab) },
                        label = { Text(tab.label) },
                    )
                }
            }
        }
        when (state.activeTab) {
            InetTab.OVERVIEW -> {
                val home = state.home
                val products = home?.products.orEmpty()
                if (products.isNotEmpty()) {
                    item(key = "inet_products") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BellSectionHeader(
                                title = "产品与流量包",
                                count = products.size,
                                accentColor = MaterialTheme.colorScheme.primary,
                            )
                            products.forEachIndexed { idx, prod ->
                                InetProductCard(product = prod)
                                if (idx < products.lastIndex) {
                                    Spacer(modifier = Modifier.height(4.dp))
                                }
                            }
                        }
                    }
                }

                val centerPackages = state.center?.packages.orEmpty()
                if (products.all { it.packages.isEmpty() } && centerPackages.isNotEmpty()) {
                    item(key = "inet_center_packages") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BellSectionHeader(
                                title = "已购流量包",
                                count = centerPackages.size,
                                accentColor = MaterialTheme.colorScheme.primary,
                            )
                            BellCard {
                                Column {
                                    centerPackages.forEachIndexed { idx, pkg ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp),
                                            ) {
                                                Text(
                                                    text = pkg.name ?: "流量包",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                                val sub = listOfNotNull(
                                                    pkg.productName,
                                                    pkg.expireAt?.let { "到期 $it" },
                                                ).joinToString(" · ")
                                                if (sub.isNotBlank()) {
                                                    Text(
                                                        text = sub,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = pkg.remainingTraffic ?: "--",
                                                style = MaterialTheme.typography.titleSmall.tabular(),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                        if (idx < centerPackages.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                                thickness = 0.5.dp,
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val devices = home?.onlineDevices.orEmpty()
                item(key = "inet_devices") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BellSectionHeader(
                            title = "当前在线设备",
                            count = devices.size,
                            accentColor = MaterialTheme.colorScheme.secondary,
                        )
                        if (devices.isEmpty()) {
                            BellCard {
                                BellEmptyState(
                                    icon = Icons.Default.Devices,
                                    title = "当前没有在线设备",
                                )
                            }
                        } else {
                            BellCard {
                                Column {
                                    devices.forEachIndexed { idx, dev ->
                                        OnlineDeviceRow(device = dev)
                                        if (idx < devices.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                                thickness = 0.5.dp,
                                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val billingText = home?.billingExplanation ?: state.packages?.notice
                if (!billingText.isNullOrBlank()) {
                    item(key = "inet_billing_note") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            BellSectionHeader(title = "计费与连接说明")
                            BellCard {
                                Text(
                                    text = billingText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp),
                                )
                            }
                        }
                    }
                }

                if (state.loadingAccount && state.macAuth == null && state.suspension == null) {
                    item(key = "inet_account_loading") { LoadingRow("正在加载无感知认证与报停状态…") }
                }

                state.macAuth?.let { macAuth ->
                    item(key = "inet_mac_auth") {
                        MacAuthSection(macAuth = macAuth)
                    }
                }

                state.suspension?.let { suspension ->
                    item(key = "inet_suspension") {
                        SuspensionSection(suspension = suspension)
                    }
                }
            }

            InetTab.DETAIL_LOGS -> {
                if (state.loadingLogs && state.detailLogs.isEmpty()) {
                    item(key = "inet_detail_loading") { LoadingRow("正在加载上网明细…") }
                } else if (state.detailLogs.isEmpty()) {
                    item(key = "inet_detail_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.History,
                                title = "暂无上网明细记录",
                            )
                        }
                    }
                } else {
                    item(key = "inet_detail_list") {
                        BellCard {
                            Column {
                                state.detailLogs.forEachIndexed { idx, item ->
                                    DetailLogRow(item)
                                    if (idx < state.detailLogs.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            thickness = 0.5.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (state.detailPage < state.detailTotalPages) {
                        item(key = "inet_detail_more") {
                            LoadMoreButton(
                                loaded = state.detailLogs.size,
                                total = state.detailTotal,
                                loadingMore = state.loadingMoreLogs,
                                onClick = onLoadMoreLogs,
                            )
                        }
                    }
                }
            }

            InetTab.AUTH_LOGS -> {
                if (state.loadingLogs && state.authLogs.isEmpty()) {
                    item(key = "inet_auth_loading") { LoadingRow("正在加载认证日志…") }
                } else if (state.authLogs.isEmpty()) {
                    item(key = "inet_auth_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.History,
                                title = "暂无认证日志",
                            )
                        }
                    }
                } else {
                    item(key = "inet_auth_list") {
                        BellCard {
                            Column {
                                state.authLogs.forEachIndexed { idx, item ->
                                    AuthLogRow(item)
                                    if (idx < state.authLogs.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            thickness = 0.5.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (state.authPage < state.authTotalPages) {
                        item(key = "inet_auth_more") {
                            LoadMoreButton(
                                loaded = state.authLogs.size,
                                total = state.authTotal,
                                loadingMore = state.loadingMoreLogs,
                                onClick = onLoadMoreLogs,
                            )
                        }
                    }
                }
            }

            InetTab.PAY_LOGS -> {
                if (state.loadingLogs && state.payLogs.isEmpty()) {
                    item(key = "inet_pay_loading") { LoadingRow("正在加载缴费记录…") }
                } else if (state.payLogs.isEmpty()) {
                    item(key = "inet_pay_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.Receipt,
                                title = "暂无缴费记录",
                            )
                        }
                    }
                } else {
                    item(key = "inet_pay_list") {
                        BellCard {
                            Column {
                                state.payLogs.forEachIndexed { idx, item ->
                                    PayLogRow(item)
                                    if (idx < state.payLogs.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            thickness = 0.5.dp,
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (state.payPage < state.payTotalPages) {
                        item(key = "inet_pay_more") {
                            LoadMoreButton(
                                loaded = state.payLogs.size,
                                total = state.payTotal,
                                loadingMore = state.loadingMoreLogs,
                                onClick = onLoadMoreLogs,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InetHeroCard(state: InetViewModel.InetUiState) {
    val account = state.home?.account
    val center = state.center
    val pkgSummary = state.packages

    val traffic = account?.availableTraffic ?: pkgSummary?.remainingTraffic ?: "--"
    val status = account?.status ?: center?.accountStatus ?: "正常"
    val onlineCount = account?.onlineCount ?: pkgSummary?.onlineCount ?: state.home?.onlineDevices?.size ?: 0
    val maxOnline = pkgSummary?.maxOnline
    val onlineLabel = if (maxOnline != null) {
        "在线 $onlineCount / $maxOnline 台"
    } else {
        "在线 $onlineCount 台"
    }

    BellHeroSurface(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        glowColor = MaterialTheme.colorScheme.secondary,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Wifi,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "校园网总可用流量",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                BellPill(
                    text = status,
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                )
            }

            Text(
                text = traffic,
                style = MaterialTheme.typography.headlineMedium.tabular().copy(
                    fontSize = 32.sp,
                    lineHeight = 38.sp,
                ),
                fontWeight = FontWeight.Bold,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val userTitle = listOfNotNull(
                    account?.name ?: center?.name,
                    account?.studentId ?: center?.studentId,
                ).joinToString(" · ")
                if (userTitle.isNotBlank()) {
                    BellPill(
                        text = userTitle,
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                BellPill(
                    text = onlineLabel,
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                account?.macAuthEnabled?.let { enabled ->
                    BellPill(
                        text = if (enabled) "无感知认证已开" else "无感知认证已关",
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                (pkgSummary?.productGroup ?: center?.group)?.takeIf { it.isNotBlank() }?.let { group ->
                    BellPill(
                        text = group,
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                center?.settlementDate?.let { date ->
                    BellPill(
                        text = "结算日 $date",
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun InetProductCard(product: InetProduct) {
    BellCard {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = product.name ?: "校园网产品",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val meta = listOfNotNull(
                        product.policy,
                        product.settlementDate?.let { "结算日 $it" },
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                product.usedTraffic?.let { used ->
                    BellPill(
                        text = "已用 $used",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (product.packages.isNotEmpty()) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    product.packages.forEach { pkg ->
                        PackageProgressRow(pkg = pkg)
                    }
                }
            }
        }
    }
}

@Composable
private fun PackageProgressRow(pkg: InetPackageItem) {
    val progress = when {
        pkg.percent != null -> (pkg.percent / 100.0).toFloat().coerceIn(0f, 1f)
        pkg.remainingTrafficBytes != null && pkg.totalTrafficBytes != null && pkg.totalTrafficBytes > 0L ->
            (pkg.remainingTrafficBytes.toFloat() / pkg.totalTrafficBytes.toFloat()).coerceIn(0f, 1f)
        else -> null
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = pkg.name ?: "流量包",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(pkg.remainingTraffic ?: "--")
                    pkg.totalTraffic?.let { append(" / $it") }
                },
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp)),
            )
        }
        val sub = listOfNotNull(
            pkg.expireAt?.let { "到期 $it" },
            pkg.price,
            pkg.percent?.let { "剩余 ${"%.1f".format(it)}%" },
        ).joinToString(" · ")
        if (sub.isNotBlank()) {
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun OnlineDeviceRow(device: InetOnlineDevice) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 58.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = device.remark?.takeIf { it.isNotBlank() } ?: device.ip ?: "在线设备",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            val meta = listOfNotNull(
                device.ip?.takeIf { it != device.remark },
                device.mac,
                device.productName,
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
            device.onlineAt?.let {
                Text(
                    text = "上线：$it",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        device.usedTraffic?.let { traffic ->
            BellPill(
                text = traffic,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun DetailLogRow(item: InetDetailLogItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = "${item.onlineAt ?: "--"} → ${item.offlineAt ?: "在线"}",
                style = MaterialTheme.typography.bodyMedium.tabular(),
                fontWeight = FontWeight.Medium,
            )
            val sub = listOfNotNull(item.os, item.ip, item.mac, item.productName).joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = item.usedTraffic ?: "--",
                style = MaterialTheme.typography.titleSmall.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            item.duration?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PayLogRow(item: InetPayLogItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = item.type ?: "校园网缴费",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            val sub = listOfNotNull(item.payMethod, item.time).joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = item.amount ?: "--",
                style = MaterialTheme.typography.titleSmall.tabular(),
                fontWeight = FontWeight.SemiBold,
            )
            item.status?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AuthLogRow(item: InetAuthLogItem) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = item.time ?: "--",
                style = MaterialTheme.typography.bodyMedium.tabular(),
                fontWeight = FontWeight.Medium,
            )
            val sub = listOfNotNull(item.ip, item.mac, item.reason).joinToString(" · ")
            if (sub.isNotBlank()) {
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        item.result?.let { result ->
            BellPill(
                text = result,
                containerColor = if (result.contains("成功")) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.errorContainer
                },
                contentColor = if (result.contains("成功")) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                },
            )
        }
    }
}

/** 无感知认证（只读）：开关状态 + 已绑定设备，不提供锁定/解锁。 */
@Composable
private fun MacAuthSection(macAuth: InetMacAuthData) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BellSectionHeader(
            title = "无感知认证",
            count = macAuth.devices.size.takeIf { it > 0 },
            accentColor = MaterialTheme.colorScheme.secondary,
        )
        BellCard {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "免认证上网",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    BellPill(
                        text = when (macAuth.enabled) {
                            true -> "已开启"
                            false -> "已关闭"
                            null -> "未知"
                        },
                        containerColor = if (macAuth.enabled == true) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (macAuth.enabled == true) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                if (macAuth.devices.isEmpty()) {
                    Text(
                        text = "尚未绑定设备",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                } else {
                    macAuth.devices.forEachIndexed { idx, dev ->
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = dev.name ?: "未命名设备",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                val sub = listOfNotNull(dev.mac, dev.addedAt).joinToString(" · ")
                                if (sub.isNotBlank()) {
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            dev.locked?.let { locked ->
                                BellPill(
                                    text = if (locked) "已锁定" else "未锁定",
                                    containerColor = if (locked) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    contentColor = if (locked) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 报停状态与历史记录（只读）。 */
@Composable
private fun SuspensionSection(suspension: InetSuspensionData) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BellSectionHeader(
            title = "报停状态",
            count = suspension.records.size.takeIf { it > 0 },
            accentColor = MaterialTheme.colorScheme.tertiary,
        )
        BellCard {
            Column {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = suspension.status ?: "未获取到报停状态",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    suspension.description?.let { desc ->
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                suspension.records.forEach { record ->
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = listOfNotNull(record.stoppedAt, record.resumedAt)
                                    .joinToString(" → ")
                                    .ifBlank { "--" },
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                fontWeight = FontWeight.Medium,
                            )
                            record.duration?.let { duration ->
                                Text(
                                    text = "时长 $duration",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        record.status?.let { status ->
                            BellPill(
                                text = status,
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadingRow(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.5.dp,
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LoadMoreButton(
    loaded: Int,
    total: Int,
    loadingMore: Boolean,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = !loadingMore,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
    ) {
        if (loadingMore) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text("加载更多（$loaded/$total）")
    }
}
