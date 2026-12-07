package com.acgurl.cucbell.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.acgurl.cucbell.ui.theme.BellMotion
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/* ───────────────────────────── 入场编排 ───────────────────────────── */

/**
 * 已经播过入场动画的 key。列表项滚出屏幕再滚回来时不该重播，
 * 也不该在来回切 Tab 时反复抖动，所以用进程级集合记住播过的 key。
 */
private object BellEntranceLedger {
    private const val CAPACITY = 800
    private val played = LinkedHashSet<String>()

    /** 返回 true 表示这是首次出现，需要播放入场。 */
    fun claim(key: String): Boolean = synchronized(played) {
        // 已存在时刷新它在集合中的位置（LinkedHashSet 的 add 不会移动旧元素），
        // 避免常用项在容量淘汰时被当成最旧条目清掉、下次回到列表又重播动画
        if (played.remove(key)) {
            played.add(key)
            return@synchronized false
        }
        if (played.size >= CAPACITY) played.remove(played.first())
        played.add(key)
        true
    }
}

/**
 * 入场：淡入 + 自下而上升 [offsetY]，按 [index] 错峰。
 *
 * @param key 传了就会记住「播过」，同一个 key 只会入场一次；不传则每次进入组合都播。
 */
@Composable
fun Modifier.bellEntrance(
    index: Int = 0,
    key: String? = null,
    offsetY: Dp = 20.dp,
    durationMillis: Int = BellMotion.ENTRANCE,
): Modifier {
    val shouldPlay = remember(key) { key == null || BellEntranceLedger.claim(key) }
    val progress = remember { Animatable(if (shouldPlay) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (!shouldPlay) return@LaunchedEffect
        delay(index.coerceIn(0, 14) * BellMotion.STAGGER)
        progress.animateTo(1f, tween(durationMillis, easing = BellMotion.EmphasizedDecelerate))
    }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * offsetY.toPx()
    }
}

/* ───────────────────────────── 按压反馈 ───────────────────────────── */

/**
 * 按压回弹：按下时整体缩到 [pressedScale]，松手弹回。
 *
 * 只观察指针、不消费事件，所以和 `clickable` / `Surface(onClick)` 叠用不会抢点击。
 */
@Composable
fun Modifier.bellPressable(
    enabled: Boolean = true,
    pressedScale: Float = 0.972f,
): Modifier {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = BellMotion.press(),
        label = "press",
    )
    return this
        .pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                pressed = true
                try {
                    // 只跟按下那根手指：别的手指碰到屏幕上不该让按压状态一直挂着
                    while (awaitPointerEvent().changes.any { it.id == down.id && it.pressed }) {
                        // 手指还在屏幕上，继续按住
                    }
                } finally {
                    pressed = false
                }
            }
        }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
}

/* ───────────────────────────── 骨架屏 ───────────────────────────── */

/** 骨架占位块：底色 + 一道缓慢扫过的高光。 */
@Composable
fun BellSkeleton(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    val transition = rememberInfiniteTransition(label = "skeleton")
    val sweep by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1250, easing = LinearEasing)),
        label = "sweep",
    )
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                drawRect(base)
                val w = size.width
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            highlight.copy(alpha = 0f),
                            highlight,
                            highlight.copy(alpha = 0f),
                        ),
                        start = Offset((sweep - 0.6f) * w, 0f),
                        end = Offset((sweep + 0.6f) * w, 0f),
                    ),
                )
            },
    )
}

/* ───────────────────────────── 文本切换 ───────────────────────────── */

/**
 * 文案变化时上下滑动切换（数字、状态词、倒计时都用它）。
 * 宽度变化交给外层的 `animateContentSize()`，这里只管垂直方向的进出。
 */
@Composable
fun BellAnimatedText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    AnimatedContent(
        targetState = text,
        transitionSpec = {
            (
                slideInVertically(tween(BellMotion.MEDIUM, easing = BellMotion.EmphasizedDecelerate)) {
                    it / 2
                } + fadeIn(tween(BellMotion.SHORT))
                ) togetherWith (
                slideOutVertically(tween(BellMotion.SHORT, easing = BellMotion.EmphasizedAccelerate)) {
                    -it / 2
                } + fadeOut(tween(BellMotion.SHORT))
                ) using SizeTransform(clip = false)
        },
        modifier = modifier,
        label = "text",
    ) { value ->
        Text(text = value, style = style, color = color)
    }
}

/* ───────────────────────────── Hero 容器 ───────────────────────────── */

