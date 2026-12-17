
package com.example.learnhub

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.learnhub.auth.AuthResult
import com.example.learnhub.auth.AuthRoles
import com.example.learnhub.auth.BruteForceLockoutManager
import com.example.learnhub.auth.EmailOtpManager
import com.example.learnhub.auth.GoogleOAuthManager
import com.example.learnhub.auth.GoogleOAuthProviderDisabledException
import com.example.learnhub.auth.GoogleOAuthResult
import com.example.learnhub.auth.LearnHubAuthRepository
import com.example.learnhub.auth.OAuthCallbackParams
import com.example.learnhub.auth.OAuthCsrfStateManager
import com.example.learnhub.auth.OtpActionResult
import com.example.learnhub.auth.SharedPreferencesKeyValueStorage
import com.example.learnhub.auth.SupabaseAuthBackendGateway
import com.example.learnhub.auth.SupabaseEdgeSecurityService
import com.example.learnhub.auth.SupabaseGoogleOAuthGateway
import com.example.learnhub.auth.SupabaseOtpGateway
import com.example.learnhub.data.AnnouncementDao
import com.example.learnhub.data.AnnouncementEntity
import com.example.learnhub.data.CatalogueSeedReport
import com.example.learnhub.data.CourseCatalogueCategory
import com.example.learnhub.data.CourseCatalogueSeeder
import com.example.learnhub.data.QuizResultEntity
import com.example.learnhub.data.CourseDao
import com.example.learnhub.data.CourseEntity
import com.example.learnhub.data.EnrollmentEntity
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.LegacyReconciliationRepository
import com.example.learnhub.data.LessonProgressEntity
import com.example.learnhub.data.SupabaseCourseRepository
import com.example.learnhub.data.SupabaseProfile
import com.example.learnhub.data.SupabaseProfileRepository
import com.example.learnhub.data.UserDao
import com.example.learnhub.data.UserEntity
import com.example.learnhub.admin.data.Phase4ServiceLocator
import com.example.learnhub.admin.ui.AdminWorkspaceScreen
import com.example.learnhub.admin.ui.AdminWorkspaceViewModel
import com.example.learnhub.data.phase3.LessonEntity
import com.example.learnhub.data.phase3.PostgrestLmsRemoteDataSource
import com.example.learnhub.faculty.ui.FacultyWorkspaceScreen
import com.example.learnhub.faculty.ui.FacultyWorkspaceViewModel
import com.example.learnhub.lms.AnnouncementRepository
import com.example.learnhub.lms.AssignmentRepository
import com.example.learnhub.lms.CourseCatalogRepository
import com.example.learnhub.lms.CurriculumRepository
import com.example.learnhub.lms.CurriculumSeeder
import com.example.learnhub.lms.EnrollmentRepository
import androidx.compose.runtime.collectAsState
import com.example.learnhub.config.RemoteConfigManager
import com.example.learnhub.ui.system.ForceUpdateScreen
import com.example.learnhub.ui.system.MaintenanceModeScreen
import com.example.learnhub.lms.LearningDashboardRepository
import com.example.learnhub.lms.LmsAuthorization
import com.example.learnhub.lms.LmsResult
import com.example.learnhub.lms.QuizRepository
import com.example.learnhub.sync.SyncEntityType
import com.example.learnhub.sync.SyncOpStatus
import com.example.learnhub.sync.SyncOperationEntity
import com.example.learnhub.sync.SyncPayloadSanitizer
import com.example.learnhub.sync.SyncServiceLocator
import com.example.learnhub.ui.lms.AssignmentsScreen
import com.example.learnhub.ui.lms.CurriculumManagementScreen
import com.example.learnhub.ui.lms.DynamicQuizScreen
import com.example.learnhub.ui.lms.EnhancedLessonViewerScreen
import com.example.learnhub.ui.lms.EnrollmentManagementScreen
import com.example.learnhub.ui.lms.LearningDashboardSection
import com.example.learnhub.ui.lms.LmsAnnouncementsScreen
import com.example.learnhub.ui.lms.QuizManagementScreen
import com.example.learnhub.ui.theme.*
import kotlinx.coroutines.flow.catch
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import android.view.ViewGroup
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

data class Course(
    val id: String = "",
    val title: String,
    val instructor: String,
    val progress: Float = 0f,
    val description: String = "",
    val duration: String = "",
    val category: String = ""
)

data class Lesson(
    val id: Int,
    val title: String,
    val videoUrl: String,
    val duration: String
)

data class Chapter(
    val title: String,
    val lessons: List<Lesson>
)

val androidChapters = listOf(

    Chapter(
        title = "Chapter 1: Introduction",
        lessons = listOf(
            Lesson(
                1,
                "Introduction to Android",
                "https://www.youtube.com/watch?v=VIDEO_ID_1",
                "10 min"
            ),
            Lesson(
                2,
                "Installing Android Studio",
                "https://www.youtube.com/watch?v=VIDEO_ID_2",
                "15 min"
            )
        )
    ),

    Chapter(
        title = "Chapter 2: Kotlin Basics",
        lessons = listOf(
            Lesson(
                3,
                "Kotlin Variables",
                "https://www.youtube.com/watch?v=VIDEO_ID_3",
                "12 min"
            ),
            Lesson(
                4,
                "Kotlin Data Types",
                "https://www.youtube.com/watch?v=VIDEO_ID_4",
                "14 min"
            ),
            Lesson(
                5,
                "Kotlin Functions",
                "https://www.youtube.com/watch?v=VIDEO_ID_5",
                "18 min"
            )
        )
    ),

    Chapter(
        title = "Chapter 3: Jetpack Compose",
        lessons = listOf(
            Lesson(
                6,
                "Introduction to Compose",
                "https://www.youtube.com/watch?v=VIDEO_ID_6",
                "16 min"
            ),
            Lesson(
                7,
                "Creating UI Components",
                "https://www.youtube.com/watch?v=VIDEO_ID_7",
                "20 min"
            )
        )
    )
)


class MainActivity : ComponentActivity() {

    private val pendingOAuthCallbackUrl = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SupabaseClientProvider.initialize(applicationContext)
        captureOAuthIntent(intent)

        setContent {
            LearnHubTheme {
                LearnHubApp(oauthCallbackUrlFlow = pendingOAuthCallbackUrl)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureOAuthIntent(intent)
    }

    private fun captureOAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme == SupabaseClientProvider.OAUTH_REDIRECT_SCHEME &&
            data.host == SupabaseClientProvider.OAUTH_REDIRECT_HOST
        ) {
            pendingOAuthCallbackUrl.value = data.toString()
        }
    }
}

private val dashboardTabs = listOf(
    "Home", "Courses", "Learning", "Profile"
)

