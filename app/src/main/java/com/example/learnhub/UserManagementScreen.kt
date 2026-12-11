package com.example.learnhub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.learnhub.data.UserEntity
import com.example.learnhub.ui.theme.*

@Composable
fun UserManagementScreen(
    users: List<UserEntity>,
    onUpdateRole: (Int, String) -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .padding(20.dp)
    ) {
        LearnHubTopBar(
            title = "User Management",
            subtitle = "${users.size} registered accounts",
            onBack = onBack
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (users.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = SurfaceTint,
                        border = BorderStroke(1.dp, OutlineBorder)
                    ) {
                        Text(
                            text = "No registered users found.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = NavyAbyss,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            }

            items(
                items = users,
                key = { it.id }
            ) { user ->
                var expanded by remember(user.id) {
                    mutableStateOf(false)
                }

                val avatarBg = when (user.role) {
                    "Admin" -> RoyalNavy
                    "Instructor", "Faculty" -> SteelBlue
                    else -> IceSky
                }
                val avatarFg = if (user.role in setOf("Admin", "Instructor", "Faculty")) PureWhite else NavyAbyss

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(avatarBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = user.name.firstOrNull()?.uppercase() ?: "U",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = avatarFg
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = user.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyAbyss
                                )
                                Text(
                                    text = user.email,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }

                            RolePillBadge(role = user.role)
                        }

                        HorizontalDivider(color = OutlineBorder)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Current Role: ${user.role}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                fontWeight = FontWeight.Medium
                            )

                            Box {
                                OutlinedButton(
                                    onClick = { expanded = true },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, SteelBlue),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = SurfaceTint,
                                        contentColor = RoyalNavy
                                    )
                                ) {
                                    Text("Change Role", fontWeight = FontWeight.SemiBold)
                                }

                                DropdownMenu(
                                    expanded = expanded,
                                    onDismissRequest = { expanded = false },
                                    containerColor = PureWhite
                                ) {
                                    listOf(
                                        "Student",
                                        "Instructor",
                                        "Faculty",
                                        "Admin"
                                    ).forEach { role ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = role,
                                                    fontWeight = if (role == user.role) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (role == user.role) RoyalNavy else NavyAbyss
                                                )
                                            },
                                            onClick = {
                                                onUpdateRole(user.id, role)
                                                expanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
