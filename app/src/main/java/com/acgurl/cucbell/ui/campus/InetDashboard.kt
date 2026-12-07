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

@Composable
internal fun InetDashboardContent(
    state: InetUiState,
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
                            text = stringResource(R.string.ui_inet_001),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onRefreshAll,
                            enabled = !state.refreshing,
                        ) {
                            Text(stringResource(R.string.ui_inet_002))
                        }
                    }
                }
            }
        }

        if (state.casNeedsRenew) {
            item(key = "inet_dash_renew") {
                BellRenewBanner(onRenew = onNeedsRenew)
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
                            Text(stringResource(R.string.ui_card_002))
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
                        label = { Text(stringResource(tab.labelRes)) },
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
                                title = stringResource(R.string.ui_inet_003),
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
                                title = stringResource(R.string.ui_inet_004),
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
                                                    text = pkg.name ?: stringResource(R.string.ui_inet_005),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium,
                                                )
                                                val sub = listOfNotNull(
                                                    pkg.productName,
                                                    pkg.expireAt?.let { stringResource(R.string.ui_inet_006, it) },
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
                            title = stringResource(R.string.ui_inet_007),
                            count = devices.size,
                            accentColor = MaterialTheme.colorScheme.secondary,
                        )
                        if (devices.isEmpty()) {
                            BellCard {
                                BellEmptyState(
                                    icon = Icons.Default.Devices,
                                    title = stringResource(R.string.ui_inet_008),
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
                            BellSectionHeader(title = stringResource(R.string.ui_inet_009))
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
                    item(key = "inet_account_loading") { LoadingRow(stringResource(R.string.ui_inet_010)) }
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
                    item(key = "inet_detail_loading") { LoadingRow(stringResource(R.string.ui_inet_011)) }
                } else if (state.detailLogs.isEmpty()) {
                    item(key = "inet_detail_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.History,
                                title = stringResource(R.string.ui_inet_012),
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
                    item(key = "inet_auth_loading") { LoadingRow(stringResource(R.string.ui_inet_013)) }
                } else if (state.authLogs.isEmpty()) {
                    item(key = "inet_auth_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.History,
                                title = stringResource(R.string.ui_inet_014),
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
                    item(key = "inet_pay_loading") { LoadingRow(stringResource(R.string.ui_inet_015)) }
                } else if (state.payLogs.isEmpty()) {
                    item(key = "inet_pay_empty") {
                        BellCard {
                            BellEmptyState(
                                icon = Icons.Default.Receipt,
                                title = stringResource(R.string.ui_inet_016),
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