@Composable
fun LearnHubBottomBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit
) {
    Column {
        HorizontalDivider(color = OutlineBorder, thickness = 1.dp)
        NavigationBar(
            containerColor = PureWhite,
            tonalElevation = 0.dp
        ) {
            dashboardTabs.forEachIndexed { index, title ->
                NavigationBarItem(
                    selected = selectedTab == index,
                    onClick = { onSelectTab(index) },
                    icon = {
                        NavGlyph(
                            index = index,
                            selected = selectedTab == index
                        )
                    },
                    label = {
                        Text(
                            text = title,
                            fontSize = 11.sp,
                            fontWeight = if (selectedTab == index) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = RoyalNavy,
                        selectedTextColor = RoyalNavy,
                        unselectedIconColor = TextSecondary,
                        unselectedTextColor = TextSecondary,
                        indicatorColor = IceSky
                    )
                )
            }
        }
    }
}

@Composable
fun DashboardScreen(
    courses: List<Course> = emptyList(),
    isLoading: Boolean = false,
    onBrowseCourses: () -> Unit = {},
    onMyLearning: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onCreateAnnouncement: () -> Unit = {},
    unreadAnnouncementCount: Int = 0,
    userRole: String = "Student",
    pendingLegacyCount: Int = 0,
    onOpenUserManagement: () -> Unit = {},
    onOpenCourseManagement: () -> Unit = {},
    onOpenLegacyReconciliation: () -> Unit = {},
    onOpenAdminWorkspace: () -> Unit = {},
    onOpenFacultyWorkspace: () -> Unit = {},
    onLogout: () -> Unit = {},
    learningSummary: com.example.learnhub.lms.LearningDashboardSummary? = null,
    isSummaryLoading: Boolean = false,
    summaryErrorMessage: String? = null,
    onResumeLesson: (CourseEntity, LessonEntity?) -> Unit = { _, _ -> },
    onOpenAnnouncements: () -> Unit = {},
    onOpenAssignmentCourse: (String) -> Unit = {},
    showBottomBar: Boolean = true
) {

    var searchText by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) }

    val filteredCourses = remember(courses, searchText) {
        courses.filter {
            it.title.contains(searchText, ignoreCase = true)
        }
    }

    val dashboardContent: @Composable (Modifier) -> Unit = { containerModifier ->
        Column(
            modifier = containerModifier
                .fillMaxSize()
                .background(AppBackground)
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            // Navy Hero Banner Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = RoyalNavy
            ) {
                Column(
                    modifier = Modifier
                        .background(HeroNavyGradient)
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = WarmIvory.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, WarmIvory.copy(alpha = 0.28f))
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RoshaniBrandLogo(size = 26.dp)
                                Text(
                                    text = "Roshani Technologies",
                                    color = WarmIvory,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Surface(
                            color = ForestSoft,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = userRole,
                                color = ForestDeep,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Text(
                        text = "My Dashboard",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = WarmIvory
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${courses.size} Subjects • Ready to learn",
                        style = MaterialTheme.typography.bodySmall,
                        color = WarmCream.copy(alpha = 0.92f)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Quick Actions
            OutlinedButton(
                onClick = onOpenNotifications,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, OutlineBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = PureWhite,
                    contentColor = NavyAbyss
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Text("Notifications", fontWeight = FontWeight.SemiBold)

                    if (unreadAnnouncementCount > 0) {
                        Spacer(modifier = Modifier.width(8.dp))

                        Surface(
                            color = IceSky,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = "($unreadAnnouncementCount unread)",
                                color = RoyalNavy,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            if (AuthRoles.isStaff(normalizeUserRole(userRole))) {
                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onCreateAnnouncement,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SteelBlue.copy(alpha = 0.55f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = SurfaceTint,
                        contentColor = RoyalNavy
                    )
                ) {
                    Text("Create Announcement", fontWeight = FontWeight.SemiBold)
                }
            }

            if (AuthRoles.isAdmin(normalizeUserRole(userRole))) {
                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = onOpenUserManagement,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalNavy,
                        contentColor = PureWhite
                    )
                ) {
                    Text("Manage Users", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = onOpenCourseManagement,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalNavy,
                        contentColor = PureWhite
                    )
                ) {
                    Text("Manage Courses", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onOpenLegacyReconciliation,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, RoyalNavy),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = SurfaceTint,
                        contentColor = RoyalNavy
                    )
                ) {
                    val badgeSuffix = if (pendingLegacyCount > 0) " ($pendingLegacyCount pending)" else ""
                    Text("Legacy Reconciliation$badgeSuffix", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = onOpenAdminWorkspace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NavyAbyss,
                        contentColor = PureWhite
                    )
                ) {
                    Text("Admin Console", fontWeight = FontWeight.Bold)
                }
            }

            if (AuthRoles.canAccessFacultyWorkspace(normalizeUserRole(userRole))) {
                Spacer(modifier = Modifier.height(10.dp))

                Button(
                    onClick = onOpenFacultyWorkspace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalNavy,
                        contentColor = PureWhite
                    )
                ) {
                    Text("Faculty Workspace", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Search bar
            LearnHubSearchBar(
                value = searchText,
                onValueChange = { searchText = it },
                placeholder = "Search courses..."
            )

            Spacer(modifier = Modifier.height(24.dp))

            // My Progress section
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MY PROGRESS",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 0.8.sp
                )

                Surface(
                    color = IceSky.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = "${filteredCourses.size} Courses",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = RoyalNavy,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (filteredCourses.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = PureWhite,
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Text(
                        text = if (isLoading) "Loading courses..." else "No matching courses found.",
                        color = TextSecondary,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            } else {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = filteredCourses,
                        key = { it.id.ifBlank { "${it.title}_${it.instructor}" } },
                        contentType = { "dashboard_course" }
                    ) { course ->
                        Surface(
                            modifier = Modifier.width(176.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = PureWhite,
                            border = BorderStroke(1.dp, OutlineBorder),
                            onClick = onBrowseCourses
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                SubjectImagePlaceholder(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(84.dp),
                                    backgroundColor = SurfaceTint,
                                    iconTint = SteelBlue
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                Text(
                                    text = course.category.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SteelBlue,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Text(
                                    text = course.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyAbyss,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Text(
                                    text = course.instructor,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                LinearProgressIndicator(
                                    progress = { course.progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50)),
                                    color = RoyalNavy,
                                    trackColor = IceSky
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = "${(course.progress * 100).toInt()}% completed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            LearningDashboardSection(
                summary = learningSummary,
                isLoading = isSummaryLoading,
                errorMessage = summaryErrorMessage,
                onResumeLesson = onResumeLesson,
                onOpenAnnouncements = onOpenAnnouncements,
                onOpenAssignmentCourse = onOpenAssignmentCourse
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showBottomBar) {
        Scaffold(
            containerColor = AppBackground,
            bottomBar = {
                LearnHubBottomBar(
                    selectedTab = selectedTab,
                    onSelectTab = { index ->
                        when (index) {
                            1 -> onBrowseCourses()
                            2 -> onMyLearning()
                            3 -> onOpenProfile()
                            else -> selectedTab = index
                        }
                    }
                )
            }
        ) { paddingValues ->
            dashboardContent(Modifier.padding(paddingValues))
        }
    } else {
        dashboardContent(Modifier.statusBarsPadding())
    }
}


@Composable
fun LearnHubApp(
    initialScreen: String = "login",
    initialUserEmail: String = "",
    initialSupabaseUserId: String = "",
    requestNotificationPermission: Boolean = true,
    databaseOverride: LearnHubDatabase? = null,
    syncCloudOnLaunch: Boolean = true,
    seedSampleDataOnLaunch: Boolean = databaseOverride == null,
    oauthCallbackUrlFlow: MutableStateFlow<String?> = remember { MutableStateFlow(null) }
) {

    var currentScreen by remember {
        mutableStateOf(initialScreen)
    }

    var currentSupabaseUserId by remember {
        mutableStateOf(initialSupabaseUserId.trim())
    }

    var currentUserEmail by remember {
        mutableStateOf(normalizeEmail(initialUserEmail))
    }

    var selectedCourse by remember {
        mutableStateOf<Course?>(null)
    }

    var selectedLesson by remember {
        mutableStateOf<Lesson?>(null)
    }

    var quizResult by remember {
        mutableStateOf<QuizResult?>(null)
    }

    var isAuthLoading by remember {
        mutableStateOf(false)
    }

    var authStatusMessage by remember {
        mutableStateOf<String?>(null)
    }

    var isProfileSaving by remember {
        mutableStateOf(false)
    }

    var profileSaveSuccess by remember {
        mutableStateOf(false)
    }

    var profileSaveError by remember {
        mutableStateOf<String?>(null)
    }

    val context = LocalContext.current

    val remoteConfigState by RemoteConfigManager.config.collectAsState()
    val isMaintenance = remoteConfigState.isMaintenanceMode
    val isForceUpdate = RemoteConfigManager.isForceUpdateRequired()

    if (isMaintenance) {
        MaintenanceModeScreen(message = remoteConfigState.forceUpdateMessage)
        return
    }

    if (isForceUpdate) {
        ForceUpdateScreen(
            message = remoteConfigState.forceUpdateMessage,
            onUpdateClick = {
                val intent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=${context.packageName}")
                )
                runCatching { context.startActivity(intent) }
            }
        )
        return
    }

    val notificationPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { isGranted ->

            if (isGranted) {
                // Notification permission granted.
            } else {
                // Notification permission denied.
            }
        }

    val database = remember(context, databaseOverride) {
        databaseOverride ?: LearnHubDatabase.getDatabase(context)
    }

    val courseDao = database.courseDao()
    val lessonProgressDao = database.lessonProgressDao()
    val quizResultDao = database.quizResultDao()
    val enrollmentDao = database.enrollmentDao()
    val userDao = database.userDao()
    val announcementDao = database.announcementDao()
    val legacyUnresolvedDao = database.legacyUnresolvedDao()
    val courseSectionDao = database.courseSectionDao()
    val lessonDao = database.lessonDao()
    val lessonResourceDao = database.lessonResourceDao()
    val quizDao = database.quizDao()
    val assignmentDao = database.assignmentDao()
    val reconciliationRepository = remember(database) {
        LegacyReconciliationRepository(database)
    }
    val syncEngine = remember(context) {
        SyncServiceLocator.initialize(context)
        SyncServiceLocator.syncEngine
    }
    val fileTransferManager = remember(context, syncEngine) {
        SyncServiceLocator.fileTransferManager
    }
    val courseCatalogRepository = remember(courseDao, syncEngine) {
        CourseCatalogRepository(courseDao, syncEngine)
    }
    val curriculumRepository = remember(courseDao, courseSectionDao, lessonDao, lessonResourceDao, lessonProgressDao, enrollmentDao, syncEngine) {
        CurriculumRepository(courseDao, courseSectionDao, lessonDao, lessonResourceDao, lessonProgressDao, enrollmentDao, syncEnqueuer = syncEngine)
    }
    val lmsEnrollmentRepository = remember(courseDao, enrollmentDao, syncEngine) {
        EnrollmentRepository(courseDao, enrollmentDao, syncEnqueuer = syncEngine)
    }
    val quizRepository = remember(courseDao, quizDao, enrollmentDao, syncEngine, databaseOverride) {
        QuizRepository(
            courseDao = courseDao,
            quizDao = quizDao,
            enrollmentDao = enrollmentDao,
            remoteDataSource = if (databaseOverride == null) PostgrestLmsRemoteDataSource() else null,
            syncEnqueuer = syncEngine
        )
    }
    val assignmentRepository = remember(courseDao, assignmentDao, enrollmentDao, syncEngine) {
        AssignmentRepository(courseDao, assignmentDao, enrollmentDao, syncEngine)
    }
    val lmsAnnouncementRepository = remember(courseDao, announcementDao, syncEngine) {
        AnnouncementRepository(courseDao, announcementDao, syncEngine)
    }
    val dashboardRepository = remember(courseDao, enrollmentDao, lessonDao, lessonProgressDao, assignmentDao, announcementDao, quizDao) {
        LearningDashboardRepository(courseDao, enrollmentDao, lessonDao, lessonProgressDao, assignmentDao, announcementDao, quizDao)
    }

    var selectedManagedCourse by remember { mutableStateOf<CourseEntity?>(null) }
    var selectedPhase3Lesson by remember { mutableStateOf<LessonEntity?>(null) }
    var phase3OrderedLessons by remember { mutableStateOf<List<LessonEntity>>(emptyList()) }
    var phase3ReturnScreen by remember { mutableStateOf("courseManagement") }

    val authSecurityStorage = remember(context) {
        SharedPreferencesKeyValueStorage(
            context.applicationContext.getSharedPreferences(
                "learnhub_auth_security_prefs",
                Context.MODE_PRIVATE
            )
        )
    }
    val lockoutManager = remember(authSecurityStorage) {
        BruteForceLockoutManager(storage = authSecurityStorage)
    }
    val csrfStateManager = remember(authSecurityStorage) {
        OAuthCsrfStateManager(storage = authSecurityStorage)
    }
    val backendSecurityService = remember {
        SupabaseEdgeSecurityService()
    }
    val emailOtpManager = remember(authSecurityStorage, lockoutManager, backendSecurityService) {
        EmailOtpManager(
            gateway = SupabaseOtpGateway(
                supabaseClientProvider = { SupabaseClientProvider.client },
                backendSecurityService = backendSecurityService
            ),
            storage = authSecurityStorage,
            lockoutManager = lockoutManager
        )
    }
    val googleOAuthManager = remember(csrfStateManager, backendSecurityService) {
        GoogleOAuthManager(
            csrfStateManager = csrfStateManager,
            backendSecurityService = backendSecurityService,
            oAuthGateway = SupabaseGoogleOAuthGateway { SupabaseClientProvider.client }
        )
    }
    val authRepository = remember(userDao, lockoutManager, backendSecurityService, context) {
        SupabaseClientProvider.initialize(context)
        LearnHubAuthRepository(
            userDao = userDao,
            authGateway = SupabaseAuthBackendGateway({ SupabaseClientProvider.client }),
            lockoutManager = lockoutManager,
            backendSecurityService = backendSecurityService,
            encryptedSessionManager = SupabaseClientProvider.encryptedSessionManager
        )
    }
    val adminManagementRepository = remember(database, authRepository, databaseOverride) {
        if (databaseOverride != null) {
            Phase4ServiceLocator.createRepository(
                database = database,
                authRepository = authRepository,
                accessTokenProvider = { null }
            )
        } else {
            Phase4ServiceLocator.createRepository(
                database = database,
                authRepository = authRepository
            )
        }
    }
    val adminWorkspaceViewModel = remember(adminManagementRepository) {
        AdminWorkspaceViewModel(adminManagementRepository)
    }
    DisposableEffect(adminWorkspaceViewModel) {
        onDispose { adminWorkspaceViewModel.dispose() }
    }
    val facultyWorkspaceViewModel = remember(adminManagementRepository) {
        FacultyWorkspaceViewModel(adminManagementRepository)
    }
    DisposableEffect(facultyWorkspaceViewModel) {
        onDispose { facultyWorkspaceViewModel.dispose() }
    }

    var isSampleDataReady by remember {
        mutableStateOf(false)
    }
    var isCloudCoursesSyncing by remember {
        mutableStateOf(false)
    }
    var cloudCourseSyncMessage by remember {
        mutableStateOf<String?>(null)
    }
    var reconciliationStatusMessage by remember {
        mutableStateOf<String?>(null)
    }
    var resolvingCourseIds by remember {
        mutableStateOf<Set<String>>(emptySet())
    }
    var conflictStatusMessage by remember {
        mutableStateOf<String?>(null)
    }

    val incomingOAuthUrl by oauthCallbackUrlFlow.collectAsStateWithLifecycle(context = Dispatchers.Main)

    LaunchedEffect(incomingOAuthUrl) {
        val rawUrl = incomingOAuthUrl ?: return@LaunchedEffect
        oauthCallbackUrlFlow.value = null
        val params = OAuthCallbackParams.fromUrlString(rawUrl)
        if (params == null || params.hasConflict) {
            withContext(Dispatchers.IO) {
                csrfStateManager.clearPending()
            }
            val msg = "Invalid or conflicting OAuth callback parameters."
            authStatusMessage = msg
            withContext(Dispatchers.Main) {
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
            return@LaunchedEffect
        }
        isAuthLoading = true
        try {
            when (val oauthResult = googleOAuthManager.handleOAuthCallback(params)) {
                is GoogleOAuthResult.Success -> {
                    when (val authRes = authRepository.completeExternalSessionSignIn(oauthResult.session)) {
                        is AuthResult.Authenticated -> {
                            authStatusMessage = null
                            currentSupabaseUserId = authRes.supabaseUserId
                            currentUserEmail = authRes.email
                            currentScreen = "dashboard"
                        }
                        is AuthResult.LockedOut -> {
                            authStatusMessage = authRes.message
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, authRes.message, Toast.LENGTH_LONG).show()
                            }
                        }
                        is AuthResult.Failure -> {
                            authStatusMessage = authRes.message
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, authRes.message, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                }
                is GoogleOAuthResult.Failure -> {
                    authStatusMessage = oauthResult.message
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, oauthResult.message, Toast.LENGTH_LONG).show()
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            isAuthLoading = false
        }
    }

    LaunchedEffect(Unit) {
        if (requestNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val permissionStatus = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            )

            if (permissionStatus != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(
                    Manifest.permission.POST_NOTIFICATIONS
                )
            }
        }

        // Register Android notification channel
        NotificationHelper.createNotificationChannel(context)

        // Fetch remote config (min supported version, maintenance mode, feature flags)
        val supabaseClient = runCatching { SupabaseClientProvider.client }.getOrNull()
        RemoteConfigManager.fetchRemoteConfig(supabaseClient, context)

        // Seed sample courses first so sample announcements link to the Android course UUID
        if (seedSampleDataOnLaunch) {
            try {
                seedSampleDataIfNeeded(
                    context = context,
                    courseDao = courseDao,
                    announcementDao = announcementDao
                )
            } finally {
                isSampleDataReady = true
            }
        } else {
            isSampleDataReady = true
        }

        // Restore encrypted persisted session on normal app launch
        if (databaseOverride == null &&
            initialScreen == "login" &&
            initialSupabaseUserId.isBlank()
        ) {
            isAuthLoading = true
            try {
                when (val restored = authRepository.restoreSession()) {
                    is AuthResult.Authenticated -> {
                        currentSupabaseUserId = restored.supabaseUserId
                        currentUserEmail = restored.email
                        currentScreen = "dashboard"
                    }
                    else -> {
                        // Stay on login screen if no valid encrypted session exists
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } finally {
                isAuthLoading = false
            }
        }

        // Non-destructively sync paginated cloud courses into Room only when authenticated;
        // preserve courses with unresolved local edits/conflicts and never leak raw HTTP URLs/headers.
        if (syncCloudOnLaunch && currentSupabaseUserId.isNotBlank()) {
            val excludedCourseIds = database.syncOperationDao()
                .getUnresolvedEntityIds(currentSupabaseUserId, SyncEntityType.COURSE)
                .toSet()
            val launchSyncResult = SupabaseCourseRepository().syncCoursesToRoom(
                courseDao = courseDao,
                excludedCourseIds = excludedCourseIds
            )
            if (!launchSyncResult.isComplete && !launchSyncResult.errorMessage.isNullOrBlank()) {
                cloudCourseSyncMessage =
                    "Partial/offline sync (cached courses preserved): ${SyncPayloadSanitizer.sanitizeErrorMessage(launchSyncResult.errorMessage)}"
            }
        }
    }

    val normalizedUserEmail = remember(currentUserEmail) {
        normalizeEmail(currentUserEmail)
    }

    LaunchedEffect(currentSupabaseUserId, normalizedUserEmail) {
        if (currentSupabaseUserId.isNotBlank() && normalizedUserEmail.isNotBlank()) {
            syncEngine.onUserSignedIn(currentSupabaseUserId)
            fileTransferManager.onUserSignedIn(currentSupabaseUserId)
            val pullResult = syncEngine.pullCloudStateForUser(
                activeUserId = currentSupabaseUserId,
                activeEmail = normalizedUserEmail
            )
            cloudCourseSyncMessage = if (pullResult.isComplete) {
                null
            } else if (!pullResult.errorMessage.isNullOrBlank()) {
                "Offline/partial sync (local changes preserved): ${SyncPayloadSanitizer.sanitizeErrorMessage(pullResult.errorMessage)}"
            } else {
                cloudCourseSyncMessage
            }
        }
    }

    val userProfileFlow = remember(userDao, currentSupabaseUserId) {
        if (currentSupabaseUserId.isBlank()) {
            flowOf(null)
        } else {
            userDao.getUserBySupabaseId(currentSupabaseUserId)
        }
    }

    val allUsersFlow = remember(userDao) {
        userDao.getAllUsers()
    }

    val allUnresolvedEnrollmentsFlow = remember(legacyUnresolvedDao) {
        legacyUnresolvedDao.getAllUnresolvedEnrollments()
    }

    val allUnresolvedLessonProgressFlow = remember(legacyUnresolvedDao) {
        legacyUnresolvedDao.getAllUnresolvedLessonProgress()
    }

    val announcementsFlow = remember(announcementDao, currentSupabaseUserId) {
        if (currentSupabaseUserId.isBlank()) {
            flowOf(emptyList())
        } else {
            announcementDao.getAllAnnouncements()
        }
    }

    val activeCoursesFlow = remember(courseDao) {
        courseDao.getAllCourses()
    }

    val allCoursesForManagementFlow = remember(courseDao) {
        courseDao.getAllCoursesForManagement()
    }

    val userEnrollmentsFlow = remember(enrollmentDao, normalizedUserEmail) {
        if (normalizedUserEmail.isBlank()) {
            flowOf(emptyList())
        } else {
            enrollmentDao.getEnrollmentsForUser(normalizedUserEmail)
        }
    }

    val activeCourseEntities by activeCoursesFlow
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    // Ensure sample DB-backed sections/lessons/quizzes/assignments exist for seeded demo courses
    LaunchedEffect(activeCourseEntities, seedSampleDataOnLaunch) {
        if (seedSampleDataOnLaunch) {
            activeCourseEntities.firstOrNull()?.let { firstCourse ->
                CurriculumSeeder.ensureSampleContentForCourse(
                    courseDao = courseDao,
                    sectionDao = courseSectionDao,
                    lessonDao = lessonDao,
                    resourceDao = lessonResourceDao,
                    quizDao = quizDao,
                    assignmentDao = assignmentDao,
                    courseId = firstCourse.id
                )
            }
        }
    }

    val activeCourses = remember(activeCourseEntities) {
        activeCourseEntities.map { entity ->
            Course(
                id = entity.id,
                title = entity.title,
                instructor = entity.instructor,
                description = entity.description,
                duration = entity.duration,
                category = entity.category
            )
        }
    }

    val allCoursesForManagement by allCoursesForManagementFlow
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    // Retrieve enrollments belonging to the logged-in user
    val userEnrollments by userEnrollmentsFlow
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    val selectedCourseId = remember(selectedCourse, userEnrollments, allCoursesForManagement) {
        val current = selectedCourse ?: return@remember ""
        resolveSelectedCourseId(current, userEnrollments, allCoursesForManagement)
    }

    val quizHistoryFlow = remember(quizResultDao, selectedCourseId, normalizedUserEmail) {
        if (selectedCourseId.isBlank() || normalizedUserEmail.isBlank()) {
            flowOf(emptyList())
        } else {
            quizResultDao.getResultsForCourse(selectedCourseId, normalizedUserEmail)
        }
    }

    val completedLessonIdsFlow = remember(lessonProgressDao, selectedCourseId, normalizedUserEmail) {
        if (selectedCourseId.isBlank() || normalizedUserEmail.isBlank()) {
            flowOf(emptyList())
        } else {
            lessonProgressDao.getCompletedLessonIds(normalizedUserEmail, selectedCourseId)
        }
    }

    val userProfileLoadState by remember(userProfileFlow) {
        userProfileFlow.map<UserEntity?, Pair<Boolean, UserEntity?>> { true to it }
    }.collectAsStateWithLifecycle(initialValue = false to null, context = Dispatchers.Main)

    val isProfileResolved = currentSupabaseUserId.isBlank() || userProfileLoadState.first
    val userProfile = userProfileLoadState.second

    val resolvedActorRole = normalizeUserRole(userProfile?.role)
    LaunchedEffect(resolvedActorRole, currentSupabaseUserId, currentUserEmail) {
        adminWorkspaceViewModel.configureActor(
            role = resolvedActorRole,
            userId = currentSupabaseUserId,
            email = currentUserEmail
        )
        facultyWorkspaceViewModel.configureActor(
            role = resolvedActorRole,
            userId = currentSupabaseUserId,
            email = currentUserEmail
        )
    }

    val allUsers by allUsersFlow
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    val allUnresolvedEnrollments by allUnresolvedEnrollmentsFlow
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    val allUnresolvedLessonProgress by allUnresolvedLessonProgressFlow
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    val pendingLegacyCount = remember(allUnresolvedEnrollments, allUnresolvedLessonProgress) {
        allUnresolvedEnrollments.count { it.resolutionStatus == "PENDING" } +
            allUnresolvedLessonProgress.count { it.resolutionStatus == "PENDING" }
    }

    val rawAnnouncements by announcementsFlow
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    val scope = rememberCoroutineScope()

    // Extract course IDs from the user's actual enrollments
    val enrolledCourseIds = remember(userEnrollments) {
        userEnrollments.map { it.courseId }.toSet()
    }

    val managedCourseIds = remember(allCoursesForManagement, userProfile?.role, currentSupabaseUserId, normalizedUserEmail) {
        allCoursesForManagement.filter {
            LmsAuthorization.canManageCourse(
                actorRole = userProfile?.role,
                actorUserId = currentSupabaseUserId.ifBlank { null },
                actorEmail = normalizedUserEmail.ifBlank { null },
                course = it
            )
        }.map { it.id }.toSet()
    }

    // Fail closed for account-scoped SYNCED announcements when identity or role is unresolved
    val announcements = remember(
        rawAnnouncements,
        currentSupabaseUserId,
        isProfileResolved,
        userProfile?.role,
        enrolledCourseIds,
        managedCourseIds
    ) {
        if (currentSupabaseUserId.isBlank() || !isProfileResolved) {
            emptyList()
        } else {
            rawAnnouncements.filter { a ->
                LmsAuthorization.canViewAnnouncement(
                    actorRole = userProfile?.role,
                    actorUserId = currentSupabaseUserId,
                    enrolledCourseIds = enrolledCourseIds,
                    managedCourseIds = managedCourseIds,
                    announcement = a
                )
            }
        }
    }

    val unreadAnnouncementCount = remember(announcements) {
        announcements.count { !it.isRead }
    }

    // Build the My Learning list using the user's enrollments
    val myLearningCourses = remember(userEnrollments, allCoursesForManagement) {
        userEnrollments.mapNotNull { enrollment ->
            val courseEntity = allCoursesForManagement.firstOrNull {
                it.id == enrollment.courseId
            }

            courseEntity?.let {
                Course(
                    id = it.id,
                    title = it.title,
                    instructor = it.instructor,
                    description = it.description,
                    duration = it.duration,
                    category = it.category,
                    progress = enrollment.progress
                )
            }
        }
    }

    // Retrieve completed lessons for the selected course
    val quizHistory by quizHistoryFlow
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    val completedLessonIds by completedLessonIdsFlow
        .collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

    val completedLessons = remember(completedLessonIds) {
        completedLessonIds.toSet()
    }

    var dashboardSummaryError by remember { mutableStateOf<String?>(null) }
    val dashboardSummaryFlow = remember(dashboardRepository, normalizedUserEmail, currentSupabaseUserId, userProfile?.role) {
        if (normalizedUserEmail.isBlank()) {
            flowOf<com.example.learnhub.lms.LearningDashboardSummary?>(null)
        } else {
            dashboardRepository.observeDashboardSummary(
                userEmail = normalizedUserEmail,
                userId = currentSupabaseUserId.ifBlank { null },
                userRole = userProfile?.role
            ).map<com.example.learnhub.lms.LearningDashboardSummary, com.example.learnhub.lms.LearningDashboardSummary?> {
                dashboardSummaryError = null
                it
            }.catch { err ->
                dashboardSummaryError = err.message ?: "Unable to load learning summary."
                emit(null)
            }
        }
    }
    val dashboardSummary by dashboardSummaryFlow
        .collectAsStateWithLifecycle(initialValue = null, context = Dispatchers.Main)

    val courseConflictsFlow = remember(database, currentSupabaseUserId) {
        if (currentSupabaseUserId.isBlank()) {
            flowOf(emptyMap<String, SyncOperationEntity>())
        } else {
            database.syncOperationDao().observeAllForOwner(currentSupabaseUserId).map { ops ->
                ops.filter { it.entityType == SyncEntityType.COURSE && it.status == SyncOpStatus.CONFLICT }
                    .groupBy { it.entityId }
                    .mapValues { (_, group) -> group.maxBy { it.updatedAt } }
            }
        }
    }
    val courseConflicts by courseConflictsFlow
        .collectAsStateWithLifecycle(initialValue = emptyMap(), context = Dispatchers.Main)

    val backDestination = resolveBackDestination(currentScreen, phase3ReturnScreen)
    BackHandler(enabled = backDestination != null) {
        currentScreen = backDestination ?: return@BackHandler
    }

    val primaryTabScreens = listOf("dashboard", "catalogue", "learning", "profile")
    val activeBottomTabIndex = primaryTabScreens.indexOf(currentScreen)

    val performLogout: () -> Unit = {
        scope.launch {
            try {
                val logoutResult = authRepository.logout()
                logoutResult.onFailure { e ->
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            context,
                            "Cloud logout warning: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        "Cloud logout warning: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } finally {
                // Cancel pending background sync immediately while preserving User's isolated queue in Room
                syncEngine.onUserSignedOut()
                fileTransferManager.onUserSignedOut()
                // Clear account-agnostic server caches and synced announcements to prevent cross-account leakage
                try {
                    syncEngine.clearAccountScopedCachesOnSignOut()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Best-effort cache clear must never block sign-out UI transition
                }
                // Clear all local session and transient UI/authorization state regardless of network result
                csrfStateManager.clearPending()
                currentSupabaseUserId = ""
                currentUserEmail = ""
                selectedCourse = null
                selectedLesson = null
                selectedManagedCourse = null
                selectedPhase3Lesson = null
                phase3OrderedLessons = emptyList()
                phase3ReturnScreen = "courseManagement"
                dashboardSummaryError = null
                quizResult = null
                authStatusMessage = null
                isAuthLoading = false
                isProfileSaving = false
                profileSaveSuccess = false
                profileSaveError = null
                reconciliationStatusMessage = null
                cloudCourseSyncMessage = null
                isCloudCoursesSyncing = false
                resolvingCourseIds = emptySet()
                conflictStatusMessage = null
                currentScreen = "login"
            }
        }
    }

    val renderScreenContent: @Composable () -> Unit = {
    when (currentScreen) {

        "login" -> {
            LoginScreen(
                isLoading = isAuthLoading,
                statusMessage = authStatusMessage,
                onLogin = { email, password ->
                    if (isAuthLoading) return@LoginScreen

                    scope.launch {
                        isAuthLoading = true
                        authStatusMessage = null
                        try {
                            when (val result = authRepository.loginWithEmail(email, password)) {
                                is AuthResult.Authenticated -> {
                                    authStatusMessage = null
                                    currentSupabaseUserId = result.supabaseUserId
                                    currentUserEmail = result.email
                                    currentScreen = "dashboard"
                                }
                                is AuthResult.LockedOut -> {
                                    authStatusMessage = result.message
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                                    }
                                }
                                is AuthResult.Failure -> {
                                    val msg = "Login failed: ${result.message}"
                                    authStatusMessage = msg
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            val msg = formatAuthErrorMessage(
                                prefix = "Login failed",
                                error = e,
                                fallback = "Please check your credentials."
                            )
                            authStatusMessage = msg
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        } finally {
                            isAuthLoading = false
                        }
                    }
                },
                onGoogleSignIn = {
                    if (isAuthLoading) return@LoginScreen
                    scope.launch {
                        isAuthLoading = true
                        authStatusMessage = null
                        try {
                            val launchRequest = googleOAuthManager.prepareGoogleOAuthLaunch()
                            val browserIntent = Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(launchRequest.authorizationUrl)
                            ).apply {
                                putExtra("android.support.customtabs.extra.SESSION", null as Bundle?)
                                addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
                            }
                            context.startActivity(browserIntent)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: GoogleOAuthProviderDisabledException) {
                            val msg = e.message
                                ?: "Google Sign-In is not enabled yet. Please use Email & Password or Email OTP."
                            authStatusMessage = msg
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        } catch (e: Exception) {
                            val msg = formatAuthErrorMessage(
                                prefix = "Google Sign-In failed",
                                error = e,
                                fallback = "Unable to launch Google authentication."
                            )
                            authStatusMessage = msg
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        } finally {
                            isAuthLoading = false
                        }
                    }
                },
                onOpenOtpLogin = {
                    authStatusMessage = null
                    currentScreen = "otpVerification"
                },
                onRegister = {
                    authStatusMessage = null
                    currentScreen = "register"
                }
            )
        }

        "otpVerification" -> {
            OtpVerificationScreen(
                isLoading = isAuthLoading,
                statusMessage = authStatusMessage,
                onSendOtp = { email, isResend ->
                    if (isAuthLoading) return@OtpVerificationScreen
                    scope.launch {
                        isAuthLoading = true
                        authStatusMessage = null
                        try {
                            when (val res = emailOtpManager.sendOtp(email = email, isSignUp = false, isResend = isResend)) {
                                is OtpActionResult.Sent -> {
                                    authStatusMessage = "OTP sent to ${res.email}. Expires in 10 minutes (${res.remainingResends} resend(s) left)."
                                }
                                is OtpActionResult.ResendRestricted -> {
                                    authStatusMessage = res.message
                                }
                                is OtpActionResult.LockedOut -> {
                                    authStatusMessage = res.message
                                }
                                is OtpActionResult.Error -> {
                                    authStatusMessage = res.message
                                }
                                else -> Unit
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } finally {
                            isAuthLoading = false
                        }
                    }
                },
                onVerifyOtp = { email, code ->
                    if (isAuthLoading) return@OtpVerificationScreen
                    scope.launch {
                        isAuthLoading = true
                        authStatusMessage = null
                        try {
                            when (val res = emailOtpManager.verifyOtp(email = email, code = code, isSignUp = false)) {
                                is OtpActionResult.Verified -> {
                                    val session = res.session
                                    if (session != null) {
                                        when (
                                            val authRes = authRepository.completeExternalSessionSignIn(
                                                session = session,
                                                backendTokenRecordId = res.backendTokenRecordId
                                            )
                                        ) {
                                            is AuthResult.Authenticated -> {
                                                authStatusMessage = null
                                                currentSupabaseUserId = authRes.supabaseUserId
                                                currentUserEmail = authRes.email
                                                currentScreen = "dashboard"
                                            }
                                            is AuthResult.LockedOut -> authStatusMessage = authRes.message
                                            is AuthResult.Failure -> authStatusMessage = authRes.message
                                        }
                                    } else {
                                        authStatusMessage = "Email verified. Please login."
                                        currentScreen = "login"
                                    }
                                }
                                is OtpActionResult.InvalidOtp -> authStatusMessage = res.message
                                is OtpActionResult.ExpiredOtp -> authStatusMessage = res.message
                                is OtpActionResult.LockedOut -> authStatusMessage = res.message
                                is OtpActionResult.ResendRestricted -> authStatusMessage = res.message
                                is OtpActionResult.Error -> authStatusMessage = res.message
                                is OtpActionResult.Sent -> Unit
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } finally {
                            isAuthLoading = false
                        }
                    }
                },
                onBack = {
                    authStatusMessage = null
                    currentScreen = "login"
                }
            )
        }

        "register" -> {
            RegisterScreen(
                isLoading = isAuthLoading,
                onRegister = { name, email, password ->
                    if (isAuthLoading) return@RegisterScreen

                    scope.launch {
                        isAuthLoading = true
                        try {
                            val result = authRepository.registerWithEmail(name, email, password)
                            result.fold(
                                onSuccess = {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(
                                            context,
                                            "Account created. Check your email if verification is required.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                    currentScreen = "login"
                                },
                                onFailure = { err ->
                                    val error = err as? Exception ?: Exception(err.message)
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(
                                            context,
                                            formatAuthErrorMessage(
                                                prefix = "Registration failed",
                                                error = error,
                                                fallback = "Please try again."
                                            ),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            )
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(
                                    context,
                                    formatAuthErrorMessage(
                                        prefix = "Registration failed",
                                        error = e,
                                        fallback = "Please try again."
                                    ),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        } finally {
                            isAuthLoading = false
                        }
                    }
                },
                onLogin = {
                    currentScreen = "login"
                }
            )
        }

        "dashboard" -> {
            DashboardScreen(
                courses = activeCourses,
                isLoading = !isSampleDataReady && activeCourses.isEmpty(),
                showBottomBar = false,
                onBrowseCourses = {
                    currentScreen = "catalogue"
                },
                onMyLearning = {
                    currentScreen = "learning"
                },
                onOpenProfile = {
                    currentScreen = "profile"
                },
                onOpenNotifications = {
                    currentScreen = "notifications"
                },
                onCreateAnnouncement = {
                    currentScreen = "createAnnouncement"
                },
                unreadAnnouncementCount = unreadAnnouncementCount,
                userRole = normalizeUserRole(userProfile?.role),
                pendingLegacyCount = pendingLegacyCount,
                onOpenUserManagement = {
                    currentScreen = "userManagement"
                },
                onOpenCourseManagement = {
                    currentScreen = "courseManagement"
                },
                onOpenLegacyReconciliation = {
                    reconciliationStatusMessage = null
                    currentScreen = "legacyReconciliation"
                },
                onOpenAdminWorkspace = {
                    currentScreen = "adminWorkspace"
                },
                onOpenFacultyWorkspace = {
                    currentScreen = "facultyWorkspace"
                },
                learningSummary = dashboardSummary,
                isSummaryLoading = normalizedUserEmail.isNotBlank() && dashboardSummary == null && dashboardSummaryError == null,
                summaryErrorMessage = dashboardSummaryError,
                onResumeLesson = { course, lesson ->
                    scope.launch {
                        val ordered = curriculumRepository.getOrderedLessons(course.id, includeUnpublished = false)
                        val targetLesson = lesson ?: ordered.firstOrNull()
                        selectedManagedCourse = course
                        phase3OrderedLessons = ordered
                        if (targetLesson != null) {
                            selectedPhase3Lesson = targetLesson
                            phase3ReturnScreen = "dashboard"
                            currentScreen = "enhancedLessonViewer"
                        } else {
                            selectedCourse = Course(
                                id = course.id,
                                title = course.title,
                                instructor = course.instructor,
                                description = course.description,
                                duration = course.duration,
                                category = course.category
                            )
                            currentScreen = "details"
                        }
                    }
                },
                onOpenAnnouncements = {
                    currentScreen = "lmsAnnouncements"
                },
                onOpenAssignmentCourse = { courseId ->
                    allCoursesForManagement.firstOrNull { it.id == courseId }?.let { c ->
                        selectedManagedCourse = c
                        phase3ReturnScreen = "dashboard"
                        currentScreen = "assignments"
                    }
                },
                onLogout = performLogout
            )
        }

        "catalogue" -> {
            CourseCatalogueScreen(
                courses = activeCourses,
                enrolledCourseIds = enrolledCourseIds,
                isLoading = !isSampleDataReady && activeCourses.isEmpty(),
                isSyncingCloud = isCloudCoursesSyncing,
                cloudSyncMessage = cloudCourseSyncMessage,
                onSyncCloudCourses = {
                    if (!isCloudCoursesSyncing) {
                        scope.launch {
                            isCloudCoursesSyncing = true
                            try {
                                if (currentSupabaseUserId.isNotBlank() && normalizedUserEmail.isNotBlank()) {
                                    val pushResult = syncEngine.processPendingOperations(expectedOwnerUserId = currentSupabaseUserId)
                                    val pullResult = syncEngine.pullCloudStateForUser(currentSupabaseUserId, normalizedUserEmail)
                                    cloudCourseSyncMessage = if (pullResult.isComplete) {
                                        "Synced ${pullResult.coursesSynced} course(s), pushed ${pushResult.succeeded} pending change(s)."
                                    } else {
                                        "Partial/offline sync (cached data preserved): ${SyncPayloadSanitizer.sanitizeErrorMessage(pullResult.errorMessage)}"
                                    }
                                } else {
                                    val result = SupabaseCourseRepository().syncCoursesToRoom(courseDao)
                                    cloudCourseSyncMessage = if (result.isComplete) {
                                        "Synced ${result.syncedCoursesCount} courses across ${result.pagesFetched} page(s)."
                                    } else {
                                        "Partial/offline sync (cached courses preserved): ${SyncPayloadSanitizer.sanitizeErrorMessage(result.errorMessage)}"
                                    }
                                }
                            } finally {
                                isCloudCoursesSyncing = false
                            }
                        }
                    }
                },
                onCourseSelected = { course ->
                    val resolvedId = resolveSelectedCourseId(
                        course = course,
                        userEnrollments = userEnrollments,
                        allCourses = allCoursesForManagement
                    )
                    selectedCourse = if (resolvedId.isNotBlank()) {
                        course.copy(id = resolvedId)
                    } else {
                        course
                    }
                    currentScreen = "details"
                },
                onBack = {
                    currentScreen = "dashboard"
                }
            )
        }

        "details" -> {
            selectedCourse?.let { course ->
                val effectiveCourse = if (course.id.isBlank() && selectedCourseId.isNotBlank()) {
                    course.copy(id = selectedCourseId)
                } else {
                    course
                }

                CourseDetailsScreen(
                    course = effectiveCourse,

                    isEnrolled = selectedCourseId.isNotBlank() &&
                        enrolledCourseIds.contains(selectedCourseId),

                    onEnroll = {
                        if (normalizedUserEmail.isBlank()) return@CourseDetailsScreen
                        scope.launch {
                            val targetCourseId = resolveOrInsertCourseId(courseDao, effectiveCourse)
                            selectedCourse = effectiveCourse.copy(id = targetCourseId)

                            when (
                                val res = lmsEnrollmentRepository.enrollUser(
                                    userEmail = normalizedUserEmail,
                                    userId = currentSupabaseUserId.ifBlank { null },
                                    courseId = targetCourseId
                                )
                            ) {
                                is LmsResult.Success -> {
                                    if (res.data.status == com.example.learnhub.lms.EnrollmentStatus.PENDING) {
                                        Toast.makeText(context, "Enrollment request submitted for approval.", Toast.LENGTH_LONG).show()
                                    } else {
                                        currentScreen = "learning"
                                        if (currentSupabaseUserId.isNotBlank() && normalizedUserEmail.isNotBlank()) {
                                            scope.launch {
                                                syncEngine.pullCloudStateForUser(currentSupabaseUserId, normalizedUserEmail)
                                            }
                                        }
                                    }
                                }
                                is LmsResult.Failure -> {
                                    Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },

                    onStartLearning = {
                        scope.launch {
                            val targetCourseId = resolveOrInsertCourseId(courseDao, effectiveCourse)
                            selectedCourse = effectiveCourse.copy(id = targetCourseId)
                            currentScreen = "lessons"
                        }
                    },

                    onBack = {
                        currentScreen = "catalogue"
                    }
                )
            }
        }

        "learning" -> {
            MyLearningScreen(
                enrolledCourses = myLearningCourses,

                onCourseSelected = { course ->
                    selectedCourse = course
                    currentScreen = "details"
                },

                onBack = {
                    currentScreen = "dashboard"
                }
            )
        }

        "lessons" -> {
            LaunchedEffect(selectedCourseId, currentSupabaseUserId) {
                if (selectedCourseId.isNotBlank() && currentSupabaseUserId.isNotBlank()) {
                    syncEngine.pullCourseContent(selectedCourseId, currentSupabaseUserId)
                }
            }
            val activeCourseEntity = allCoursesForManagement.firstOrNull { it.id == selectedCourseId }
            val dbSections by remember(curriculumRepository, selectedCourseId) {
                if (selectedCourseId.isBlank()) flowOf(emptyList())
                else curriculumRepository.observeSections(selectedCourseId, includeUnpublished = false)
            }.collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)
            val dbLessons by remember(curriculumRepository, selectedCourseId) {
                if (selectedCourseId.isBlank()) flowOf(emptyList())
                else curriculumRepository.observeLessons(selectedCourseId, includeUnpublished = false)
            }.collectAsStateWithLifecycle(initialValue = emptyList(), context = Dispatchers.Main)

            if (activeCourseEntity != null && dbSections.isNotEmpty() && dbLessons.isNotEmpty()) {
                val dbChapters = remember(dbSections, dbLessons) {
                    dbSections.map { sec ->
                        Chapter(
                            title = sec.title,
                            lessons = dbLessons.filter { it.sectionId == sec.id }
                                .sortedBy { it.sortOrder }
                                .mapIndexed { idx, l ->
                                    Lesson(
                                        id = l.legacyLessonNumber ?: (idx + 1),
                                        title = l.title,
                                        videoUrl = l.mediaUrl.orEmpty(),
                                        duration = l.duration
                                    )
                                }
                        )
                    }
                }
                val orderedAll = remember(dbSections, dbLessons) {
                    dbSections.flatMap { sec ->
                        dbLessons.filter { it.sectionId == sec.id }.sortedBy { it.sortOrder }
                    }
                }
                LessonCatalogueScreen(
                    chapters = dbChapters,
                    completedLessons = completedLessons,
                    onLessonSelected = { chosen ->
                        val matched = orderedAll.firstOrNull {
                            (it.legacyLessonNumber ?: -1) == chosen.id && it.title == chosen.title
                        } ?: orderedAll.firstOrNull { it.title == chosen.title }
                        if (matched != null) {
                            selectedManagedCourse = activeCourseEntity
                            phase3OrderedLessons = orderedAll
                            selectedPhase3Lesson = matched
                            phase3ReturnScreen = "lessons"
                            currentScreen = "enhancedLessonViewer"
                        } else {
                            selectedLesson = chosen
                            currentScreen = "video"
                        }
                    },
                    onOpenQuiz = {
                        selectedManagedCourse = activeCourseEntity
                        phase3ReturnScreen = "lessons"
                        currentScreen = "dynamicQuiz"
                    },
                    onOpenQuizHistory = {
                        selectedManagedCourse = activeCourseEntity
                        phase3ReturnScreen = "lessons"
                        currentScreen = "assignments"
                    },
                    secondaryActionLabel = "Assignments",
                    onBack = {
                        currentScreen = "details"
                    }
                )
            } else {
                LessonCatalogueScreen(
                    chapters = androidChapters,
                    completedLessons = completedLessons,
                    onLessonSelected = { lesson ->
                        selectedLesson = lesson
                        currentScreen = "video"
                    },
                    onOpenQuiz = {
                        currentScreen = "quiz"
                    },
                    onOpenQuizHistory = {
                        currentScreen = "quizHistory"
                    },
                    onBack = {
                        currentScreen = "details"
                    }
                )
            }
        }

        "video" -> {
            selectedLesson?.let { lesson ->

                VideoLessonScreen(
                    lesson = lesson,

                    onMarkCompleted = {
                        if (normalizedUserEmail.isBlank()) return@VideoLessonScreen
                        selectedCourse?.let { course ->

                            scope.launch {
                                val effectiveCourse = if (course.id.isBlank() && selectedCourseId.isNotBlank()) {
                                    course.copy(id = selectedCourseId)
                                } else {
                                    course
                                }
                                val targetCourseId = resolveOrInsertCourseId(courseDao, effectiveCourse)
                                selectedCourse = effectiveCourse.copy(id = targetCourseId)

                                // Step 1: Save the completed lesson
                                lessonProgressDao.markLessonCompleted(
                                    LessonProgressEntity(
                                        userEmail = normalizedUserEmail,
                                        courseId = targetCourseId,
                                        lessonId = lesson.id,
                                        lessonTitle = lesson.title,
                                        completed = true
                                    )
                                )

                                // Step 2: Calculate total lessons
                                val totalLessons = androidChapters.sumOf {
                                    it.lessons.size
                                }

                                // Step 3: Include the lesson just completed
                                val updatedCompletedLessons =
                                    completedLessons + lesson.id

                                // Step 4: Calculate progress as a value between 0 and 1
                                val newProgress = if (totalLessons > 0) {
                                    updatedCompletedLessons.size.toFloat() /
                                            totalLessons
                                } else {
                                    0f
                                }

                                // Step 5: Save the new progress in the enrollments table
                                enrollmentDao.updateEnrollmentProgress(
                                    userEmail = normalizedUserEmail,
                                    courseId = targetCourseId,
                                    newProgress = newProgress
                                )

                                // Step 6: Return to the lesson catalogue
                                currentScreen = "lessons"
                            }
                        }
                    },

                    onBack = {
                        currentScreen = "lessons"
                    }
                )
            }
        }

        "quiz" -> {
            QuizScreen(
                questions = androidQuizQuestions,

                onSubmit = { answers ->

                    // Calculate the quiz result
                    val calculatedResult = calculateQuizResult(
                        questions = androidQuizQuestions,
                        selectedAnswers = answers
                    )

                    // Display the result
                    quizResult = calculatedResult

                    // Save the result in Room database
                    if (normalizedUserEmail.isNotBlank()) {
                        selectedCourse?.let { course ->

                            scope.launch {
                            val effectiveCourse = if (course.id.isBlank() && selectedCourseId.isNotBlank()) {
                                course.copy(id = selectedCourseId)
                            } else {
                                course
                            }
                            val targetCourseId = resolveOrInsertCourseId(courseDao, effectiveCourse)
                            selectedCourse = effectiveCourse.copy(id = targetCourseId)

                            quizResultDao.insertQuizResult(
                                QuizResultEntity(
                                    courseId = targetCourseId,
                                    courseTitle = effectiveCourse.title,
                                    userEmail = normalizedUserEmail,
                                    totalQuestions = calculatedResult.totalQuestions,
                                    correctAnswers = calculatedResult.correctAnswers,
                                    incorrectAnswers = calculatedResult.incorrectAnswers,
                                    unanswered = calculatedResult.unanswered,
                                    percentage = calculatedResult.percentage
                                )
                            )
                            }
                        }
                    }

                    // Navigate to the result screen
                    currentScreen = "quizResult"
                },

                onBack = {
                    currentScreen = "lessons"
                }
            )
        }

        "quizResult" -> {
            quizResult?.let { result ->

                QuizResultScreen(
                    result = result,

                    onRetry = {
                        quizResult = null
                        currentScreen = "quiz"
                    },

                    onHome = {
                        quizResult = null
                        currentScreen = "dashboard"
                    }
                )
            }
        }

        "quizHistory" -> {
            QuizHistoryScreen(
                results = quizHistory,
                onBack = {
                    currentScreen = "lessons"
                }
            )
        }

        "profile" -> {
            ProfileScreen(
                user = userProfile,
                isSaving = isProfileSaving,
                saveSuccess = profileSaveSuccess,
                saveError = profileSaveError,
                onClearStatus = {
                    profileSaveSuccess = false
                    profileSaveError = null
                },
                onSave = { name, phone, bio ->
                    if (isProfileSaving) return@ProfileScreen

                    userProfile?.let { user ->

                        scope.launch {
                            isProfileSaving = true
                            profileSaveSuccess = false
                            profileSaveError = null

                            userDao.updateUser(
                                userId = user.id,
                                name = name.trim(),
                                phone = phone.trim(),
                                bio = bio.trim(),
                                role = user.role
                            )

                            try {
                                SupabaseProfileRepository().updateCurrentUserProfile(
                                    fullName = name,
                                    phone = phone,
                                    bio = bio
                                )
                                profileSaveSuccess = true
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                val errorMessage =
                                    "Cloud profile sync failed: ${e.message ?: "Please try again."}"
                                profileSaveError = errorMessage
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(
                                        context,
                                        errorMessage,
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            } finally {
                                isProfileSaving = false
                            }
                        }
                    }
                },
                onBack = {
                    profileSaveSuccess = false
                    profileSaveError = null
                    currentScreen = "dashboard"
                },
                onLogout = performLogout
            )
        }

        "notifications" -> {
            NotificationsScreen(
                announcements = announcements,
                onMarkAsRead = { announcementId ->

                    scope.launch {
                        announcementDao.markAsRead(announcementId)
                    }
                },
                onMarkAllAsRead = {

                    scope.launch {
                        announcementDao.markAllAsRead()
                    }
                },
                onDelete = { announcementId ->

                    scope.launch {
                        announcementDao.deleteAnnouncement(announcementId)
                    }
                },
                onBack = {
                    currentScreen = "dashboard"
                }
            )
        }

        "createAnnouncement" -> {
            AnnouncementScreen(
                onPublish = { title, message, courseTitle ->

                    scope.launch {
                        val trimmedCourseTitle = courseTitle.trim()
                        val resolvedCourseId = if (
                            trimmedCourseTitle.isNotBlank() &&
                            courseDao.countCoursesByTitle(trimmedCourseTitle) == 1
                        ) {
                            courseDao.getCourseByTitleOnce(trimmedCourseTitle)?.id
                        } else {
                            null
                        }

                        announcementDao.insertAnnouncement(
                            AnnouncementEntity(
                                title = title,
                                message = message,
                                courseId = resolvedCourseId,
                                courseTitle = trimmedCourseTitle
                            )
                        )

                        NotificationHelper.showNotification(
                            context = context,
                            title = title,
                            message = message,
                            notificationId = System.currentTimeMillis().toInt()
                        )

                        currentScreen = "notifications"
                    }
                },
                onBack = {
                    currentScreen = "dashboard"
                }
            )
        }

        "userManagement" -> {
            if (!isProfileResolved) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = RoyalNavy)
                }
            } else if (AuthRoles.canManageUsers(normalizeUserRole(userProfile?.role))) {

                UserManagementScreen(
                    users = allUsers,
                    onUpdateRole = { userId, newRole ->
                        scope.launch {
                            val targetUser = allUsers.firstOrNull { it.id == userId }
                                ?: return@launch
                            val updateResult = authRepository.updateUserRole(
                                actorRole = userProfile?.role,
                                targetUser = targetUser,
                                newRole = newRole
                            )
                            updateResult.onFailure { err ->
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(
                                        context,
                                        err.message ?: "Role update failed.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    },
                    onBack = {
                        currentScreen = "dashboard"
                    }
                )

            } else {
                LaunchedEffect(Unit) {
                    currentScreen = "dashboard"
                }
            }
        }

        "courseManagement" -> {
            if (!isProfileResolved) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = RoyalNavy)
                }
            } else if (AuthRoles.canManageCourses(normalizeUserRole(userProfile?.role))) {
                CourseManagementScreen(
                    courses = allCoursesForManagement,

                    onAddCourse = { title, instructor, description, duration, category ->
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val uid = currentSupabaseUserId.ifBlank { null }
                            val newCourse = CourseEntity(
                                title = title,
                                instructor = instructor,
                                description = description,
                                duration = duration,
                                category = category,
                                status = "published",
                                instructorId = uid,
                                enrollmentType = "open",
                                updatedAt = now,
                                syncSource = if (uid != null) "PENDING_UPLOAD" else "LEGACY_LOCAL"
                            )
                            courseDao.insertCourse(newCourse)
                            if (uid != null) {
                                syncEngine.enqueueCourseUpsert(
                                    ownerUserId = uid,
                                    ownerEmail = normalizedUserEmail,
                                    course = newCourse,
                                    isCreate = true
                                )
                            }
                        }
                    },

                    onUpdateCourse = { courseId, title, instructor, description, duration, category ->
                        scope.launch {
                            val existing = courseDao.getCourseByIdOnce(courseId)
                            val now = System.currentTimeMillis()
                            courseDao.updateCourseDetailsById(
                                courseId = courseId,
                                title = title,
                                instructor = instructor,
                                description = description,
                                duration = duration,
                                category = category,
                                updatedAt = now
                            )
                            val uid = currentSupabaseUserId.ifBlank { null }
                            if (uid != null && existing != null) {
                                syncEngine.enqueueCourseUpsert(
                                    ownerUserId = uid,
                                    ownerEmail = normalizedUserEmail,
                                    course = existing.copy(
                                        title = title,
                                        instructor = instructor,
                                        description = description,
                                        duration = duration,
                                        category = category,
                                        updatedAt = now
                                    ),
                                    isCreate = false,
                                    baseUpdatedAt = existing.updatedAt
                                )
                            }
                        }
                    },

                    onArchiveCourse = { course ->
                        scope.launch {
                            val existing = courseDao.getCourseByIdOnce(course.id) ?: course
                            val now = System.currentTimeMillis()
                            courseDao.archiveCourse(
                                courseId = course.id,
                                archivedAt = now,
                                updatedAt = now
                            )
                            val uid = currentSupabaseUserId.ifBlank { null }
                            if (uid != null) {
                                syncEngine.enqueueCourseUpsert(
                                    ownerUserId = uid,
                                    ownerEmail = normalizedUserEmail,
                                    course = existing.copy(isArchived = true, status = "archived", archivedAt = now, updatedAt = now),
                                    isCreate = false,
                                    baseUpdatedAt = existing.updatedAt
                                )
                            }
                        }
                    },

                    onRestoreCourse = { course ->
                        scope.launch {
                            val existing = courseDao.getCourseByIdOnce(course.id) ?: course
                            val now = System.currentTimeMillis()
                            courseDao.restoreCourse(
                                courseId = course.id,
                                updatedAt = now
                            )
                            val uid = currentSupabaseUserId.ifBlank { null }
                            if (uid != null) {
                                syncEngine.enqueueCourseUpsert(
                                    ownerUserId = uid,
                                    ownerEmail = normalizedUserEmail,
                                    course = existing.copy(isArchived = false, status = "published", archivedAt = null, updatedAt = now),
                                    isCreate = false,
                                    baseUpdatedAt = existing.updatedAt
                                )
                            }
                        }
                    },

                    onUpdateCourseMetadata = { courseId, title, instructor, description, duration, category, status, thumbnailUrl, enrollmentType ->
                        scope.launch {
                            when (
                                val res = courseCatalogRepository.updateCourseMetadata(
                                    actorRole = userProfile?.role,
                                    actorUserId = currentSupabaseUserId.ifBlank { null },
                                    actorEmail = normalizedUserEmail.ifBlank { null },
                                    courseId = courseId,
                                    title = title,
                                    instructor = instructor,
                                    description = description,
                                    duration = duration,
                                    category = category,
                                    status = status,
                                    thumbnailUrl = thumbnailUrl,
                                    enrollmentType = enrollmentType
                                )
                            ) {
                                is LmsResult.Success -> Toast.makeText(context, "Course updated.", Toast.LENGTH_SHORT).show()
                                is LmsResult.Failure -> Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                            }
                        }
                    },

                    onOpenCurriculum = { course ->
                        selectedManagedCourse = course
                        phase3ReturnScreen = "courseManagement"
                        currentScreen = "curriculumManagement"
                    },

                    onOpenQuizzes = { course ->
                        selectedManagedCourse = course
                        phase3ReturnScreen = "courseManagement"
                        currentScreen = "quizManagement"
                    },

                    onOpenAssignments = { course ->
                        selectedManagedCourse = course
                        phase3ReturnScreen = "courseManagement"
                        currentScreen = "assignments"
                    },

                    onOpenEnrollments = { course ->
                        selectedManagedCourse = course
                        phase3ReturnScreen = "courseManagement"
                        currentScreen = "enrollmentManagement"
                    },

                    courseConflicts = courseConflicts,
                    resolvingCourseIds = resolvingCourseIds,
                    conflictStatusMessage = conflictStatusMessage,
                    onUseServerVersion = { op ->
                        val uid = currentSupabaseUserId.trim()
                        if (uid.isNotEmpty() && uid == op.ownerUserId && AuthRoles.canManageCourses(normalizeUserRole(userProfile?.role))) {
                            resolvingCourseIds = resolvingCourseIds + op.entityId
                            conflictStatusMessage = null
                            scope.launch {
                                try {
                                    val resolved = syncEngine.resolveConflictUseServer(op.id, uid)
                                    conflictStatusMessage = if (resolved) {
                                        "Applied server version for course."
                                    } else {
                                        "Unable to apply server version. Please try again."
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (e: Exception) {
                                    conflictStatusMessage = "Failed to apply server version: ${SyncPayloadSanitizer.sanitizeErrorMessage(e.message)}"
                                } finally {
                                    resolvingCourseIds = resolvingCourseIds - op.entityId
                                }
                            }
                        }
                    },
                    onRetryLocalVersion = { op ->
                        val uid = currentSupabaseUserId.trim()
                        if (uid.isNotEmpty() && uid == op.ownerUserId && AuthRoles.canManageCourses(normalizeUserRole(userProfile?.role))) {
                            resolvingCourseIds = resolvingCourseIds + op.entityId
                            conflictStatusMessage = null
                            scope.launch {
                                try {
                                    val reset = syncEngine.resolveConflictRetryLocal(op.id, uid)
                                    if (!reset) {
                                        conflictStatusMessage = "Unable to queue local version for retry."
                                    } else {
                                        val run = syncEngine.processPendingOperations(expectedOwnerUserId = uid)
                                        conflictStatusMessage = when {
                                            run.conflicted > 0 -> "Conflict persisted: server version changed again."
                                            run.failedPermanent > 0 -> "Retry failed permanently. Review sync status."
                                            run.succeeded > 0 -> "Local version synced to server."
                                            run.retried > 0 -> "Local version queued for retry when online."
                                            else -> "Local version queued for sync."
                                        }
                                    }
                                } catch (ce: CancellationException) {
                                    throw ce
                                } catch (e: Exception) {
                                    conflictStatusMessage = "Failed to retry local version: ${SyncPayloadSanitizer.sanitizeErrorMessage(e.message)}"
                                } finally {
                                    resolvingCourseIds = resolvingCourseIds - op.entityId
                                }
                            }
                        }
                    },

                    onBack = {
                        currentScreen = "dashboard"
                    }
                )
            } else {
                LaunchedEffect(Unit) {
                    currentScreen = "dashboard"
                }
            }
        }

        "curriculumManagement" -> {
            selectedManagedCourse?.let { course ->
                CurriculumManagementScreen(
                    course = course,
                    curriculumRepository = curriculumRepository,
                    actorRole = userProfile?.role,
                    actorUserId = currentSupabaseUserId.ifBlank { null },
                    actorEmail = normalizedUserEmail.ifBlank { null },
                    fileTransferManager = fileTransferManager,
                    onPreviewLesson = { lesson ->
                        scope.launch {
                            val ordered = curriculumRepository.getOrderedLessons(course.id, includeUnpublished = true)
                            phase3OrderedLessons = ordered
                            selectedPhase3Lesson = lesson
                            phase3ReturnScreen = "curriculumManagement"
                            currentScreen = "enhancedLessonViewer"
                        }
                    },
                    onBack = { currentScreen = phase3ReturnScreen }
                )
            } ?: LaunchedEffect(Unit) { currentScreen = "courseManagement" }
        }

        "enhancedLessonViewer" -> {
            val course = selectedManagedCourse
            val lesson = selectedPhase3Lesson
            if (course != null && lesson != null) {
                val activeEnr = userEnrollments.firstOrNull { it.courseId == course.id }
                val canComplete = activeEnr != null && activeEnr.status in com.example.learnhub.lms.EnrollmentStatus.ACTIVE_LIKE
                EnhancedLessonViewerScreen(
                    course = course,
                    orderedLessons = phase3OrderedLessons.ifEmpty { listOf(lesson) },
                    initialLesson = lesson,
                    curriculumRepository = curriculumRepository,
                    userEmail = normalizedUserEmail,
                    userId = currentSupabaseUserId.ifBlank { null },
                    canMarkComplete = canComplete,
                    fileTransferManager = fileTransferManager,
                    onBack = { currentScreen = phase3ReturnScreen }
                )
            } else {
                LaunchedEffect(Unit) { currentScreen = "dashboard" }
            }
        }

        "quizManagement" -> {
            selectedManagedCourse?.let { course ->
                QuizManagementScreen(
                    course = course,
                    quizRepository = quizRepository,
                    actorRole = userProfile?.role,
                    actorUserId = currentSupabaseUserId.ifBlank { null },
                    actorEmail = normalizedUserEmail.ifBlank { null },
                    onBack = { currentScreen = phase3ReturnScreen }
                )
            } ?: LaunchedEffect(Unit) { currentScreen = "courseManagement" }
        }

        "dynamicQuiz" -> {
            selectedManagedCourse?.let { course ->
                DynamicQuizScreen(
                    course = course,
                    quizRepository = quizRepository,
                    userEmail = normalizedUserEmail,
                    userId = currentSupabaseUserId.ifBlank { null },
                    userRole = userProfile?.role,
                    onBack = { currentScreen = phase3ReturnScreen }
                )
            } ?: LaunchedEffect(Unit) { currentScreen = "dashboard" }
        }

        "assignments" -> {
            selectedManagedCourse?.let { course ->
                val canManage = LmsAuthorization.canManageCourse(
                    actorRole = userProfile?.role,
                    actorUserId = currentSupabaseUserId.ifBlank { null },
                    actorEmail = normalizedUserEmail.ifBlank { null },
                    course = course
                )
                AssignmentsScreen(
                    course = course,
                    assignmentRepository = assignmentRepository,
                    userEmail = normalizedUserEmail,
                    userId = currentSupabaseUserId.ifBlank { null },
                    userRole = userProfile?.role,
                    canManage = canManage,
                    fileTransferManager = fileTransferManager,
                    onBack = { currentScreen = phase3ReturnScreen }
                )
            } ?: LaunchedEffect(Unit) { currentScreen = "dashboard" }
        }

        "enrollmentManagement" -> {
            selectedManagedCourse?.let { course ->
                EnrollmentManagementScreen(
                    course = course,
                    enrollmentRepository = lmsEnrollmentRepository,
                    actorRole = userProfile?.role,
                    actorUserId = currentSupabaseUserId.ifBlank { null },
                    actorEmail = normalizedUserEmail.ifBlank { null },
                    onBack = { currentScreen = phase3ReturnScreen }
                )
            } ?: LaunchedEffect(Unit) { currentScreen = "courseManagement" }
        }

        "lmsAnnouncements" -> {
            LmsAnnouncementsScreen(
                courses = allCoursesForManagement,
                enrolledCourseIds = enrolledCourseIds,
                announcementRepository = lmsAnnouncementRepository,
                actorRole = userProfile?.role,
                actorUserId = currentSupabaseUserId.ifBlank { null },
                actorEmail = normalizedUserEmail.ifBlank { null },
                onBack = { currentScreen = "dashboard" }
            )
        }

        "legacyReconciliation" -> {
            if (!isProfileResolved) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = RoyalNavy)
                }
            } else if (AuthRoles.canReconcileLegacy(normalizeUserRole(userProfile?.role))) {
                LegacyReconciliationScreen(
                    unresolvedEnrollments = allUnresolvedEnrollments,
                    unresolvedLessonProgress = allUnresolvedLessonProgress,
                    authenticatedUsers = allUsers,
                    courses = allCoursesForManagement,
                    statusMessage = reconciliationStatusMessage,
                    onReconcileEnrollment = { legacyId, userUuid, courseId ->
                        scope.launch {
                            reconciliationStatusMessage = try {
                                reconciliationRepository.reconcileUnresolvedEnrollment(
                                    legacyId = legacyId,
                                    selectedUserSupabaseId = userUuid,
                                    selectedCourseId = courseId
                                )
                                "Enrollment #$legacyId assigned."
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                "Reconciliation failed: ${e.message}"
                            }
                        }
                    },
                    onDiscardEnrollment = { legacyId ->
                        scope.launch {
                            reconciliationStatusMessage = try {
                                reconciliationRepository.discardUnresolvedEnrollment(legacyId)
                                "Enrollment #$legacyId discarded."
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                "Discard failed: ${e.message}"
                            }
                        }
                    },
                    onReconcileLessonProgress = { legacyId, userUuid, courseId ->
                        scope.launch {
                            reconciliationStatusMessage = try {
                                reconciliationRepository.reconcileUnresolvedLessonProgress(
                                    legacyId = legacyId,
                                    selectedUserSupabaseId = userUuid,
                                    selectedCourseId = courseId
                                )
                                "Lesson progress #$legacyId assigned."
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                "Reconciliation failed: ${e.message}"
                            }
                        }
                    },
                    onDiscardLessonProgress = { legacyId ->
                        scope.launch {
                            reconciliationStatusMessage = try {
                                reconciliationRepository.discardUnresolvedLessonProgress(legacyId)
                                "Lesson progress #$legacyId discarded."
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (e: Exception) {
                                "Discard failed: ${e.message}"
                            }
                        }
                    },
                    onBack = {
                        reconciliationStatusMessage = null
                        currentScreen = "dashboard"
                    }
                )
            } else {
                LaunchedEffect(Unit) {
                    currentScreen = "dashboard"
                }
            }
        }

        "adminWorkspace" -> {
            if (!isProfileResolved) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = RoyalNavy)
                }
            } else if (AuthRoles.canAccessAdminConsole(normalizeUserRole(userProfile?.role))) {
                AdminWorkspaceScreen(
                    viewModel = adminWorkspaceViewModel,
                    onBack = { currentScreen = "dashboard" },
                    onUnauthorized = { currentScreen = "dashboard" }
                )
            } else {
                LaunchedEffect(Unit) {
                    currentScreen = "dashboard"
                }
            }
        }

        "facultyWorkspace" -> {
            if (!isProfileResolved) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = RoyalNavy)
                }
            } else if (
                AuthRoles.canAccessFacultyWorkspace(normalizeUserRole(userProfile?.role)) ||
                AuthRoles.isAdmin(normalizeUserRole(userProfile?.role))
            ) {
                FacultyWorkspaceScreen(
                    viewModel = facultyWorkspaceViewModel,
                    onBack = { currentScreen = "dashboard" },
                    onUnauthorized = { currentScreen = "dashboard" },
                    onOpenCourseCurriculum = { courseId ->
                        scope.launch {
                            if (currentSupabaseUserId.isNotBlank()) {
                                syncEngine.pullCourseContent(courseId, currentSupabaseUserId)
                            }
                            val course = allCoursesForManagement.firstOrNull { it.id == courseId }
                                ?: database.courseDao().getCourseByIdOnce(courseId)
                            if (course != null) {
                                selectedManagedCourse = course
                                phase3ReturnScreen = "facultyWorkspace"
                                currentScreen = "curriculumManagement"
                            }
                        }
                    },
                    onOpenCourseAssignments = { courseId ->
                        scope.launch {
                            if (currentSupabaseUserId.isNotBlank()) {
                                syncEngine.pullCourseContent(courseId, currentSupabaseUserId)
                            }
                            val course = allCoursesForManagement.firstOrNull { it.id == courseId }
                                ?: database.courseDao().getCourseByIdOnce(courseId)
                            if (course != null) {
                                selectedManagedCourse = course
                                phase3ReturnScreen = "facultyWorkspace"
                                currentScreen = "assignments"
                            }
                        }
                    }
                )
            } else {
                LaunchedEffect(Unit) {
                    currentScreen = "dashboard"
                }
            }
        }
    }
    }

    if (activeBottomTabIndex >= 0) {
        Scaffold(
            containerColor = AppBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                LearnHubBottomBar(
                    selectedTab = activeBottomTabIndex,
                    onSelectTab = { index ->
                        if (currentScreen == "profile" && index != 3) {
                            profileSaveSuccess = false
                            profileSaveError = null
                        }
                        currentScreen = primaryTabScreens[index]
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                renderScreenContent()
            }
        }
    } else {
        renderScreenContent()
    }
}




internal fun formatAuthErrorMessage(
    prefix: String,
    error: Exception,
    fallback: String
): String {
    val rawMessage = error.message.orEmpty()
    val detail = when {
        rawMessage.contains("over_email_send_rate_limit", ignoreCase = true) ||
            rawMessage.contains("email rate limit", ignoreCase = true) ->
            "Email sending limit reached on Supabase. Please wait and try again, or disable 'Confirm email' / configure Custom SMTP in Supabase Auth settings."
        rawMessage.contains("email_not_confirmed", ignoreCase = true) ->
            "Please verify your email address before logging in."
        rawMessage.contains("invalid_credentials", ignoreCase = true) ->
            "Invalid email or password."
        rawMessage.contains("user_already_exists", ignoreCase = true) ||
            rawMessage.contains("already registered", ignoreCase = true) ->
            "An account with this email already exists."
        rawMessage.isNotBlank() -> rawMessage
        else -> fallback
    }
    return "$prefix: $detail"
}


@Composable
fun LoginScreen(
    onLogin: (String, String) -> Unit,
    onRegister: () -> Unit,
    isLoading: Boolean = false,
    statusMessage: String? = null,
    onGoogleSignIn: () -> Unit = {},
    onOpenOtpLogin: () -> Unit = {}
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftSkyGradient)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Roshani Forest-to-Terracotta Hero Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = ForestGreen
        ) {
            Column(
                modifier = Modifier
                    .background(HeroNavyGradient)
                    .padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                RoshaniBrandLogo(size = 86.dp)

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "WELCOME TO",
                    style = MaterialTheme.typography.labelMedium,
                    color = TerracottaSoft,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.6.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "ROSHANI TECHNOLOGIES",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = WarmIvory
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Draw. Model. Build.",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarmCream.copy(alpha = 0.9f),
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Crisp Form Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "LOGIN",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = NavyAbyss,
                    letterSpacing = 1.sp
                )

                if (!statusMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer
                    ) {
                        Text(
                            text = statusMessage,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email ID") },
                    leadingIcon = { EmailIcon(tint = SteelBlue) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = learnHubTextFieldColors(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email
                    )
                )

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    leadingIcon = { LockIcon(tint = SteelBlue) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = learnHubTextFieldColors(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    )
                )

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = {
                        onLogin(email.trim(), password)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    enabled = !isLoading && email.isNotBlank() && password.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalNavy,
                        contentColor = PureWhite,
                        disabledContainerColor = MistBlue.copy(alpha = 0.45f),
                        disabledContentColor = PureWhite.copy(alpha = 0.85f)
                    )
                ) {
                    Text(
                        text = if (isLoading) "LOGGING IN..." else "LOGIN",
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = onGoogleSignIn,
                    enabled = !isLoading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, OutlineBorder)
                ) {
                    Text(
                        text = "Continue with Google",
                        color = NavyAbyss,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                TextButton(
                    onClick = onOpenOtpLogin,
                    enabled = !isLoading
                ) {
                    Text(
                        text = "Sign in with Email OTP",
                        color = RoyalNavy,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                TextButton(
                    onClick = onRegister,
                    enabled = !isLoading
                ) {
                    Text(
                        text = "Don't have an account? Click to register",
                        color = SteelBlue,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun OtpVerificationScreen(
    isLoading: Boolean = false,
    statusMessage: String? = null,
    onSendOtp: (email: String, isResend: Boolean) -> Unit,
    onVerifyOtp: (email: String, code: String) -> Unit,
    onBack: () -> Unit
) {
    var email by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }
    var otpRequested by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftSkyGradient)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        LearnHubTopBar(
            title = "Email OTP Verification",
            subtitle = "Verify your identity with a one-time passcode",
            onBack = onBack
        )

        Spacer(modifier = Modifier.height(12.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (!statusMessage.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = SurfaceTint,
                        border = BorderStroke(1.dp, OutlineBorder)
                    ) {
                        Text(
                            text = statusMessage,
                            color = NavyAbyss,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        otpRequested = false
                    },
                    label = { Text("Email Address") },
                    leadingIcon = { EmailIcon(tint = SteelBlue) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = learnHubTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email)
                )

                Button(
                    onClick = {
                        val isResendCall = otpRequested
                        otpRequested = true
                        onSendOtp(email.trim(), isResendCall)
                    },
                    enabled = !isLoading && email.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalNavy,
                        contentColor = PureWhite
                    )
                ) {
                    Text(
                        text = if (otpRequested) "SEND NEW OTP" else "SEND OTP",
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedTextField(
                    value = otpCode,
                    onValueChange = { input ->
                        otpCode = input.filter { it.isDigit() }.take(8)
                    },
                    label = { Text("6-Digit Verification Code") },
                    leadingIcon = { LockIcon(tint = SteelBlue) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = learnHubTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )

                Button(
                    onClick = { onVerifyOtp(email.trim(), otpCode.trim()) },
                    enabled = !isLoading && email.isNotBlank() && otpCode.length >= 6,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SteelBlue,
                        contentColor = PureWhite
                    )
                ) {
                    Text(
                        text = if (isLoading) "VERIFYING..." else "VERIFY & SIGN IN",
                        fontWeight = FontWeight.Bold
                    )
                }

                TextButton(
                    onClick = { onSendOtp(email.trim(), true) },
                    enabled = !isLoading && email.isNotBlank(),
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text(
                        text = "Resend OTP Code",
                        color = RoyalNavy,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}


@Composable
fun RegisterScreen(
    onRegister: (String, String, String) -> Unit,
    onLogin: () -> Unit,
    isLoading: Boolean = false
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SoftSkyGradient)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(26.dp),
            color = ForestGreen
        ) {
            Column(
                modifier = Modifier
                    .background(HeroNavyGradient)
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                RoshaniBrandLogo(size = 76.dp)

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Create Account",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = WarmIvory
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "Join Roshani Technologies and start learning today",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarmCream.copy(alpha = 0.9f)
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Full Name") },
                    leadingIcon = { PersonIcon(tint = SteelBlue) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = learnHubTextFieldColors()
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email Address") },
                    leadingIcon = { EmailIcon(tint = SteelBlue) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = learnHubTextFieldColors(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email
                    )
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    leadingIcon = { LockIcon(tint = SteelBlue) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = learnHubTextFieldColors(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false
                    )
                )

                Spacer(modifier = Modifier.height(22.dp))

                Button(
                    onClick = {
                        onRegister(name.trim(), email.trim(), password)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    enabled = !isLoading && name.isNotBlank() && email.isNotBlank() && password.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RoyalNavy,
                        contentColor = PureWhite,
                        disabledContainerColor = MistBlue.copy(alpha = 0.45f),
                        disabledContentColor = PureWhite.copy(alpha = 0.85f)
                    )
                ) {
                    Text(
                        text = if (isLoading) "CREATING ACCOUNT..." else "CREATE ACCOUNT",
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                TextButton(
                    onClick = onLogin,
                    enabled = !isLoading
                ) {
                    Text(
                        text = "Already have an account? Login",
                        color = SteelBlue,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}


@Composable
fun CourseCatalogueScreen(
    courses: List<Course> = emptyList(),
    enrolledCourseIds: Set<String> = emptySet(),
    isLoading: Boolean = false,
    isSyncingCloud: Boolean = false,
    cloudSyncMessage: String? = null,
    onSyncCloudCourses: (() -> Unit)? = null,
    onCourseSelected: (Course) -> Unit,
    onBack: () -> Unit
) {
    var searchText by remember { mutableStateOf("") }
    var selectedCategoryKey by remember { mutableStateOf(CourseCatalogueCategory.PDM.id) }
    val listState = rememberLazyListState()

    val pdmCourses = remember(courses) {
        courses.filter { CourseCatalogueCategory.PDM.matches(it.category) }
    }
    val aecCourses = remember(courses) {
        courses.filter { CourseCatalogueCategory.AEC.matches(it.category) }
    }
    val proCourses = remember(courses) {
        courses.filter { CourseCatalogueCategory.PRO.matches(it.category) }
    }
    val otherCourses = remember(courses) {
        courses.filter { CourseCatalogueCategory.fromRawCategory(it.category) == null }
    }

    LaunchedEffect(pdmCourses.size, aecCourses.size, proCourses.size, otherCourses.size) {
        if (selectedCategoryKey == CourseCatalogueCategory.PDM.id &&
            pdmCourses.isEmpty() &&
            aecCourses.isEmpty() &&
            proCourses.isEmpty() &&
            otherCourses.isNotEmpty()
        ) {
            selectedCategoryKey = "OTHER"
        } else if (selectedCategoryKey == "OTHER" && otherCourses.isEmpty()) {
            selectedCategoryKey = CourseCatalogueCategory.PDM.id
        }
    }

    LaunchedEffect(selectedCategoryKey) {
        listState.scrollToItem(0)
    }

    val tabCategories = remember(otherCourses.isNotEmpty()) {
        buildList {
            add(CourseCatalogueCategory.PDM.id)
            add(CourseCatalogueCategory.AEC.id)
            add(CourseCatalogueCategory.PRO.id)
            if (otherCourses.isNotEmpty()) {
                add("OTHER")
            }
        }
    }

    val activeCatalogueCategory = CourseCatalogueCategory.fromRawCategory(selectedCategoryKey)
    val categoryScopedCourses = remember(
        selectedCategoryKey,
        pdmCourses,
        aecCourses,
        proCourses,
        otherCourses
    ) {
        when (selectedCategoryKey) {
            CourseCatalogueCategory.PDM.id -> pdmCourses
            CourseCatalogueCategory.AEC.id -> aecCourses
            CourseCatalogueCategory.PRO.id -> proCourses
            else -> otherCourses
        }
    }

    val filteredCourses = remember(categoryScopedCourses, searchText) {
        val q = searchText.trim()
        if (q.isEmpty()) {
            categoryScopedCourses
        } else {
            categoryScopedCourses.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.description.contains(q, ignoreCase = true) ||
                    it.instructor.contains(q, ignoreCase = true) ||
                    it.category.contains(q, ignoreCase = true)
            }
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
            title = "Choose your subjects",
            subtitle = "Explore courses and tap to view details",
            onBack = onBack,
            trailingContent = { RoshaniBrandLogo(size = 38.dp) }
        )

        LearnHubSearchBar(
            value = searchText,
            onValueChange = { searchText = it },
            placeholder = "Search courses in ${activeCatalogueCategory?.id ?: "catalogue"}..."
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Category Tabs (PDM, AEC, PRO)
        val selectedIndex = tabCategories.indexOf(selectedCategoryKey).coerceAtLeast(0)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            PrimaryScrollableTabRow(
                selectedTabIndex = selectedIndex,
                containerColor = PureWhite,
                contentColor = RoyalNavy,
                edgePadding = 8.dp,
                divider = {}
            ) {
                tabCategories.forEach { key ->
                    val catEnum = CourseCatalogueCategory.fromRawCategory(key)
                    val tabTitle = catEnum?.displayName ?: "Other Courses"
                    val tabCount = when (key) {
                        CourseCatalogueCategory.PDM.id -> pdmCourses.size
                        CourseCatalogueCategory.AEC.id -> aecCourses.size
                        CourseCatalogueCategory.PRO.id -> proCourses.size
                        else -> otherCourses.size
                    }
                    val isSelected = selectedCategoryKey == key
                    Tab(
                        selected = isSelected,
                        onClick = { selectedCategoryKey = key },
                        text = {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = tabTitle,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) RoyalNavy else TextSecondary,
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = if (catEnum != null) "${catEnum.id} • $tabCount" else "$tabCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) SteelBlue else TextSecondary
                                )
                            }
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Active Category Summary Banner
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = SurfaceTint,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = activeCatalogueCategory?.displayName ?: "Other Courses",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = NavyAbyss,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        color = IceSky,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = "${filteredCourses.size} Courses",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = RoyalNavy,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
                if (activeCatalogueCategory != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = activeCatalogueCategory.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        if (onSyncCloudCourses != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onSyncCloudCourses,
                    enabled = !isSyncingCloud,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = if (isSyncingCloud) "Syncing Cloud..." else "Sync Cloud Courses",
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (!cloudSyncMessage.isNullOrBlank()) {
                    val isSyncError = cloudSyncMessage.startsWith("Partial/offline") ||
                        cloudSyncMessage.contains("failed", ignoreCase = true)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = cloudSyncMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isSyncError) DangerRed else TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (isLoading && filteredCourses.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = PureWhite,
                        border = BorderStroke(1.dp, OutlineBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = RoyalNavy
                            )
                            Text(
                                text = "Loading courses...",
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else if (filteredCourses.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = PureWhite,
                        border = BorderStroke(1.dp, OutlineBorder)
                    ) {
                        Text(
                            text = "No courses found.",
                            color = TextSecondary,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            } else {
                items(
                    items = filteredCourses,
                    key = { it.id.ifBlank { "${it.category}_${it.title}_${it.instructor}" } },
                    contentType = { "catalogue_course" }
                ) { course ->
                    val isEnrolled = course.id.isNotBlank() && course.id in enrolledCourseIds
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (isEnrolled) 8.dp else 0.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = if (isEnrolled) SurfaceTint else PureWhite,
                            border = BorderStroke(
                                width = if (isEnrolled) 1.75.dp else 1.dp,
                                color = if (isEnrolled) RoyalNavy else OutlineBorder
                            ),
                            onClick = { onCourseSelected(course) }
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    SubjectImagePlaceholder(
                                        modifier = Modifier.size(56.dp),
                                        backgroundColor = if (isEnrolled) IceSky.copy(alpha = 0.65f) else CardSlateLight,
                                        iconTint = if (isEnrolled) RoyalNavy else SteelBlue
                                    )

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = course.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = NavyAbyss,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )

                                        Spacer(modifier = Modifier.height(3.dp))

                                        Text(
                                            text = "${course.duration} • ${course.instructor}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SteelBlue,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Surface(
                                        color = IceSky.copy(alpha = 0.7f),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = CourseCatalogueCategory.fromRawCategory(course.category)?.id
                                                ?: course.category,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = RoyalNavy,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                        )
                                    }
                                }

                                if (course.description.isNotBlank()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Text(
                                        text = course.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        if (isEnrolled) {
                            CheckBadge(
                                modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Button(
            onClick = onBack,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = RoyalNavy,
                contentColor = PureWhite
            )
        ) {
            Text("BACK TO DASHBOARD", fontWeight = FontWeight.Bold)
        }
    }
}


@Composable
fun CourseDetailsScreen(
    course: Course,
    isEnrolled: Boolean,
    onEnroll: () -> Unit,
    onStartLearning: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        LearnHubTopBar(
            title = course.title,
            subtitle = "${CourseCatalogueCategory.formatLabel(course.category)} • ${course.duration}",
            onBack = onBack
        )

        Spacer(modifier = Modifier.height(8.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            color = RoyalNavy
        ) {
            Box(
                modifier = Modifier
                    .background(HeroNavyGradient)
                    .padding(18.dp)
            ) {
                SubjectImagePlaceholder(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(144.dp),
                    backgroundColor = WarmIvory.copy(alpha = 0.14f),
                    iconTint = WarmIvory
                )
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "COURSE INFORMATION",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = SteelBlue
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Instructor: ${course.instructor}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = NavyAbyss,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Duration: ${course.duration}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = PureWhite,
            border = BorderStroke(1.dp, OutlineBorder)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "ABOUT THIS COURSE",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = SteelBlue
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = course.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = NavyAbyss
                )
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        Button(
            onClick = {
                if (isEnrolled) {
                    onStartLearning()
                } else {
                    onEnroll()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = RoyalNavy,
                contentColor = PureWhite
            )
        ) {
            Text(
                text = if (isEnrolled) "START LEARNING" else "ENROLL NOW",
                fontWeight = FontWeight.Bold
            )
        }
    }
}


@Composable
fun MyLearningScreen(
    enrolledCourses: List<Course>,
    onCourseSelected: (Course) -> Unit,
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
            title = "My Learning",
            subtitle = "${enrolledCourses.size} enrolled courses",
            onBack = onBack
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (enrolledCourses.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = SurfaceTint,
                border = BorderStroke(1.dp, IceSky)
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = "You haven't enrolled in any courses yet.",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = NavyAbyss
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Browse the course catalogue to enroll and track your progress.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                enrolledCourses.forEach { course ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 14.dp),
                        shape = RoundedCornerShape(18.dp),
                        color = PureWhite,
                        border = BorderStroke(1.dp, OutlineBorder),
                        onClick = { onCourseSelected(course) }
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SubjectImagePlaceholder(
                                modifier = Modifier.size(64.dp),
                                backgroundColor = IceSky.copy(alpha = 0.6f),
                                iconTint = RoyalNavy
                            )

                            Spacer(modifier = Modifier.width(14.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = course.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = NavyAbyss
                                )

                                Spacer(modifier = Modifier.height(4.dp))

                                Text(
                                    text = "Instructor: ${course.instructor}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                LinearProgressIndicator(
                                    progress = { course.progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50)),
                                    color = RoyalNavy,
                                    trackColor = IceSky
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = "${(course.progress * 100).toInt()}% Completed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SteelBlue,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
fun LessonCatalogueScreen(
    chapters: List<Chapter>,
    completedLessons: Set<Int>,
    onLessonSelected: (Lesson) -> Unit,
    onOpenQuiz: () -> Unit,
    onOpenQuizHistory: () -> Unit,
    onBack: () -> Unit,
    secondaryActionLabel: String = "Quiz History"
) {
    val totalLessons = chapters.sumOf { it.lessons.size }
    val progress = if (totalLessons > 0) {
        completedLessons.size.toFloat() / totalLessons
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .padding(20.dp)
    ) {
        LearnHubTopBar(
            title = "Course Lessons",
            subtitle = "$totalLessons Lessons • ${(progress * 100).toInt()}% Completed",
            onBack = onBack
        )

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(RoundedCornerShape(50)),
            color = RoyalNavy,
            trackColor = IceSky
        )

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onOpenQuiz,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = RoyalNavy,
                    contentColor = PureWhite
                )
            ) {
                Text("Take Quiz", fontWeight = FontWeight.SemiBold)
            }

            OutlinedButton(
                onClick = onOpenQuizHistory,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SteelBlue),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = PureWhite,
                    contentColor = RoyalNavy
                )
            ) {
                Text(secondaryActionLabel, fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Column(
            modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
            chapters.forEach { chapter ->
                Text(
                    text = chapter.title.uppercase(),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = SteelBlue,
                    letterSpacing = 0.6.sp
                )

                Spacer(modifier = Modifier.height(10.dp))

                chapter.lessons.forEach { lesson ->
                    val isCompleted = completedLessons.contains(lesson.id)

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = if (isCompleted) SurfaceTint else PureWhite,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isCompleted) SteelBlue else OutlineBorder
                        ),
                        onClick = { onLessonSelected(lesson) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlayCircleIcon(
                                containerColor = if (isCompleted) SuccessGreen else RoyalNavy,
                                size = 42.dp
                            )

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = lesson.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = NavyAbyss
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "${lesson.duration} • ${if (isCompleted) "Completed" else "Not completed"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isCompleted) SuccessGreen else TextSecondary
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Surface(
                                color = if (isCompleted) IceSky else SurfaceTint,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, OutlineBorder)
                            ) {
                                Text(
                                    text = "Open",
                                    color = RoyalNavy,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }
}


@Composable
fun VideoLessonScreen(
    lesson: Lesson,
    onMarkCompleted: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current

    val player = remember(lesson.videoUrl) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(
                MediaItem.fromUri(lesson.videoUrl)
            )
            prepare()
            playWhenReady = false
        }
    }

    DisposableEffect(player) {
        onDispose {
            player.release()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        LearnHubTopBar(
            title = lesson.title,
            subtitle = "Duration: ${lesson.duration}",
            onBack = onBack
        )

        Spacer(modifier = Modifier.height(8.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = NavyAbyss,
            border = BorderStroke(1.dp, RoyalNavy)
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        this.player = player
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                },
                update = { view ->
                    if (view.player !== player) {
                        view.player = player
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .clip(RoundedCornerShape(18.dp))
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = SurfaceTint,
            border = BorderStroke(1.dp, IceSky)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "LESSON NOTES",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = RoyalNavy
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Watch this lesson carefully and complete the learning activities.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NavyAbyss
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                onMarkCompleted()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = RoyalNavy,
                contentColor = PureWhite
            )
        ) {
            Text("MARK LESSON AS COMPLETED", fontWeight = FontWeight.Bold)
        }
    }
}

internal fun normalizeEmail(email: String): String = email.trim().lowercase()

internal fun resolveBackDestination(
    currentScreen: String,
    phase3ReturnScreen: String = "courseManagement"
): String? = when (currentScreen) {
    "login", "dashboard" -> null
    "otpVerification", "register" -> "login"
    "catalogue",
    "learning",
    "profile",
    "notifications",
    "userManagement",
    "courseManagement",
    "lmsAnnouncements",
    "legacyReconciliation",
    "adminWorkspace",
    "facultyWorkspace" -> "dashboard"
    "createAnnouncement" -> "notifications"
    "details" -> "catalogue"
    "lessons" -> "details"
    "video", "quiz", "quizHistory" -> "lessons"
    "quizResult" -> "dashboard"
    "curriculumManagement" -> "courseManagement"
    "enhancedLessonViewer",
    "quizManagement",
    "dynamicQuiz",
    "assignments",
    "enrollmentManagement" -> phase3ReturnScreen.takeIf { it.isNotBlank() && it != currentScreen } ?: "dashboard"
    else -> null
}

internal fun normalizeUserRole(rawRole: String?): String {
    return when (rawRole?.trim()?.lowercase()) {
        "admin" -> "Admin"
        "faculty" -> "Faculty"
        "instructor" -> "Instructor"
        "student" -> "Student"
        else -> "Student"
    }
}

internal suspend fun syncAuthenticatedUserProfile(
    userDao: UserDao,
    supabaseUserId: String,
    email: String,
    cloudProfile: SupabaseProfile
): UserEntity {
    val normalizedSupabaseUserId = supabaseUserId.trim()
    require(normalizedSupabaseUserId.isNotEmpty()) {
        "Authenticated Supabase user UUID must not be blank."
    }
    val normalizedProfileId = cloudProfile.id.trim()
    require(normalizedProfileId.isEmpty() || normalizedProfileId == normalizedSupabaseUserId) {
        "Cloud profile ID ($normalizedProfileId) does not match authenticated Supabase user UUID ($normalizedSupabaseUserId)."
    }

    val normalizedEmail = normalizeEmail(email)
    val existingUser = userDao.getUserBySupabaseIdOnce(normalizedSupabaseUserId)

    userDao.upsertUserBySupabaseId(
        UserEntity(
            id = existingUser?.id ?: 0,
            name = cloudProfile.fullName.ifBlank {
                existingUser?.name
                    ?: normalizedEmail.substringBefore("@")
            },
            email = normalizedEmail,
            phone = cloudProfile.phone
                ?: existingUser?.phone
                ?: "",
            bio = cloudProfile.bio
                ?: existingUser?.bio
                ?: "",
            role = normalizeUserRole(cloudProfile.role),
            supabaseUserId = normalizedSupabaseUserId
        )
    )

    return userDao.getUserBySupabaseIdOnce(normalizedSupabaseUserId)
        ?: error("Synchronized user profile missing for UUID=$normalizedSupabaseUserId")
}

internal suspend fun registerLocalUserProfile(
    userDao: UserDao,
    supabaseUserId: String,
    name: String,
    email: String
): UserEntity {
    val normalizedSupabaseUserId = supabaseUserId.trim()
    require(normalizedSupabaseUserId.isNotEmpty()) {
        "Registered Supabase user UUID must not be blank."
    }

    val normalizedEmail = normalizeEmail(email)
    val existingUser = userDao.getUserBySupabaseIdOnce(normalizedSupabaseUserId)

    userDao.upsertUserBySupabaseId(
        UserEntity(
            id = existingUser?.id ?: 0,
            name = name.trim(),
            email = normalizedEmail,
            phone = existingUser?.phone ?: "",
            bio = existingUser?.bio ?: "",
            role = normalizeUserRole(existingUser?.role),
            supabaseUserId = normalizedSupabaseUserId
        )
    )

    return userDao.getUserBySupabaseIdOnce(normalizedSupabaseUserId)
        ?: error("Registered user profile missing for UUID=$normalizedSupabaseUserId")
}

internal fun resolveSelectedCourseId(
    course: Course,
    userEnrollments: List<EnrollmentEntity>,
    allCourses: List<CourseEntity>
): String {
    if (course.id.isNotBlank()) {
        return course.id
    }
    val enrolledIds = userEnrollments.map { it.courseId }.toSet()
    val targetCat = CourseCatalogueCategory.fromRawCategory(course.category)?.id
        ?: course.category.trim()
    val categoryMatches = allCourses.filter { entity ->
        entity.title == course.title && (
            targetCat.isBlank() ||
                CourseCatalogueCategory.fromRawCategory(entity.category)?.id == targetCat ||
                entity.category.trim().equals(targetCat, ignoreCase = true)
            )
    }
    return categoryMatches.firstOrNull { it.id in enrolledIds }?.id
        ?: categoryMatches.firstOrNull()?.id
        ?: allCourses.firstOrNull { it.title == course.title && it.id in enrolledIds }?.id
        ?: allCourses.firstOrNull { it.title == course.title }?.id
        ?: ""
}

internal suspend fun seedSampleDataIfNeeded(
    context: Context,
    courseDao: CourseDao,
    announcementDao: AnnouncementDao,
    preferencesName: String = "learnhub_preferences"
): CatalogueSeedReport {
    val preferences = withContext(Dispatchers.IO) {
        context.getSharedPreferences(
            preferencesName,
            Context.MODE_PRIVATE
        )
    }

    val seedReport = CourseCatalogueSeeder.seedCatalogueIfNeeded(courseDao)

    val coursesInitialized = withContext(Dispatchers.IO) {
        preferences.getBoolean("sample_courses_initialized", false)
    }
    if (!coursesInitialized) {
        withContext(Dispatchers.IO) {
            preferences.edit()
                .putBoolean("sample_courses_initialized", true)
                .apply()
        }
    }

    val announcementsInitialized = withContext(Dispatchers.IO) {
        preferences.getBoolean("sample_announcements_initialized", false)
    }

    if (!announcementsInitialized) {
        val androidCourseId = if (courseDao.countCoursesByTitle("Android Development") == 1) {
            courseDao.getCourseByTitleOnce("Android Development")?.id
        } else {
            null
        }

        announcementDao.insertAnnouncement(
            AnnouncementEntity(
                title = "Welcome to Roshani Technologies",
                message = "Welcome! Start exploring courses and improve your programming skills."
            )
        )

        announcementDao.insertAnnouncement(
            AnnouncementEntity(
                title = "New Android Lesson Available",
                message = "A new Android development lesson is now available.",
                courseId = androidCourseId,
                courseTitle = "Android Development"
            )
        )

        announcementDao.insertAnnouncement(
            AnnouncementEntity(
                title = "Quiz Reminder",
                message = "Test your knowledge by completing the Android development quiz.",
                courseId = androidCourseId,
                courseTitle = "Android Development"
            )
        )

        withContext(Dispatchers.IO) {
            preferences.edit()
                .putBoolean("sample_announcements_initialized", true)
                .apply()
        }
    }

    return seedReport
}

internal suspend fun resolveOrInsertCourseId(
    courseDao: CourseDao,
    course: Course
): String {
    if (course.id.isNotBlank()) {
        val existing = courseDao.getCourseByIdOnce(course.id)
        if (existing != null) {
            return existing.id
        }
        val entity = CourseEntity(
            id = course.id,
            title = course.title,
            instructor = course.instructor,
            description = course.description,
            duration = course.duration,
            category = course.category
        )
        courseDao.insertCourse(entity)
        return entity.id
    }

    val allCourses = courseDao.getAllCoursesOnce()
    val targetCat = CourseCatalogueCategory.fromRawCategory(course.category)?.id
        ?: course.category.trim()
    val existingByCategoryAndTitle = allCourses.firstOrNull { entity ->
        entity.title == course.title && (
            targetCat.isBlank() ||
                CourseCatalogueCategory.fromRawCategory(entity.category)?.id == targetCat ||
                entity.category.trim().equals(targetCat, ignoreCase = true)
            )
    }
    if (existingByCategoryAndTitle != null) {
        return existingByCategoryAndTitle.id
    }

    val existingByTitle = courseDao.getCourseByTitleOnce(course.title)
    if (existingByTitle != null) {
        return existingByTitle.id
    }

    val newCourse = CourseEntity(
        title = course.title,
        instructor = course.instructor,
        description = course.description,
        duration = course.duration,
        category = course.category
    )
    courseDao.insertCourse(newCourse)
    return newCourse.id
}
