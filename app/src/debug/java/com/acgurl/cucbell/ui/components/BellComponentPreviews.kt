package com.acgurl.cucbell.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.acgurl.cucbell.ui.theme.CucBellTheme

/**
 * 共享组件的 Compose 预览（仅 debug 源集，不进入 release 编译）。
 * 用最少的组合覆盖卡片 / 胶囊 / KPI / 空态 / 骨架屏五类高频组件。
 */
@Preview(name = "Bell components · light", showBackground = true, widthDp = 360)
@Composable
private fun BellComponentsLightPreview() {
    CucBellTheme(dynamicColor = false) {
        BellComponentGallery()
    }
}

@Preview(name = "Bell components · dark", showBackground = true, widthDp = 360, uiMode = 0x20)
@Composable
private fun BellComponentsDarkPreview() {
    CucBellTheme(dynamicColor = false, darkTheme = true) {
        BellComponentGallery()
    }
}

@Preview(name = "Bell components · 200% font", showBackground = true, widthDp = 360, fontScale = 2f)
@Composable
private fun BellComponentsLargeFontPreview() {
    CucBellTheme(dynamicColor = false) {
        BellComponentGallery()
    }
}

@Composable
private fun BellComponentGallery() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BellCard {
            Text(
                text = "BellCard",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(16.dp),
            )
        }
        BellPill(
            text = "调",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        )
        BellKpiTile(
            title = "今日课程",
            value = "4",
            subtitle = "2 门已结束",
            icon = Icons.Default.School,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            accentColor = MaterialTheme.colorScheme.primary,
        )
        BellEmptyState(
            icon = Icons.Default.Warning,
            title = "暂无数据",
            subtitle = "下拉刷新或稍后再试",
        )
        BellSkeleton(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .padding(horizontal = 4.dp),
        )
    }
}