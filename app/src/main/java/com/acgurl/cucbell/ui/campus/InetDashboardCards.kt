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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InetHeroCard(state: InetUiState) {
    val account = state.home?.account
    val center = state.center
    val pkgSummary = state.packages

    val traffic = account?.availableTraffic ?: pkgSummary?.remainingTraffic ?: "--"
    val status = account?.status ?: center?.accountStatus ?: stringResource(R.string.ui_campus_011)
    val onlineCount = account?.onlineCount ?: pkgSummary?.onlineCount ?: state.home?.onlineDevices?.size ?: 0
    val maxOnline = pkgSummary?.maxOnline
    val onlineLabel = if (maxOnline != null) {
        stringResource(R.string.ui_inet_dashboard_001, onlineCount, maxOnline)
    } else {
        stringResource(R.string.ui_inet_dashboard_002, onlineCount)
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
                        text = stringResource(R.string.ui_inet_dashboard_003),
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
                        text = if (enabled) stringResource(R.string.ui_inet_dashboard_004) else stringResource(R.string.ui_inet_dashboard_005),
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
                        text = stringResource(R.string.ui_inet_dashboard_006, date),
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
internal fun InetProductCard(product: InetProduct) {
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
                        text = product.name ?: stringResource(R.string.ui_inet_dashboard_007),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val meta = listOfNotNull(
                        product.policy,
                        product.settlementDate?.let { stringResource(R.string.ui_inet_dashboard_006, it) },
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
                        text = stringResource(R.string.ui_inet_dashboard_008, used),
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
internal fun PackageProgressRow(pkg: InetPackageItem) {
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
                text = pkg.name ?: stringResource(R.string.ui_inet_005),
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
            pkg.expireAt?.let { stringResource(R.string.ui_inet_006, it) },
            pkg.price,
            pkg.percent?.let { stringResource(R.string.ui_inet_dashboard_009, "%.1f".format(it)) },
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
internal fun OnlineDeviceRow(device: InetOnlineDevice) {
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
                text = device.remark?.takeIf { it.isNotBlank() } ?: device.ip ?: stringResource(R.string.ui_inet_dashboard_010),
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
                    text = stringResource(R.string.ui_inet_dashboard_011, it),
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

