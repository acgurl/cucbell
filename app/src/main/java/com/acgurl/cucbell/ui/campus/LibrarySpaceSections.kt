package com.acgurl.cucbell.ui.campus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.acgurl.cucbell.R
import com.acgurl.cucbell.parsing.LibrarySpaceAvailability
import com.acgurl.cucbell.parsing.LibrarySpaceBlacklistPage
import com.acgurl.cucbell.parsing.LibrarySpaceBreachPage
import com.acgurl.cucbell.parsing.LibrarySpaceReservation
import com.acgurl.cucbell.parsing.LibrarySpaceReservationPage
import com.acgurl.cucbell.parsing.LibrarySpaceRoom
import com.acgurl.cucbell.ui.components.BellCard
import com.acgurl.cucbell.ui.components.BellPill
import com.acgurl.cucbell.ui.components.tabular

@Composable
internal fun SpaceStatusPill(status: Int?, label: String?) {
    val text = label ?: return
    val (container, content) = when (status) {
        0, 3, 4 -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        1 -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        5 -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        -2, -3, -4 -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
    BellPill(text = text, containerColor = container, contentColor = content)
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
private fun ItemDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    )
}

/** 「今日可预约空间」卡片：列出当日有可约时段的房间。 */
@Composable
internal fun SpaceAvailabilityCard(
    availability: LibrarySpaceAvailability?,
    errorText: String?,
) {
    val rooms = availability?.rooms.orEmpty()
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            SectionTitle(
                text = if (rooms.isEmpty()) {
                    stringResource(R.string.ui_library_049)
                } else {
                    stringResource(R.string.ui_library_050, rooms.size)
                },
            )
            when {
                errorText != null -> EmptyHint(errorText)
                rooms.isEmpty() -> EmptyHint(stringResource(R.string.ui_library_051))
                else -> rooms.forEachIndexed { index, room ->
                    SpaceRoomRow(room = room)
                    if (index < rooms.lastIndex) ItemDivider()
                }
            }
        }
    }
}

@Composable
private fun SpaceRoomRow(room: LibrarySpaceRoom) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = room.name.ifBlank { stringResource(R.string.ui_library_071) },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            room.capacity?.takeIf { it > 0 }?.let { cap ->
                BellPill(
                    text = stringResource(R.string.ui_library_053, cap),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        val place = listOfNotNull(room.venueName, room.roomTypeName, room.floor, room.address)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        if (place.isNotBlank()) {
            Text(
                text = place,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val slots = room.freeSlots
            .mapNotNull { slot -> listOfNotNull(slot.start, slot.end).takeIf { it.size == 2 }?.joinToString("-") }
            .take(4)
            .joinToString("、")
        if (slots.isNotBlank()) {
            Text(
                text = stringResource(R.string.ui_library_052, slots),
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 「我的空间预约」卡片。 */
@Composable
internal fun SpaceReservationCard(page: LibrarySpaceReservationPage?) {
    val items = page?.items.orEmpty()
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            SectionTitle(
                text = if (page == null) {
                    stringResource(R.string.ui_library_054)
                } else {
                    stringResource(R.string.ui_library_055, page.total)
                },
            )
            if (items.isEmpty()) {
                EmptyHint(stringResource(R.string.ui_library_056))
            } else {
                items.forEachIndexed { index, item ->
                    SpaceReservationRow(item)
                    if (index < items.lastIndex) ItemDivider()
                }
            }
        }
    }
}

@Composable
private fun SpaceReservationRow(item: LibrarySpaceReservation) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = listOfNotNull(item.roomName, item.seatNo).joinToString(" · ")
                    .ifBlank { stringResource(R.string.ui_library_071) },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            SpaceStatusPill(status = item.status, label = item.statusLabel)
        }
        val timeText = listOfNotNull(item.date, item.timeRange).joinToString(" ")
        if (timeText.isNotBlank()) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.bodySmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item.signStatus?.takeIf { it.isNotBlank() }?.let { sign ->
            Text(
                text = stringResource(R.string.ui_library_065, sign),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val names = item.participants.mapNotNull { it.name }.filter { it.isNotBlank() }
        if (names.isNotEmpty()) {
            Text(
                text = stringResource(R.string.ui_library_066, names.joinToString("、")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 「空间违约记录」卡片。 */
@Composable
internal fun SpaceBreachCard(page: LibrarySpaceBreachPage?) {
    val items = page?.items.orEmpty()
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            SectionTitle(
                text = if (page == null) {
                    stringResource(R.string.ui_library_057)
                } else {
                    stringResource(R.string.ui_library_058, page.total)
                },
            )
            if (items.isEmpty()) {
                EmptyHint(stringResource(R.string.ui_library_059))
            } else {
                items.forEachIndexed { index, item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = listOfNotNull(item.roomName, item.date, item.timeRange)
                                .joinToString(" · ")
                                .ifBlank { stringResource(R.string.ui_library_057) },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        item.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                            Text(
                                text = stringResource(R.string.ui_library_035, reason),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (index < items.lastIndex) ItemDivider()
                }
            }
        }
    }
}

/** 「黑名单记录」卡片。 */
@Composable
internal fun SpaceBlacklistCard(page: LibrarySpaceBlacklistPage?) {
    val items = page?.items.orEmpty()
    BellCard {
        Column(modifier = Modifier.padding(vertical = 4.dp)) {
            SectionTitle(
                text = if (page == null) {
                    stringResource(R.string.ui_library_060)
                } else {
                    stringResource(R.string.ui_library_070, page.total)
                },
            )
            if (items.isEmpty()) {
                EmptyHint(stringResource(R.string.ui_library_061))
            } else {
                items.forEachIndexed { index, item ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.ui_library_067,
                                item.endDate ?: stringResource(R.string.ui_library_068),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        item.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                            Text(
                                text = stringResource(R.string.ui_library_035, reason),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (index < items.lastIndex) ItemDivider()
                }
            }
        }
    }
}
