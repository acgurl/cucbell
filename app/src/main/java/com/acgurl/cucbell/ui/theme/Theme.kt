package com.acgurl.cucbell.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF0E5A8A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD2E4FF),
    onPrimaryContainer = Color(0xFF001C36),
    secondary = Color(0xFF535F70),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7E3F7),
    onSecondaryContainer = Color(0xFF101C2B),
    tertiary = Color(0xFF6B5778),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF3DAFF),
    onTertiaryContainer = Color(0xFF251432),
    background = Color(0xFFF6F8FB),
    onBackground = Color(0xFF191C20),
    surface = Color(0xFFF6F8FB),
    onSurface = Color(0xFF191C20),
    surfaceVariant = Color(0xFFE1E8F0),
    onSurfaceVariant = Color(0xFF43474E),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEEF2F6),
    surfaceContainerHigh = Color(0xFFE5EBF2),
    surfaceContainerHighest = Color(0xFFDDE4ED),
    outline = Color(0xFF73777F),
    outlineVariant = Color(0xFFD0D9E3),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA0CAFF),
    onPrimary = Color(0xFF00325A),
    primaryContainer = Color(0xFF00487E),
    onPrimaryContainer = Color(0xFFD2E4FF),
    secondary = Color(0xFFBBC7DB),
    onSecondary = Color(0xFF253140),
    secondaryContainer = Color(0xFF3B4858),
    onSecondaryContainer = Color(0xFFD7E3F7),
    tertiary = Color(0xFFD6BEE4),
    onTertiary = Color(0xFF3B2948),
    tertiaryContainer = Color(0xFF523F5F),
    onTertiaryContainer = Color(0xFFF3DAFF),
    background = Color(0xFF0E1318),
    onBackground = Color(0xFFE1E2E8),
    surface = Color(0xFF0E1318),
    onSurface = Color(0xFFE1E2E8),
    surfaceVariant = Color(0xFF27313D),
    onSurfaceVariant = Color(0xFFC3C7CF),
    surfaceContainerLowest = Color(0xFF0A0E12),
    surfaceContainerLow = Color(0xFF161C23),
    surfaceContainer = Color(0xFF1D242E),
    surfaceContainerHigh = Color(0xFF252E3A),
    surfaceContainerHighest = Color(0xFF2F3846),
    outline = Color(0xFF8D9199),
    outlineVariant = Color(0xFF333E4B),
)

val BellShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

val BellTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.25).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    ),
)

/**
 * 课程块低饱和度高对比色板（8 组和谐配色，适配浅/深色主题）。
 */
data class CourseBlockTone(
    val container: Color,
    val onContainer: Color,
    val accent: Color,
)

private val LightCoursePalette = listOf(
    CourseBlockTone(Color(0xFFDBEAFE), Color(0xFF1E3A8A), Color(0xFF2563EB)),
    CourseBlockTone(Color(0xFFD1FAE5), Color(0xFF065F46), Color(0xFF059669)),
    CourseBlockTone(Color(0xFFEDE9FE), Color(0xFF4C1D95), Color(0xFF7C3AED)),
    CourseBlockTone(Color(0xFFFEF3C7), Color(0xFF78350F), Color(0xFFD97706)),
    CourseBlockTone(Color(0xFFFCE7F3), Color(0xFF831843), Color(0xFFDB2777)),
    CourseBlockTone(Color(0xFFE0F2FE), Color(0xFF0C4A6E), Color(0xFF0284C7)),
    CourseBlockTone(Color(0xFFFFEDD5), Color(0xFF7C2D12), Color(0xFFEA580C)),
    CourseBlockTone(Color(0xFFE2E8F0), Color(0xFF1E293B), Color(0xFF475569)),
)

private val DarkCoursePalette = listOf(
    CourseBlockTone(Color(0xFF1A365D), Color(0xFFBFDBFE), Color(0xFF60A5FA)),
    CourseBlockTone(Color(0xFF123C2F), Color(0xFFA7F3D0), Color(0xFF34D399)),
    CourseBlockTone(Color(0xFF2E1F54), Color(0xFFDDD6FE), Color(0xFFA78BFA)),
    CourseBlockTone(Color(0xFF422C10), Color(0xFFFDE68A), Color(0xFFFBBF24)),
    CourseBlockTone(Color(0xFF4C1832), Color(0xFFFBCFE8), Color(0xFFF472B6)),
    CourseBlockTone(Color(0xFF103850), Color(0xFFBAE6FD), Color(0xFF38BDF8)),
    CourseBlockTone(Color(0xFF482312), Color(0xFFFED7AA), Color(0xFFFB923C)),
    CourseBlockTone(Color(0xFF232D3B), Color(0xFFE2E8F0), Color(0xFF94A3B8)),
)

@Composable
fun courseBlockTone(key: String): CourseBlockTone {
    val palette = if (isSystemInDarkTheme()) DarkCoursePalette else LightCoursePalette
    val index = kotlin.math.abs(key.hashCode()) % palette.size
    return palette[index]
}

/**
 * Material 3 主题（设计 §8.2）：工具类极简风格，默认开启动态取色（可关），支持暗色主题。
 */
@Composable
fun CucBellTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = BellTypography,
        shapes = BellShapes,
        content = content,
    )
}
