import org.gradle.api.file.RegularFile
import org.owasp.dependencycheck.gradle.extension.DependencyCheckExtension
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    id("com.google.devtools.ksp")
    id("org.owasp.dependencycheck") version "13.1.0"
    id("io.gitlab.arturbosch.detekt") version "1.23.8"
    id("org.jlleitschuh.gradle.ktlint") version "12.1.2"
}

val productionProjectRef = "kwglzrrtjukqjdwzcprn"

fun parseDotEnv(file: RegularFile): Map<String, String> {
    val text = providers.fileContents(file).asText.orNull ?: return emptyMap()
    return buildMap {
        text
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .forEach { rawLine ->
                val cleanLine = rawLine.removePrefix("export ").trim()
                val eqIndex = cleanLine.indexOf('=')
                if (eqIndex > 0) {
                    val key = cleanLine.substring(0, eqIndex).trim()
                    val value =
                        cleanLine.substring(eqIndex + 1).trim()
                            .removeSurrounding("\"")
                            .removeSurrounding("'")
                    put(key, value)
                }
            }
    }
}

fun escapeBuildConfig(raw: String): String = raw.replace("\\", "\\\\").replace("\"", "\\\"")

fun extractSupabaseProjectRef(rawUrl: String): String {
    val trimmed = rawUrl.trim()
    val host = runCatching { URI(trimmed).host?.lowercase() }.getOrNull().orEmpty()
    return if (host.endsWith(".supabase.co")) {
        host.removeSuffix(".supabase.co").takeIf { '.' !in it }.orEmpty()
    } else {
        ""
    }
}

val dotEnvValues: Map<String, String> = parseDotEnv(rootProject.layout.projectDirectory.file(".env"))
val stagingDotEnvValues: Map<String, String> =
    parseDotEnv(rootProject.layout.projectDirectory.file(".env.staging"))
val keystoreProperties: Map<String, String> =
    parseDotEnv(rootProject.layout.projectDirectory.file("keystore.properties"))

fun resolveDefaultEnvVar(name: String): String =
    providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
        ?: dotEnvValues[name].orEmpty()

fun resolveStagingEnvVar(
    name: String,
    processFallback: String,
): String =
    providers.environmentVariable(processFallback).orNull?.takeIf { it.isNotBlank() }
        ?: stagingDotEnvValues[name]?.takeIf { it.isNotBlank() }.orEmpty()

fun resolveKeystoreProp(name: String): String =
    providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
        ?: keystoreProperties[name]?.takeIf { it.isNotBlank() }.orEmpty()

val defaultSupabaseUrl = resolveDefaultEnvVar("SUPABASE_URL")
val defaultSupabaseKey = resolveDefaultEnvVar("SUPABASE_PUBLISHABLE_KEY")
val defaultProjectRef =
    resolveDefaultEnvVar("SUPABASE_PROJECT_REF")
        .ifBlank { extractSupabaseProjectRef(defaultSupabaseUrl) }
val defaultAppEnv =
    resolveDefaultEnvVar("APP_ENV").ifBlank {
        val lower = defaultSupabaseUrl.lowercase()
        if (lower.contains("10.0.2.2") || lower.contains("localhost") || lower.contains("127.0.0.1")) {
            "local"
        } else {
            "production"
        }
    }

val stagingSupabaseUrl = resolveStagingEnvVar("SUPABASE_URL", "SUPABASE_STAGING_URL")
val stagingSupabaseKey =
    resolveStagingEnvVar("SUPABASE_PUBLISHABLE_KEY", "SUPABASE_STAGING_PUBLISHABLE_KEY")
val stagingProjectRef =
    resolveStagingEnvVar("SUPABASE_PROJECT_REF", "SUPABASE_STAGING_PROJECT_REF")
val forbiddenStagingKeys =
    setOf(
        "SUPABASE_SERVICE_ROLE_KEY",
        "TOKEN_ENCRYPTION_KEY",
        "TOKEN_ENCRYPTION_KEYRING",
        "CSRF_HMAC_SECRET",
        "GOOGLE_OAUTH_CLIENT_SECRET",
    )
val detectedForbiddenStagingKeys = stagingDotEnvValues.keys.intersect(forbiddenStagingKeys).toList()

val envVersionCode = providers.environmentVariable("VERSION_CODE").orNull?.toIntOrNull() ?: 1
val envVersionName = providers.environmentVariable("VERSION_NAME").orNull.orEmpty().ifBlank { "1.0.0" }

val ksPath = resolveKeystoreProp("KEYSTORE_FILE").ifBlank { "release.keystore" }
val ksFile = rootProject.file(ksPath)
val ksStorePass = resolveKeystoreProp("KEYSTORE_PASSWORD")
val ksKeyAlias = resolveKeystoreProp("KEY_ALIAS")
val ksKeyPass = resolveKeystoreProp("KEY_PASSWORD")

val isReleaseSigningConfigured =
    ksFile.exists() &&
        ksStorePass.isNotBlank() &&
        ksKeyAlias.isNotBlank() &&
        ksKeyPass.isNotBlank()

