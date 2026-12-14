package com.example.learnhub.admin.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.learnhub.ui.theme.DangerRed
import com.example.learnhub.ui.theme.HeroNavyGradient
import com.example.learnhub.ui.theme.IceSky
import com.example.learnhub.ui.theme.NavyAbyss
import com.example.learnhub.ui.theme.OutlineBorder
import com.example.learnhub.ui.theme.PureWhite
import com.example.learnhub.ui.theme.RoyalNavy
import com.example.learnhub.ui.theme.SteelBlue
import com.example.learnhub.ui.theme.SuccessGreen
import com.example.learnhub.ui.theme.TextSecondary
import java.util.Locale

@Composable
fun AdminDashboardSection(
    uiState: AdminWorkspaceUiState,
    onSelectDateRange: (Int) -> Unit,
    onSelectSection: (AdminSection) -> Unit
) {
    val m = uiState.dashboardMetrics

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = RoyalNavy
        ) {
            Column(
                modifier = Modifier
                    .background(HeroNavyGradient)
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Roshani LMS • Operations Summary",
                    style = MaterialTheme.typography.labelMedium,
                    color = IceSky,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Organization Overview",
                    style = MaterialTheme.typography.headlineSmall,
                    color = PureWhite,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (uiState.dateRangeDays > 0) {
                        "Activity metrics filtered to last ${uiState.dateRangeDays} days"
                    } else {
                        "Activity metrics across all recorded history"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = IceSky
                )
            }
        }

        DateRangeFilterRow(
            selectedDays = uiState.dateRangeDays,
            onSelectDays = onSelectDateRange
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ManagementKpiCard(
                label = "Total Users",
                value = m.totalUsers.toString(),
                sublabel = "${m.activeUsers} active • ${m.suspendedUsers} suspended",
                accentColor = RoyalNavy,
                modifier = Modifier.weight(1f)
            )
            ManagementKpiCard(
                label = "Courses",
                value = m.totalCourses.toString(),
                sublabel = "${m.publishedCourses} published • ${m.archivedCourses} archived",
                accentColor = SteelBlue,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ManagementKpiCard(
                label = "Faculty / Instructors",
                value = m.totalFaculty.toString(),
                sublabel = "${m.activeBatches} active batches",
                accentColor = RoyalNavy,
                modifier = Modifier.weight(1f)
            )
            ManagementKpiCard(
                label = "Students",
                value = m.totalStudents.toString(),
                sublabel = "${m.totalEnrollments} enrollments",
                accentColor = SuccessGreen,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ManagementKpiCard(
                label = "Avg Progress",
                value = String.format(Locale.US, "%.1f%%", m.averageProgressPercent),
                sublabel = "Across active enrollments",
                accentColor = RoyalNavy,
                modifier = Modifier.weight(1f)
            )
            ManagementKpiCard(
                label = "Quiz Performance",
                value = if (m.quizAttemptsCount > 0) {
                    String.format(Locale.US, "%.1f%%", m.averageQuizScorePercent)
                } else {
                    "No attempts"
                },
                sublabel = "${m.quizAttemptsCount} quiz attempts",
                accentColor = SteelBlue,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ManagementKpiCard(
                label = "Unread Alerts",
                value = m.unreadAlerts.toString(),
                sublabel = "In-app management feed",
                accentColor = if (m.unreadAlerts > 0) DangerRed else SuccessGreen,
                modifier = Modifier.weight(1f)
            )
            ManagementKpiCard(
                label = "Audit Events",
                value = m.recentAuditEvents.toString(),
                sublabel = "In selected window",
                accentColor = NavyAbyss,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = "QUICK MANAGEMENT MODULES",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = TextSecondary
        )

        val quickLinks = listOf(
            Triple("User Management", "Roles, profiles & suspensions", AdminSection.USERS),
            Triple("Faculty Workload", "Course assignments & staffing", AdminSection.FACULTY),
            Triple("Student Oversight", "Enrollments, progress & quizzes", AdminSection.STUDENTS),
            Triple("Batches & Cohorts", "Schedules, capacities & members", AdminSection.BATCHES),
            Triple("Reports & Analytics", "Course completion & quiz scores", AdminSection.REPORTS),
            Triple("Audit Logs", "Security & management trail", AdminSection.AUDIT_LOGS),
            Triple("Management Alerts", "In-app operational notices", AdminSection.ALERTS),
            Triple("Admin Settings", "Policies, categories & flags", AdminSection.SETTINGS)
        )

        quickLinks.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { (title, subtitle, section) ->
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectSection(section) },
                        shape = RoundedCornerShape(14.dp),
                        color = PureWhite,
                        border = BorderStroke(1.dp, OutlineBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = RoyalNavy
                            )
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}
