package com.example.ui.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.LocalExtendedColors
import com.example.ui.theme.SpotifySecondaryButton
import com.example.ui.theme.spotifyCardColors
import com.example.ui.theme.spotifyCardElevation
import com.example.ui.theme.spotifySwitchColors

@Composable
fun LockScreenNotificationCard(
    ongoingNotificationEnabled: Boolean,
    isServiceRunning: Boolean,
    hasActiveTrack: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleServiceNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extendedColors = LocalExtendedColors.current
    val statusColor = if (isServiceRunning) {
        extendedColors.statusGranted
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("lockscreen_notification_card"),
        shape = RoundedCornerShape(8.dp),
        colors = spotifyCardColors(),
        elevation = spotifyCardElevation(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = extendedColors.greenTextOrIcon,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.section_lockscreen_notif),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Switch(
                    checked = ongoingNotificationEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = spotifySwitchColors(),
                    modifier = Modifier.testTag("ongoing_notification_switch"),
                )
            }

            Text(
                text = stringResource(R.string.lockscreen_notif_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(color = extendedColors.divider)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = statusColor.copy(alpha = 0.16f),
                    modifier = Modifier.testTag("foreground_service_status_pill"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusColor),
                        )
                        Text(
                            text = if (isServiceRunning) {
                                stringResource(R.string.service_status_active)
                            } else {
                                stringResource(R.string.service_status_standby)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                        )
                    }
                }

                SpotifySecondaryButton(
                    onClick = onToggleServiceNow,
                    enabled = isServiceRunning || (ongoingNotificationEnabled && hasActiveTrack),
                    modifier = Modifier.testTag("toggle_service_now_button"),
                ) {
                    Icon(
                        imageVector = if (isServiceRunning) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isServiceRunning) {
                            stringResource(R.string.action_stop_service)
                        } else {
                            stringResource(R.string.action_start_service)
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}
