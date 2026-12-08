package com.v2ray.ang.ui.mobile.main.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.extension.toSpeedString
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.ui.mobile.compose.colorPing
import com.v2ray.ang.ui.mobile.main.MainAction
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Home tab: connection status, one grouped card with the live details (server, duration, upload,
 * download, status, Smart Connect) and a speed test card.
 * The connect button itself lives in the bottom bar, so it is always reachable.
 */
@Composable
fun MainHomeTab(
    isRunning: Boolean,
    statusText: String,
    serverName: String?,
    serverHost: String?,
    serverIsGroup: Boolean,
    connectedAtMs: Long,
    totalUp: Long,
    totalDown: Long,
    speedUp: Long,
    speedDown: Long,
    smartConnectEnabled: Boolean,
    bottomPadding: Dp,
    onOpenConfigs: () -> Unit,
    onAction: (MainAction) -> Unit,
    modifier: Modifier = Modifier
) {
    var showLiveSpeed by rememberSaveable { mutableStateOf(true) }
    var showSmartInfo by remember { mutableStateOf(false) }

    // Ticking clock for the connection duration.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isRunning, connectedAtMs) {
        while (isRunning && connectedAtMs > 0L) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val durationText = if (isRunning && connectedAtMs > 0L) {
        formatDuration(((now - connectedAtMs) / 1000).coerceAtLeast(0L))
    } else {
        "--:--"
    }

    // Address of the server. It is looked up off the main thread and shown as the status.
    val serverIp by produceState<String?>(initialValue = null, serverHost, serverIsGroup) {
        value = if (serverIsGroup || serverHost.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                try {
                    InetAddress.getByName(serverHost).hostAddress
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    val (flag, plainName) = splitFlag(serverName.orEmpty())

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 4.dp)
        )

        // Status card
        val heroBrush: Brush = if (isRunning) {
            Brush.linearGradient(
                listOf(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.secondaryContainer
                )
            )
        } else {
            SolidColor(MaterialTheme.colorScheme.surfaceContainerHigh)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(brush = heroBrush)
                .padding(horizontal = 20.dp, vertical = 22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(if (isRunning) colorPing else MaterialTheme.colorScheme.outline)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(
                        if (isRunning) R.string.connection_connected_tv else R.string.connection_not_connected
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Details card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
        ) {
            HomeRow(
                iconRes = R.drawable.ic_server_24dp,
                tileColor = MaterialTheme.colorScheme.secondaryContainer,
                iconColor = MaterialTheme.colorScheme.secondary,
                label = stringResource(R.string.home_server),
                value = buildString {
                    if (flag != null) append(flag).append(' ')
                    append(plainName.ifBlank { "-" })
                },
                onClick = onOpenConfigs,
                trailing = {
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right_24dp),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            )
            HomeDivider()
            HomeRow(
                iconRes = R.drawable.ic_clock_24dp,
                tileColor = MaterialTheme.colorScheme.primaryContainer,
                iconColor = MaterialTheme.colorScheme.primary,
                label = stringResource(R.string.home_duration),
                value = durationText
            )
            HomeDivider()
            HomeRow(
                iconRes = R.drawable.ic_arrow_up_24dp,
                tileColor = MaterialTheme.colorScheme.tertiaryContainer,
                iconColor = MaterialTheme.colorScheme.tertiary,
                label = stringResource(R.string.home_upload),
                value = totalUp.toTrafficString(),
                subValue = if (showLiveSpeed && isRunning) speedUp.toSpeedString() else null
            )
            HomeDivider()
            HomeRow(
                iconRes = R.drawable.ic_arrow_down_24dp,
                tileColor = MaterialTheme.colorScheme.primaryContainer,
                iconColor = MaterialTheme.colorScheme.primary,
                label = stringResource(R.string.home_download),
                value = totalDown.toTrafficString(),
                subValue = if (showLiveSpeed && isRunning) speedDown.toSpeedString() else null
            )
            HomeDivider()
            HomeRow(
                iconRes = R.drawable.ic_globe_24dp,
                tileColor = MaterialTheme.colorScheme.secondaryContainer,
                iconColor = MaterialTheme.colorScheme.secondary,
                label = stringResource(R.string.home_status),
                value = when {
                    serverIsGroup -> "Auto"
                    serverIp != null -> buildString {
                        if (flag != null) append(flag).append(' ')
                        append(serverIp)
                    }
                    else -> "-"
                }
            )
            HomeDivider()
            HomeRow(
                iconRes = R.drawable.ic_flash_on_24dp,
                tileColor = MaterialTheme.colorScheme.primaryContainer,
                iconColor = MaterialTheme.colorScheme.primary,
                label = stringResource(R.string.smart_connect_title),
                value = null,
                labelTrailing = {
                    Icon(
                        painter = painterResource(R.drawable.ic_info_24dp),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .size(16.dp)
                            .clickable { showSmartInfo = true }
                    )
                },
                trailing = {
                    Switch(
                        checked = smartConnectEnabled,
                        onCheckedChange = { onAction(MainAction.SetSmartConnect(it)) }
                    )
                }
            )
        }

        // Speed test card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
        ) {
            HomeRow(
                iconRes = R.drawable.ic_speed_24dp,
                tileColor = MaterialTheme.colorScheme.tertiaryContainer,
                iconColor = MaterialTheme.colorScheme.tertiary,
                label = stringResource(R.string.home_speed_test),
                value = null,
                trailing = {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (isRunning) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                            .clickable(enabled = isRunning) { onAction(MainAction.TestCurrentServer) }
                            .padding(horizontal = 18.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.home_speed_test_run),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isRunning) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
            HomeDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showLiveSpeed = !showLiveSpeed }
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(checked = showLiveSpeed, onCheckedChange = { showLiveSpeed = it })
                Text(
                    text = stringResource(R.string.home_live_speed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }

    if (showSmartInfo) {
        AlertDialog(
            onDismissRequest = { showSmartInfo = false },
            title = { Text(stringResource(R.string.smart_connect_title)) },
            text = { Text(stringResource(R.string.smart_connect_desc)) },
            confirmButton = {
                TextButton(onClick = { showSmartInfo = false }) {
                    Text(stringResource(R.string.probe_notice_ok))
                }
            }
        )
    }
}

@Composable
private fun HomeDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 64.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

/** One iOS-style row: a coloured icon tile, a label, an optional value and an optional trailing control. */
@Composable
private fun HomeRow(
    @DrawableRes iconRes: Int,
    tileColor: Color,
    iconColor: Color,
    label: String,
    value: String?,
    modifier: Modifier = Modifier,
    subValue: String? = null,
    onClick: (() -> Unit)? = null,
    labelTrailing: @Composable (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(tileColor),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            labelTrailing?.invoke()
        }
        if (value != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 190.dp)
                )
                if (subValue != null) {
                    Text(
                        text = subValue,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        if (trailing != null) {
            if (value != null) Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/** Splits a leading country flag emoji (two regional indicator symbols) from a config name. */
private fun splitFlag(name: String): Pair<String?, String> {
    val s = name.trim()
    if (s.length >= 4) {
        val first = s.codePointAt(0)
        if (first in 0x1F1E6..0x1F1FF) {
            val firstLen = Character.charCount(first)
            val second = s.codePointAt(firstLen)
            if (second in 0x1F1E6..0x1F1FF) {
                val end = firstLen + Character.charCount(second)
                return s.substring(0, end) to s.substring(end).trim()
            }
        }
    }
    return null to s
}
