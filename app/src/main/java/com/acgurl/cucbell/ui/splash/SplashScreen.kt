package com.acgurl.cucbell.ui.splash

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.acgurl.cucbell.R
import com.acgurl.cucbell.ui.BootViewModel
import kotlinx.coroutines.delay

/** 系统启动画面对「无背景图标」的渲染尺寸（官方规范）；logo 画布 108 单位里白盘半径 32.5。 */
private const val ICON_SIZE_DP = 288f
private const val DISC_RADIUS_DP = 32.5f / 108f * ICON_SIZE_DP

/** 入场：logo 上移让出标题位置，同时显现光晕与暗角。 */
private const val LOGO_RISE_DP = 40f
private const val NAME_GAP_DP = 20f
private const val INTRO_MILLIS = 700

/** 快门：匀速约 106°/s（三重对称，视觉上每 1.1s 一圈）。 */
private const val SPIN_MILLIS = 3600
private const val SPIN_RAMP = 0.12f

/** 退场：转子减速停稳 → 目标页在浮层下完成首帧 → 交叉淡出。 */
private const val SETTLE_MILLIS = 260
private const val EXIT_MILLIS = 320

private const val HINT_DELAY_MILLIS = 1400L
private const val HINT_FADE_MILLIS = 400

private val BrandBlue = Color(0xFF0E5A8A) // 与 @color/splash_background 一致
private val HaloBlue = Color(0xFF3D9BD8)
private val EdgeBlue = Color(0xFF062E48)

/**
 * 品牌启动浮层（盖在导航内容之上，整窗铺满）。
 *
 * 系统启动画面（`Theme.CUCBell`）是「品牌蓝底 + 整窗正中 288dp 的 logo」，本页第一帧与它逐像素重合，
 * 因此 `MainActivity` 在首帧画出后立即移除系统启动画面，交接处没有闪烁。
 * 随后三枚笔尖像相机快门一样旋转充当进度指示（不再另放转圈），标题随之淡入。
 *
 * 登录态判定完成后：转子减速停稳 → 目标页在浮层下完成首帧合成（这段主线程开销藏在静止画面后面）
 * → 浮层淡出，露出首页 / 登录页。
 *
 * @param onDecided 判定完成且品牌动效播完时调用：目标页随即在浮层下加载。
 * @param onExited 淡出结束时调用：浮层可以移除。
 */
