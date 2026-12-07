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
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.acgurl.cucbell.ui.components.BellRenewBanner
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
    val state by viewModel.uiState.collectAsStateWithLifecycle()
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
internal fun QuickReauthDialog(
    state: QuickReauthState,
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
internal fun InetLoginContent(
    state: InetUiState,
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
                BellRenewBanner(
                    onRenew = onNeedsRenew,
                    message = "校外访问校园网需先续期统一认证",
                )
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
internal fun CaptchaBox(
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

