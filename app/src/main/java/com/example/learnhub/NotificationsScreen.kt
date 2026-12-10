package com.example.learnhub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun NotificationsScreen(
    announcements: List<AnnouncementEntity>,
    onMarkAsRead: (Int) -> Unit,
    onMarkAllAsRead: () -> Unit,
    onDelete: (Int) -> Unit,
    onBack: () -> Unit
) {
    var showUnreadOnly by remember {
        mutableStateOf(false)
    }

    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a", Locale.getDefault())
    }

    val unreadCount = remember(announcements) {
        announcements.count { !it.isRead }
    }

    val hasUnread = unreadCount > 0

    val filteredAnnouncements = remember(announcements, showUnreadOnly) {
        if (showUnreadOnly) {
            announcements.filter { !it.isRead }
        } else {
            announcements
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .padding(20.dp)
    ) {
        LearnHubTopBar(
            title = "Notifications",
            subtitle = if (hasUnread) "$unreadCount unread updates" else "All caught up",
            onBack = onBack
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = if (!showUnreadOnly) RoyalNavy else PureWhite,
                border = BorderStroke(1.dp, if (!showUnreadOnly) RoyalNavy else OutlineBorder),
                onClick = { showUnreadOnly = false }
            ) {
                Text(
                    text = "All (${announcements.size})",
                    color = if (!showUnreadOnly) PureWhite else TextSecondary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }

            Surface(
                shape = RoundedCornerShape(50),
                color = if (showUnreadOnly) RoyalNavy else PureWhite,
                border = BorderStroke(1.dp, if (showUnreadOnly) RoyalNavy else OutlineBorder),
                onClick = { showUnreadOnly = true }
            ) {
                Text(
                    text = "Unread ($unreadCount)",
                    color = if (showUnreadOnly) PureWhite else TextSecondary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }

            Spacer(modifier = Modifier.weight(1f))

            TextButton(
                onClick = onMarkAllAsRead,
                enabled = hasUnread,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = SteelBlue,
                    disabledContentColor = MistBlue.copy(alpha = 0.6f)
                )
            ) {
                Text("Mark All Read", fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (filteredAnnouncements.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = SurfaceTint,
                border = BorderStroke(1.dp, OutlineBorder)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (showUnreadOnly) {
                            "No unread announcements."
                        } else {
                            "No announcements available."
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = NavyAbyss
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Course announcements and reminders will appear here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(
                    items = filteredAnnouncements,
                    key = { it.id },
                    contentType = { "announcement" }
                ) { announcement ->
                    val isUnread = !announcement.isRead

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = if (isUnread) SurfaceTint else PureWhite,
                        border = BorderStroke(
                            width = if (isUnread) 1.5.dp else 1.dp,
                            color = if (isUnread) SteelBlue else OutlineBorder
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isUnread) {
                                    Surface(
                                        color = RoyalNavy,
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = "NEW",
                                            color = IceSky,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                } else {
                                    Surface(
                                        color = CardSlateLight,
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = "READ",
                                            color = TextSecondary,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                val formattedDate = remember(announcement.date, dateFormatter) {
                                    Instant.ofEpochMilli(announcement.date)
                                        .atZone(ZoneId.systemDefault())
                                        .format(dateFormatter)
                                }

                                Text(
                                    text = formattedDate,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }

                            Text(
                                text = announcement.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = NavyAbyss
                            )

                            Text(
                                text = announcement.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )

                            if (announcement.courseTitle.isNotBlank()) {
                                Surface(
                                    color = IceSky.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "Course: ${announcement.courseTitle}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RoyalNavy,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isUnread) {
                                    Surface(
                                        color = RoyalNavy,
                                        shape = RoundedCornerShape(10.dp),
                                        onClick = { onMarkAsRead(announcement.id) }
                                    ) {
                                        Text(
                                            text = "Mark as Read",
                                            color = PureWhite,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                        )
                                    }
                                }

                                TextButton(
                                    onClick = { onDelete(announcement.id) },
                                    colors = ButtonDefaults.textButtonColors(
                                        contentColor = DangerRed
                                    )
                                ) {
                                    Text("Delete", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