@Composable
fun BrandSplash(
    onDecided: (Boolean) -> Unit,
    onExited: () -> Unit,
    viewModel: BootViewModel = viewModel(),
) {
    val decision by viewModel.decision.collectAsStateWithLifecycle()
    val rotor = remember { Animatable(0f) }
    val intro = remember { Animatable(0f) }
    val hint = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        intro.animateTo(1f, tween(INTRO_MILLIS, easing = LinearEasing))
    }
    LaunchedEffect(Unit) {
        delay(HINT_DELAY_MILLIS)
        hint.animateTo(1f, tween(HINT_FADE_MILLIS))
    }
    LaunchedEffect(decision) {
        if (decision is BootViewModel.Decision.Loading) {
            // 从系统启动画面的静止状态平滑加速，之后匀速
            rotor.animateTo(rotor.value + 360f, tween(SPIN_MILLIS, easing = easeInThenLinear(SPIN_RAMP)))
            while (true) {
                rotor.animateTo(rotor.value + 360f, tween(SPIN_MILLIS, easing = LinearEasing))
            }
        } else {
            // 判定很快时也要让品牌信息入场完成
            val remaining = ((1f - intro.value) * INTRO_MILLIS).toLong()
            if (remaining > 0L) delay(remaining)
            rotor.animateTo(rotor.value + settleDistance(SPIN_MILLIS, SPIN_RAMP), tween(SETTLE_MILLIS, easing = EaseOutQuad))
            onDecided(decision is BootViewModel.Decision.LoggedIn)
            // 等目标页的首帧合成并画出，再开始淡出，避免合成开销落在淡出过程中
            repeat(2) { withFrameNanos { } }
            exit.animateTo(1f, tween(EXIT_MILLIS, easing = LinearEasing))
            onExited()
        }
    }

    // 品牌信息入场：共用一条时间轴做分段缓动，任何时刻被判定打断都能自然收场
    fun segment(start: Float, end: Float): Float =
        FastOutSlowInEasing.transform(((intro.value - start) / (end - start)).coerceIn(0f, 1f))

    val density = LocalDensity.current
    val navBarInset = WindowInsets.navigationBars.getBottom(density)

    SplashSystemBars(lightIcons = exit.value < 0.5f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 1f - exit.value }
            .background(BrandBlue),
    ) {
        val rise = LOGO_RISE_DP * segment(0.06f, 0.78f)
        Canvas(Modifier.fillMaxSize()) {
            val appear = intro.value
            // logo 背后的柔光 + 四周压暗：第一帧与系统启动画面的纯色底重合，之后逐渐显出层次
            val logoCenter = Offset(size.center.x, size.center.y - rise.dp.toPx())
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(HaloBlue.copy(alpha = 0.36f * appear), HaloBlue.copy(alpha = 0f)),
                    center = logoCenter,
                    radius = size.minDimension * 0.62f,
                ),
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(EdgeBlue.copy(alpha = 0f), EdgeBlue.copy(alpha = 0.45f * appear)),
                    center = size.center,
                    radius = size.maxDimension * 0.75f,
                ),
            )
        }

        // logo 与标题按「圆盘下沿 + 间距」精确排布：logo 始终以整窗中心为基准，标题跟在圆盘下方
        Layout(
            contents = listOf(
                {
                    Box(Modifier.size(ICON_SIZE_DP.dp)) {
                        Image(
                            painter = painterResource(R.drawable.ic_splash_logo_base),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Image(
                            painter = painterResource(R.drawable.ic_splash_logo_rotor),
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { rotationZ = rotor.value },
                        )
                    }
                },
                {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp),
                            color = Color.White,
                            modifier = Modifier.graphicsLayer {
                                val appear = segment(0.25f, 0.8f)
                                alpha = appear
                                translationY = (1f - appear) * 14.dp.toPx()
                            },
                        )
                        Text(
                            text = stringResource(R.string.app_name_subtitle),
                            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.5.sp),
                            color = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .graphicsLayer {
                                    val appear = segment(0.42f, 1f)
                                    alpha = appear
                                    translationY = (1f - appear) * 10.dp.toPx()
                                },
                        )
                    }
                },
            ),
            modifier = Modifier.fillMaxSize(),
        ) { (logo, name), constraints ->
            // 子项用松约束测量：Layout 的 fillMaxSize 会把自身约束固定为整窗，
            // 原样传下去会把 logo 的 size(288.dp) 撑到整窗宽
            val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
            val logoPlaceable = logo.first().measure(childConstraints)
            val namePlaceable = name.first().measure(childConstraints)
            val centerX = constraints.maxWidth / 2
            val centerY = constraints.maxHeight / 2
            val risePx = rise.dp.roundToPx()
            layout(constraints.maxWidth, constraints.maxHeight) {
                logoPlaceable.placeRelative(centerX - logoPlaceable.width / 2, centerY - logoPlaceable.height / 2 - risePx)
                namePlaceable.placeRelative(
                    centerX - namePlaceable.width / 2,
                    centerY + DISC_RADIUS_DP.dp.roundToPx() + NAME_GAP_DP.dp.roundToPx() - risePx,
                )
            }
        }

        Text(
            text = stringResource(R.string.boot_checking),
            style = MaterialTheme.typography.bodySmall,
            color = Color.White.copy(alpha = 0.72f),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = with(density) { navBarInset.toDp() } + 40.dp)
                .graphicsLayer { alpha = hint.value },
        )
    }
}

/**
 * 从匀速旋转平滑减速到停止所转过的角度（梯形速度曲线的匀速段速度 × 时长 / 2）。
 */
private fun settleDistance(spinMillis: Int, ramp: Float): Float {
    val cruiseSpeed = 360f / (spinMillis * (1f - ramp / 2f)) // °/ms
    return cruiseSpeed * SETTLE_MILLIS / 2f
}

/** 匀减速曲线（位置 = v0·T/2，与 [settleDistance] 的假设一致）。 */
private val EaseOutQuad = Easing { t -> 1f - (1f - t) * (1f - t) }

/** 梯形速度曲线：前 [ramp] 段从静止匀加速，之后匀速。 */
private fun easeInThenLinear(ramp: Float) = Easing { t ->
    val speed = 1f / (1f - ramp / 2f)
    if (t < ramp) speed * t * t / (2f * ramp) else speed * (t - ramp / 2f)
}

/**
 * 蓝底上系统栏图标必须是浅色；淡出过半（内容页已露出）后切回当前主题对应的外观。
 */
@Composable
private fun SplashSystemBars(lightIcons: Boolean) {
    val activity = LocalActivity.current ?: return
    val view = LocalView.current
    val darkTheme = isSystemInDarkTheme()
    DisposableEffect(activity, view, lightIcons, darkTheme) {
        val controller = WindowInsetsControllerCompat(activity.window, view)
        controller.isAppearanceLightStatusBars = !lightIcons
        controller.isAppearanceLightNavigationBars = !lightIcons
        onDispose {
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
}
