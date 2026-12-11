package com.example.learnhub

import android.content.Context
import android.util.Base64
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.learnhub.auth.AndroidKeyStoreTokenCipher
import com.example.learnhub.auth.EncryptedSessionManager
import com.example.learnhub.auth.SharedPreferencesKeyValueStorage
import com.example.learnhub.auth.TamperedTokenException
import com.example.learnhub.data.LearnHubDatabase
import com.example.learnhub.data.UserEntity
import com.example.learnhub.ui.theme.LearnHubTheme
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuthSecurityInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @OptIn(kotlin.time.ExperimentalTime::class)
    @Test
    fun androidKeystoreSessionManager_encryptsRotatesAndRejectsTamperedCiphertext() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_keystore_auth_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val storage = SharedPreferencesKeyValueStorage(prefs)
        val cipher = AndroidKeyStoreTokenCipher(
            metadataStorage = storage,
            aliasPrefix = "test_learnhub_aes_"
        )
        val sessionManager = EncryptedSessionManager(storage = storage, cipher = cipher)

        val session = UserSession(
            accessToken = "android-keystore-access-token",
            refreshToken = "android-keystore-refresh-token",
            expiresIn = 3600L,
            tokenType = "bearer",
            user = UserInfo(id = "ks-user-1", aud = "authenticated", email = "ks@learnhub.com")
        )

        sessionManager.saveSession(session)

        val rawStored = prefs.getString("encrypted_user_session", null)
        assertNotNull(rawStored)
        assertFalse(rawStored!!.contains("android-keystore-refresh-token"))

        val loaded = sessionManager.loadSession()
        assertNotNull(loaded)
        assertEquals("android-keystore-refresh-token", loaded?.refreshToken)

        val rotatedMeta = sessionManager.rotateStorageKeyAndReencrypt()
        assertNotNull(rotatedMeta)
        assertEquals(1, rotatedMeta?.rotationCount)
        assertEquals("android-keystore-refresh-token", sessionManager.loadSession()?.refreshToken)

        // Direct AndroidKeyStore tamper check
        val envelope = cipher.encrypt("sensitive-payload", "aad:test")
        val cipherBytes = Base64.decode(envelope.ciphertextBase64, Base64.NO_WRAP)
        cipherBytes[0] = (cipherBytes[0].toInt() xor 0xFF).toByte()
        val tampered = envelope.copy(
            ciphertextBase64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP)
        )

        var threwTamper = false
        try {
            cipher.decrypt(tampered, "aad:test")
        } catch (_: TamperedTokenException) {
            threwTamper = true
        }
        assertTrue(threwTamper)

        sessionManager.deleteSession()
        assertNull(sessionManager.loadSession())
    }

    @Test
    fun loginScreen_displaysGoogleOAuthAndOtpNavigation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        try {
            composeRule.setContent {
                LearnHubTheme {
                    LearnHubApp(
                        initialScreen = "login",
                        requestNotificationPermission = false,
                        databaseOverride = db,
                        syncCloudOnLaunch = false
                    )
                }
            }

            composeRule.onNodeWithText("Continue with Google")
                .performScrollTo()
                .assertIsDisplayed()

            composeRule.onNodeWithText("Sign in with Email OTP")
                .performScrollTo()
                .assertIsDisplayed()
                .performClick()

            composeRule.onNodeWithText("Email OTP Verification").assertIsDisplayed()
            composeRule.onNodeWithText("SEND OTP").assertIsDisplayed()
            composeRule.onNodeWithText("VERIFY & SIGN IN").assertIsDisplayed()
        } finally {
            db.close()
        }
    }

    @Test
    fun facultyRole_preservesDashboardBehaviorWithoutAdminControls() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, LearnHubDatabase::class.java).build()
        runBlocking {
            db.userDao().insertUser(
                UserEntity(
                    name = "Faculty Member",
                    email = "faculty_ui@learnhub.com",
                    role = "Faculty",
                    supabaseUserId = "faculty-ui-uuid"
                )
            )
        }
        try {
            composeRule.setContent {
                LearnHubTheme {
                    LearnHubApp(
                        initialScreen = "userManagement",
                        initialUserEmail = "faculty_ui@learnhub.com",
                        initialSupabaseUserId = "faculty-ui-uuid",
                        requestNotificationPermission = false,
                        databaseOverride = db,
                        syncCloudOnLaunch = false
                    )
                }
            }

            composeRule.waitUntil(timeoutMillis = 5_000) {
                runCatching {
                    composeRule.onNodeWithText("My Dashboard").assertIsDisplayed()
                    true
                }.getOrDefault(false)
            }
            composeRule.onNodeWithText("Faculty").assertIsDisplayed()
            composeRule.onNodeWithText("User Management").assertDoesNotExist()
            composeRule.onNodeWithText("Manage Users").assertDoesNotExist()
        } finally {
            db.close()
        }
    }
}
