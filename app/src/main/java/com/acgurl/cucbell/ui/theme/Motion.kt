package com.acgurl.cucbell.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween

/**
 * 全局动效令牌。
 *
 * 曲线取自 Material 3 Expressive 的运动规范：进场用减速曲线（先快后慢，落位不拖泥带水），
 * 退场用加速曲线，状态切换用标准曲线；位置/尺寸类变化一律走弹簧，避免线性补间的生硬感。
 * 全 App 只从这里取时长与曲线，保证同一种动作在任何页面看起来是同一个手感。
 */
object BellMotion {

    /** 短促反馈：按压、勾选、图标点按。 */
    const val SHORT = 150

    /** 常规状态切换：展开、淡入淡出、数值刷新。 */
    const val MEDIUM = 260

    /** 页面级转场与列表项落位。 */
    const val LONG = 400

    /** 整页入场的编排总时长（内部按 index 错峰）。 */
    const val ENTRANCE = 620

    /** 列表项错峰间隔（毫秒）。 */
    const val STAGGER = 42L

    val Emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val StandardDecelerate: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)
    val Linear: Easing = LinearEasing

    fun <T> emphasized(durationMillis: Int = MEDIUM): FiniteAnimationSpec<T> =
        tween(durationMillis, easing = Emphasized)

    fun <T> decelerate(durationMillis: Int = MEDIUM): FiniteAnimationSpec<T> =
        tween(durationMillis, easing = EmphasizedDecelerate)

    fun <T> accelerate(durationMillis: Int = SHORT): FiniteAnimationSpec<T> =
        tween(durationMillis, easing = EmphasizedAccelerate)

    /** 位置/尺寸类变化的默认弹簧：几乎不过冲。 */
    fun <T> smooth(): FiniteAnimationSpec<T> =
        spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy)

    /** 需要一点回弹的表情动作：选中、打星、指示器。 */
    fun <T> bouncy(): FiniteAnimationSpec<T> =
        spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioMediumBouncy)

    /** 按压缩放：响应要快，回弹要轻。 */
    fun <T> press(): FiniteAnimationSpec<T> =
        spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioNoBouncy)
}