/**
 * 焦点卡片的统一质感：渐变底 + 两团缓慢游移的柔光 + 一道斜向高光。
 *
 * 全 App 的「当前这节课 / 校园码 / 余额 / GPA / 图书馆」都用它，形成一个记忆点，
 * 也把焦点卡和普通列表卡在视觉重量上拉开。
 */
@Composable
fun BellHeroSurface(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    glowColor: Color = MaterialTheme.colorScheme.primary,
    shape: Shape = RoundedCornerShape(24.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val transition = rememberInfiniteTransition(label = "hero")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing)),
        label = "phase",
    )
    // 顶部提亮、底部略沉：让容器有受光方向，而不是一块平涂色
    val topTint = containerColor.copy(alpha = 0.5f).compositeOver(Color.White.copy(alpha = 0.14f))
    val bottomTint = containerColor.copy(alpha = 0.9f).compositeOver(glowColor.copy(alpha = 0.10f))

    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        modifier = modifier
            .fillMaxWidth()
            .bellPressable(enabled = onClick != null),
        shape = shape,
        color = Color.Transparent,
        contentColor = contentColor,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .drawBehind {
                    drawRect(
                        brush = Brush.verticalGradient(listOf(topTint, containerColor, bottomTint)),
                    )
                    val w = size.width
                    val h = size.height
                    val angle = phase * 2f * Math.PI.toFloat()
                    // 两团柔光沿椭圆轨道缓慢游移
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(glowColor.copy(alpha = 0.20f), glowColor.copy(alpha = 0f)),
                            center = Offset(
                                w * (0.82f + 0.08f * cos(angle)),
                                h * (0.14f + 0.10f * sin(angle)),
                            ),
                            radius = w * 0.62f,
                        ),
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0f)),
                            center = Offset(
                                w * (0.10f + 0.07f * cos(angle + 2.1f)),
                                h * (0.92f + 0.08f * sin(angle + 2.1f)),
                            ),
                            radius = w * 0.52f,
                        ),
                    )
                    // 右下角一道斜向高光
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0f),
                                Color.White.copy(alpha = 0.07f),
                                Color.White.copy(alpha = 0f),
                            ),
                            start = Offset(w * 0.45f, h * 1.2f),
                            end = Offset(w * 1.15f, -h * 0.2f),
                        ),
                    )
                },
        ) {
            Column(content = content)
        }
    }
}

/** 进度条：数值变化时用弹簧补间，而不是瞬间跳变。 */
@Composable
fun bellAnimatedProgress(target: Float): Float {
    val value by animateFloatAsState(
        targetValue = target.coerceIn(0f, 1f),
        animationSpec = BellMotion.smooth(),
        label = "progress",
    )
    return value
}

/* ───────────────────────────── 顶栏动作 ───────────────────────────── */

/**
 * 顶栏刷新按钮：点击后图标持续旋转（而不是换成转圈），刷新结束减速停回原位。
 *
 * 全 App 的「刷新」都走这一个组件，手感一致。
 */
@Composable
fun BellRefreshAction(
    refreshing: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    // 角度一路累加，刷新结束时从当前角度平滑滑到下一个整圈，不会跳回 0°
    val angle = remember { Animatable(0f) }
    LaunchedEffect(refreshing) {
        if (refreshing) {
            angle.animateTo(angle.value + 1080f, tween(1080, easing = LinearEasing))
            while (true) {
                angle.animateTo(angle.value + 360f, tween(900, easing = LinearEasing))
            }
        } else {
            val rest = angle.value % 360f
            if (rest != 0f) {
                angle.animateTo(angle.value + (360f - rest), BellMotion.decelerate(BellMotion.LONG))
            }
        }
    }
    val iconTint by animateColorAsState(
        targetValue = if (refreshing) MaterialTheme.colorScheme.primary else tint,
        animationSpec = tween(BellMotion.MEDIUM),
        label = "refreshTint",
    )
    IconButton(onClick = onClick, enabled = !refreshing, modifier = modifier) {
        Icon(
            imageVector = Icons.Default.Refresh,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.graphicsLayer { rotationZ = angle.value % 360f },
        )
    }
}

/* ───────────────────────────── 状态反馈 ───────────────────────────── */

/** 图标在状态切换时的轻微弹跳（用于标星、Tab 图标）。 */
@Composable
fun Modifier.bellBounce(active: Boolean, amplitude: Float = 0.16f): Modifier {
    val scale by animateFloatAsState(
        targetValue = if (active) 1f + amplitude else 1f,
        animationSpec = BellMotion.bouncy(),
        label = "bounce",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}
