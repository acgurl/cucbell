package com.acgurl.cucbell.ui.campus

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.CardNormalizer
import com.acgurl.cucbell.parsing.IdentityQrInfo
import com.acgurl.cucbell.parsing.IdentityQrScene
import com.acgurl.cucbell.ui.components.BellAnimatedText
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.BellRefreshAction
import com.acgurl.cucbell.ui.components.BellSectionHeader
import com.acgurl.cucbell.ui.components.bellAnimatedProgress
import com.acgurl.cucbell.ui.components.tabular
import com.acgurl.cucbell.ui.theme.BellMotion
import kotlin.math.ceil

/**
 * 校园身份二维码（校园码）全屏页：
 * - 进入自动调亮屏幕并保持常亮，退出/销毁无条件恢复原亮度与常亮状态；
 * - 强制纯白静区容器 + `FilterQuality.None` 最近邻缩放，确保闸机/食堂/校医院扫码枪识别率；
 * - 15 秒有效期倒计时并在前台自动静默续码，断网/过期明确提示防误扫。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusQrScreen(
    onBack: () -> Unit,
    onOpenCard: () -> Unit,
    onNeedsRenew: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CampusQrViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var boostBrightness by rememberSaveable { mutableStateOf(true) }
    val originalBrightness = remember(activity) {
        activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }

    DisposableEffect(activity) {
        val window = activity?.window
        val hadKeepScreenOn =
            ((window?.attributes?.flags ?: 0) and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (window != null) {
                val attrs = window.attributes
                attrs.screenBrightness = originalBrightness
                window.attributes = attrs
                if (!hadKeepScreenOn) {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    LaunchedEffect(activity, boostBrightness, originalBrightness) {
        val window = activity?.window ?: return@LaunchedEffect
        val attrs = window.attributes
        attrs.screenBrightness = if (boostBrightness) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
        } else {
            originalBrightness
        }
        window.attributes = attrs
    }

    LifecycleResumeEffect(Unit) {
        viewModel.setScreenActive(true)
        onPauseOrDispose {
            viewModel.setScreenActive(false)
        }
    }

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
                            text = stringResource(R.string.campus_qr_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = state.info?.helpDesc?.takeIf { it.isNotBlank() } ?: "门禁 · 食堂 · 就医",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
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
                    IconButton(onClick = { boostBrightness = !boostBrightness }) {
                        Icon(
                            imageVector = if (boostBrightness) {
                                Icons.Default.BrightnessHigh
                            } else {
                                Icons.Default.BrightnessMedium
                            },
                            contentDescription = stringResource(
                                if (boostBrightness) {
                                    R.string.campus_qr_brightness_on
                                } else {
                                    R.string.campus_qr_brightness_off
                                },
                            ),
                            tint = if (boostBrightness) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    BellRefreshAction(
                        refreshing = state.isLoading || state.isRefreshing,
                        contentDescription = stringResource(R.string.campus_qr_refresh),
                        onClick = { viewModel.refresh(forcePageRefresh = true) },
                    )
                },
            )
        },
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { viewModel.refresh(forcePageRefresh = true) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (state.sessionExpired) {
                    item(key = "qr_renew_banner") {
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

                if (!state.errorMessage.isNullOrBlank()) {
                    item(key = "qr_error_banner") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = { viewModel.refresh(forcePageRefresh = true) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text(text = "重试", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }

                item(key = "qr_pass_card") {
                    CampusQrPassCard(
                        state = state,
                        onSelectScene = viewModel::selectScene,
                        onRefreshQr = { viewModel.refresh(forcePageRefresh = false) },
                    )
                }

                item(key = "qr_usage_card") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BellSectionHeader(
                            title = "适用场景",
                            accentColor = MaterialTheme.colorScheme.primary,
                        )
                        CampusQrUsageCard(
                            info = state.info,
                            activeScene = state.activeScene,
                        )
                    }
                }

                state.cardBalance?.let { balance ->
                    item(key = "qr_card_balance_shortcut") {
                        BellCard(
                            onClick = onOpenCard,
                            shape = RoundedCornerShape(18.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 56.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    shape = CircleShape,
                                    modifier = Modifier.size(36.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.CreditCard,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "校园卡余额",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "¥ ${CardNormalizer.formatYuan(balance)}",
                                        style = MaterialTheme.typography.titleMedium.tabular(),
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                                Text(
                                    text = "查看账单",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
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

@Composable
private fun CampusQrPassCard(
    state: CampusQrViewModel.CampusQrUiState,
    onSelectScene: (String) -> Unit,
    onRefreshQr: () -> Unit,
) {
    val user = state.info?.user
    val scenes = state.info?.scenes.orEmpty()
    val imageBitmap = remember(state.qrBitmap) { state.qrBitmap?.asImageBitmap() }
    val validMillis = (state.validTimeSec.coerceAtLeast(1) * 1000L).toFloat()
    val progress = (state.remainingMillis / validMillis).coerceIn(0f, 1f)
    val remainingSec = ceil(state.remainingMillis / 1000.0).toInt().coerceAtLeast(0)
    val isExpired = imageBitmap != null && state.remainingMillis <= 0L && !state.isLoading && !state.isRefreshing

    BellCard(shape = RoundedCornerShape(24.dp)) {
        // 顶部身份信息头
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = user?.name?.takeIf { it.isNotBlank() } ?: "中国传媒大学校园码",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    user?.category?.takeIf { it.isNotBlank() }?.let { category ->
                        BellPill(
                            text = category,
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    user?.studentId?.takeIf { it.isNotBlank() }?.let { sid ->
                        Text(
                            text = sid,
                            style = MaterialTheme.typography.titleSmall.tabular(),
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        )
                    }
                }
                user?.org?.takeIf { it.isNotBlank() }?.let { org ->
                    Text(
                        text = org,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (scenes.size > 1) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    items(scenes, key = { it.id ?: it.name.orEmpty() }) { scene ->
                        val id = scene.id
                        FilterChip(
                            selected = id != null && id == state.selectedSceneId,
                            onClick = { if (id != null) onSelectScene(id) },
                            label = { Text(scene.name ?: scene.type ?: "默认场景") },
                        )
                    }
                }
            } else {
                val sceneLabel = state.activeScene?.name?.takeIf { it.isNotBlank() } ?: "通行·消费·就医"
                BellPill(
                    text = sceneLabel,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.QrCode2,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                    },
                )
            }

            // 强制纯白静区（上游 PNG 为无静区 400x400 矩阵图）+ FilterQuality.None 锐利渲染
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .widthIn(max = 260.dp)
                    .aspectRatio(1f),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(onClick = onRefreshQr)
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (imageBitmap != null) {
                        // 换码时新旧二维码交叉淡入，避免整块闪白影响扫码枪识别
                        AnimatedContent(
                            targetState = imageBitmap,
                            transitionSpec = {
                                fadeIn(tween(BellMotion.MEDIUM, easing = BellMotion.EmphasizedDecelerate)) togetherWith
                                    fadeOut(tween(BellMotion.SHORT))
                            },
                            label = "qr",
                        ) { bitmap ->
                            Image(
                                bitmap = bitmap,
                                contentDescription = "校园身份动态二维码",
                                filterQuality = FilterQuality.None,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }

                    if (state.isLoading && imageBitmap == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                            Text(
                                text = "正在生成校园码…",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF43474E),
                            )
                        }
                    } else if (imageBitmap == null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCode2,
                                contentDescription = null,
                                tint = Color(0xFF73777F),
                                modifier = Modifier.size(44.dp),
                            )
                            Text(
                                text = if (state.sessionExpired) "会话已过期，请先续期" else "点击刷新校园码",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF43474E),
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else if (isExpired) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.9f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    tint = Color(0xFF0E5A8A),
                                    modifier = Modifier.size(32.dp),
                                )
                                Text(
                                    text = "二维码已过期\n点击立即刷新",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF191C20),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val targetProgress = when {
                    state.isLoading || state.isRefreshing -> progress.coerceAtLeast(0.08f)
                    imageBitmap == null -> 0f
                    else -> progress
                }
                val animatedProgress = bellAnimatedProgress(targetProgress)
                LinearProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val statusText = when {
                        state.isLoading -> "正在获取动态码…"
                        state.isRefreshing -> "正在刷新动态码…"
                        state.sessionExpired -> "统一认证会话已过期"
                        imageBitmap == null -> "未获取动态码"
                        remainingSec > 0 -> "${remainingSec}s 后自动刷新"
                        else -> "已过期，点击二维码刷新"
                    }
                    // 倒计时秒数用上下滑动切换，而不是每 15 秒一次整行跳变
                    BellAnimatedText(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = if (isExpired || state.sessionExpired) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 18.dp),
                    )
                    Text(
                        text = "点击二维码可手动刷新",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CampusQrUsageCard(
    info: IdentityQrInfo?,
    activeScene: IdentityQrScene?,
) {
    val lines = activeScene?.descriptions?.takeIf { it.isNotEmpty() }
        ?: listOfNotNull(info?.configDesc?.takeIf { it.isNotBlank() }).takeIf { it.isNotEmpty() }
        ?: DEFAULT_USAGE_ITEMS

    BellCard {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            lines.forEachIndexed { index, text ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = usageIconFor(text),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (index < lines.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 46.dp, end = 16.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }
            }
        }
    }
}

private fun usageIconFor(text: String): ImageVector = when {
    text.contains("门") || text.contains("通行") || text.contains("图书馆") -> Icons.Default.DoorFront
    text.contains("食堂") || text.contains("消费") || text.contains("餐") -> Icons.Default.Restaurant
    text.contains("医院") || text.contains("就医") || text.contains("挂号") -> Icons.Default.LocalHospital
    else -> Icons.Default.VerifiedUser
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private val DEFAULT_USAGE_ITEMS = listOf(
    "可用于学校大门、宿舍楼及图书馆门禁通行",
    "可用于学校食堂消费",
    "可用于校医院挂号就医",
)
