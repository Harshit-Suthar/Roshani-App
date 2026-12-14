package com.example.learnhub.admin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.learnhub.LearnHubTopBar
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.ui.theme.AppBackground
import com.example.learnhub.ui.theme.NavyAbyss
import com.example.learnhub.ui.theme.PureWhite
import com.example.learnhub.ui.theme.RoyalNavy

@Composable
fun AdminWorkspaceScreen(
    viewModel: AdminWorkspaceViewModel,
    onBack: () -> Unit,
    onUnauthorized: () -> Unit = onBack
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle(context = Dispatchers.Main)

    if (!AuthRoles.canAccessAdminConsole(uiState.actorRole)) {
        LaunchedEffect(uiState.actorRole) {
            onUnauthorized()
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AppBackground)
                .statusBarsPadding()
                .padding(20.dp)
        ) {
            LearnHubTopBar(title = "Access Denied", onBack = onBack)
            EmptyStateCard(
                title = "Administrator access required",
                message = "Your role (${uiState.actorRole}) does not permit access to the Admin Console.",
                actionLabel = "Return to Dashboard",
                onAction = onBack
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp)
    ) {
        LearnHubTopBar(
            title = "Admin Console",
            subtitle = uiState.actorEmail.ifBlank { "Administrator" },
            onBack = onBack,
            trailingContent = {
                OutlinedButton(
                    onClick = { viewModel.refreshActiveSection() },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Refresh")
                }
            }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AdminSection.entries.forEach { section ->
                val selected = uiState.activeSection == section
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.selectSection(section) },
                    label = {
                        Text(
                            text = section.label,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = RoyalNavy,
                        selectedLabelColor = PureWhite,
                        containerColor = PureWhite,
                        labelColor = NavyAbyss
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        StateNoticeBanner(
            isLoading = uiState.isLoading || uiState.isSubmitting || uiState.isUserDetailsLoading,
            isFromCache = uiState.isFromCache,
            cacheNotice = uiState.cacheNotice,
            errorMessage = uiState.errorMessage,
            statusBanner = uiState.statusBanner,
            onDismissMessages = { viewModel.clearMessages() },
            onRetry = { viewModel.refreshActiveSection() }
        )

        Spacer(modifier = Modifier.height(10.dp))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
        ) {
            when (uiState.activeSection) {
                AdminSection.DASHBOARD -> AdminDashboardSection(
                    uiState = uiState,
                    onSelectDateRange = { viewModel.setDateRangeDays(it) },
                    onSelectSection = { viewModel.selectSection(it) }
                )

                AdminSection.USERS -> AdminUsersTab(
                    uiState = uiState,
                    onUpdateFilters = { q, r, s -> viewModel.updateUserFilters(q, r, s) },
                    onPageChange = { viewModel.loadUsers(it) },
                    onOpenDetails = { viewModel.openUserDetails(it) },
                    onDismissDetails = { viewModel.dismissUserDetails() },
                    onUpdateRole = { user, role -> viewModel.updateUserRole(user, role) },
                    onUpdateProfile = { id, name, phone, bio -> viewModel.updateUserProfile(id, name, phone, bio) },
                    onSetAccountStatus = { id, status, reason -> viewModel.setUserAccountStatus(id, status, reason) }
                )

                AdminSection.FACULTY -> AdminFacultyTab(
                    uiState = uiState,
                    onQueryChange = { viewModel.updateFacultyQuery(it) },
                    onAssignCourse = { fid, cid, role -> viewModel.assignFacultyToCourse(fid, cid, role) },
                    onUnassignCourse = { fid, cid -> viewModel.unassignFacultyFromCourse(fid, cid) }
                )

                AdminSection.STUDENTS -> AdminStudentsTab(
                    uiState = uiState,
                    onUpdateFilters = { q, c, b, cc, cb -> viewModel.updateStudentFilters(q, c, b, cc, cb) },
                    onPageChange = { viewModel.loadStudentsOversight(it) },
                    onOpenStudentDetails = { viewModel.openUserDetails(it) }
                )

                AdminSection.COURSES -> AdminCoursesTab(
                    uiState = uiState,
                    onCreateCourse = { t, i, d, dur, cat -> viewModel.createCourse(t, i, d, dur, cat) },
                    onUpdateCourse = { id, t, i, d, dur, cat -> viewModel.updateCourse(id, t, i, d, dur, cat) },
                    onSetOversightStatus = { cid, status, owner, notes ->
                        viewModel.setCourseOversightStatus(cid, status, owner, notes)
                    }
                )

                AdminSection.BATCHES -> AdminBatchesTab(
                    uiState = uiState,
                    onSaveBatch = { id, name, code, cid, term, status, cap ->
                        viewModel.saveBatch(id, name, code, cid, term, status, cap)
                    },
                    onAssignMember = { bid, uid, role -> viewModel.assignBatchMember(bid, uid, role) },
                    onRemoveMember = { bid, uid -> viewModel.removeBatchMember(bid, uid) }
                )

                AdminSection.ANNOUNCEMENTS -> AdminAnnouncementsTab(
                    uiState = uiState,
                    onSaveAnnouncement = { id, t, m, cid, bid, sc, tr, pub ->
                        viewModel.saveAnnouncement(id, t, m, cid, bid, sc, tr, pub)
                    },
                    onDeleteAnnouncement = { viewModel.deleteAnnouncement(it) }
                )

                AdminSection.REPORTS -> AdminReportsTab(
                    uiState = uiState,
                    onSelectDateRange = { viewModel.setDateRangeDays(it) },
                    onUpdateFilters = { c, b, cc, cb -> viewModel.updateReportFilters(c, b, cc, cb) },
                    onPageChange = { viewModel.loadReports(it) }
                )

                AdminSection.AUDIT_LOGS -> AdminAuditLogsTab(
                    uiState = uiState,
                    onSelectDateRange = { viewModel.setDateRangeDays(it) },
                    onUpdateFilters = { q, ev, st, ce, cs -> viewModel.updateAuditFilters(q, ev, st, ce, cs) },
                    onPageChange = { viewModel.loadAuditLogs(it) }
                )

                AdminSection.ALERTS -> AdminAlertsTab(
                    uiState = uiState,
                    onToggleUnreadOnly = { viewModel.toggleUnreadAlertsOnly(it) },
                    onMarkRead = { viewModel.markAlertRead(it) },
                    onCreateAlert = { t, m, at, sev, tr, cid, bid ->
                        viewModel.createAlert(t, m, at, sev, tr, cid, bid)
                    }
                )

                AdminSection.SETTINGS -> AdminSettingsTab(
                    uiState = uiState,
                    onSaveSettings = { org, yr, pol, inApp, em, maxB, maint ->
                        viewModel.saveSettings(org, yr, pol, inApp, em, maxB, maint)
                    },
                    onSaveCategory = { name, desc, active, order ->
                        viewModel.saveCategory(name, desc, active, order)
                    }
                )
            }
        }
    }
}
