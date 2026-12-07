import java.util.Properties
import org.gradle.api.Action
import org.gradle.api.execution.TaskExecutionGraph

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/** Runs git in the repo root; null when git is missing, the command fails, or it prints nothing. */
fun gitOutput(vararg args: String): String? = try {
    val process = ProcessBuilder(listOf("git") + args)
        .directory(rootProject.rootDir)
        .redirectErrorStream(false)
        .start()
    val out = process.inputStream.bufferedReader().use { it.readText() }.trim()
    if (process.waitFor() == 0 && out.isNotEmpty()) out else null
} catch (_: Exception) {
    null
}

// One increasing version scheme for debug and release: the commit count, and git's description.
// The updater only offers a build whose code is higher than the installed one, so this must not go backwards.
val gitVersionCode: Int = gitOutput("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1
val gitVersionName: String = gitOutput("describe", "--tags", "--always", "--dirty") ?: "dev"

// Release signing. Read from the gitignored keystore.properties at the repo root, or from
// environment variables (which win). See README "Release signing".
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
fun signingSetting(envName: String, propName: String): String? =
    (System.getenv(envName) ?: keystoreProps.getProperty(propName))?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingSetting("TVB_KEYSTORE", "storeFile")
val releaseStorePassword = signingSetting("TVB_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingSetting("TVB_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingSetting("TVB_KEY_PASSWORD", "keyPassword")
val releaseSigningConfigured =
    listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { it != null }

android {
    namespace = "io.github.literallyjoel.tvbacklight"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.literallyjoel.tvbacklight"
        minSdk = 26
        targetSdk = 34
        versionCode = gitVersionCode
        versionName = gitVersionName
    }

    signingConfigs {
        create("release") {
            if (releaseSigningConfigured) {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (releaseSigningConfigured) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    // android.jar's org.json is a stub in local unit tests, so they use the reference implementation.
    testImplementation("org.json:json:20240303")
}


// Release builds must never fall back to the debug key (installs would then fail over the sideloaded app).
gradle.taskGraph.whenReady(object : Action<TaskExecutionGraph> {
 override fun execute(graph: TaskExecutionGraph) {
    val releaseTasks = graph.allTasks.filter {
        it.project == project && Regex("(assemble|bundle|package|install|validateSigning)Release").matches(it.name)
    }
    if (releaseTasks.isNotEmpty()) {
        if (!releaseSigningConfigured) {
            throw GradleException(
                "Release signing is not configured, so no release APK was built. " +
                    "Run tools/setup-signing.sh, or set keystore.properties / TVB_KEYSTORE, TVB_KEYSTORE_PASSWORD, " +
                    "TVB_KEY_ALIAS and TVB_KEY_PASSWORD. Release builds are never signed with the debug key.",
            )
        }
        if (!file(releaseStoreFile!!).isFile) {
            throw GradleException("Release keystore not found at $releaseStoreFile")
        }
    }
 }
})