android {
    namespace = "com.example.learnhub"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.learnhub"
        minSdk = 26
        targetSdk = 37
        versionCode = envVersionCode
        versionName = envVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "APP_ENV", "\"${escapeBuildConfig(defaultAppEnv)}\"")
        buildConfigField("String", "PRODUCTION_PROJECT_REF", "\"$productionProjectRef\"")
        buildConfigField(
            "String",
            "SUPABASE_PROJECT_REF",
            "\"${escapeBuildConfig(defaultProjectRef)}\"",
        )
        buildConfigField("String", "SUPABASE_URL", "\"${escapeBuildConfig(defaultSupabaseUrl)}\"")
        buildConfigField(
            "String",
            "SUPABASE_PUBLISHABLE_KEY",
            "\"${escapeBuildConfig(defaultSupabaseKey)}\"",
        )
    }

    signingConfigs {
        create("release") {
            if (isReleaseSigningConfigured) {
                storeFile = ksFile
                storePassword = ksStorePass
                keyAlias = ksKeyAlias
                keyPassword = ksKeyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (isReleaseSigningConfigured) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        create("staging") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-staging"
            matchingFallbacks += listOf("debug")

            buildConfigField("String", "APP_ENV", "\"staging\"")
            buildConfigField("String", "PRODUCTION_PROJECT_REF", "\"$productionProjectRef\"")
            buildConfigField(
                "String",
                "SUPABASE_PROJECT_REF",
                "\"${escapeBuildConfig(stagingProjectRef)}\"",
            )
            buildConfigField(
                "String",
                "SUPABASE_URL",
                "\"${escapeBuildConfig(stagingSupabaseUrl)}\"",
            )
            buildConfigField(
                "String",
                "SUPABASE_PUBLISHABLE_KEY",
                "\"${escapeBuildConfig(stagingSupabaseKey)}\"",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets {
        getByName("androidTest").assets.directories.add("$projectDir/schemas")
    }
}

val validateStagingConfig =
    tasks.register("validateStagingConfig") {
        val ref = stagingProjectRef.trim()
        val url = stagingSupabaseUrl.trim()
        val key = stagingSupabaseKey.trim()
        val prodRef = productionProjectRef
        val forbiddenFound = detectedForbiddenStagingKeys

        doLast {
            check(forbiddenFound.isEmpty()) {
                "SECURITY BLOCK: Forbidden backend secret key(s) found in .env.staging: ${forbiddenFound.joinToString()}"
            }
            check(ref.isNotEmpty() && url.isNotEmpty() && key.isNotEmpty()) {
                "Staging configuration incomplete. Copy .env.staging.example to .env.staging " +
                    "(or set SUPABASE_STAGING_PROJECT_REF, SUPABASE_STAGING_URL, SUPABASE_STAGING_PUBLISHABLE_KEY)."
            }
            check(!ref.equals(prodRef, ignoreCase = true) && !url.contains(prodRef, ignoreCase = true)) {
                "CRITICAL SAFETY BLOCK: Staging build refused to target production project '$prodRef'."
            }
            val uri = runCatching { URI(url) }.getOrNull()
            check(uri != null && uri.scheme.equals("https", ignoreCase = true)) {
                "Staging SUPABASE_URL must be a valid HTTPS URL (https://<staging-ref>.supabase.co)."
            }
            val host = uri.host?.lowercase().orEmpty()
            check(host == "${ref.lowercase()}.supabase.co") {
                "Staging SUPABASE_PROJECT_REF ('$ref') does not match SUPABASE_URL host ('$host')."
            }
            check(!key.startsWith("sb_secret_", ignoreCase = true)) {
                "SECURITY BLOCK: Refusing to embed a secret key ('sb_secret_*') into the Android staging APK."
            }
        }
    }

tasks.matching { it.name == "preStagingBuild" }.configureEach {
    dependsOn(validateStagingConfig)
}

plugins.withId("org.owasp.dependencycheck") {
    extensions.configure<org.owasp.dependencycheck.gradle.extension.DependencyCheckExtension>("dependencyCheck") {
        failBuildOnCVSS = 7.0f
        nvd.apiKey = providers.environmentVariable("NVD_API_KEY").orNull.orEmpty()
    }
}

tasks.register("auditDependencies") {
    group = "verification"
    description = "Alias for dependencyCheckAnalyze vulnerability audit task."
    dependsOn("dependencyCheckAnalyze")
}

tasks.matching { (it.name.contains("detekt") || it.name.contains("Detekt")) && it.name != "detektGenerateConfig" }.configureEach {
    val baselineFile = file("$projectDir/config/detekt/baseline.xml")
    if (baselineFile.exists() && hasProperty("baseline")) {
        setProperty("baseline", baselineFile)
    }
    if (hasProperty("jvmTarget")) {
        setProperty("jvmTarget", "21")
    }
    doFirst {
        System.setProperty("java.version", "21.0.0")
    }
}

gradle.taskGraph.whenReady {
    val hasReleaseBuildTask =
        hasTask(":app:assembleRelease") ||
            hasTask(":app:bundleRelease") ||
            hasTask("assembleRelease") ||
            hasTask("bundleRelease")
    if (hasReleaseBuildTask && !isReleaseSigningConfigured) {
        throw IllegalStateException(
            "RELEASE BUILD ERROR: Signing properties (KEYSTORE_FILE, KEYSTORE_PASSWORD, KEY_ALIAS, " +
                "KEY_PASSWORD) or keystore file are missing. Release builds require valid signing credentials " +
                "and will not fall back to debug signing.",
        )
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")

    val roomVersion = "2.8.5"
    implementation("androidx.room:room-runtime:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // WorkManager for durable offline-first background sync
    implementation(libs.androidx.work.runtime.ktx)

    // Supabase SDK
    implementation(
        platform("io.github.jan-tennert.supabase:bom:3.5.0"),
    )

    implementation("io.github.jan-tennert.supabase:auth-kt")
    implementation("io.github.jan-tennert.supabase:postgrest-kt")

    // Ktor HTTP Client
    implementation("io.ktor:ktor-client-android:3.0.3")

    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation("androidx.room:room-testing:$roomVersion")
    androidTestImplementation(libs.androidx.work.testing)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation("com.squareup.leakcanary:leakcanary-android:2.14")
}
