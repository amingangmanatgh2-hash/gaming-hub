import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing: provided through environment variables (CI secrets) or a
// local keystore.properties file. When neither exists, the release build is
// signed with the standard debug key so that it is still installable.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(env: String, prop: String): String? =
    System.getenv(env)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(prop)?.takeIf { it.isNotBlank() }

val releaseStoreFile: File? = run {
    val b64 = System.getenv("AMIN_KEYSTORE_BASE64")
    val file = System.getenv("AMIN_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    if (file != null) {
        file   // CI: the key restored from the private signing-key draft release (see the workflow)
    } else if (!b64.isNullOrBlank()) {
        val out = layout.buildDirectory.file("signing/release.p12").get().asFile
        out.parentFile.mkdirs()
        out.writeBytes(Base64.getMimeDecoder().decode(b64))
        out
    } else {
        keystoreProps.getProperty("storeFile")?.let { rootProject.file(it) }?.takeIf { it.exists() }
    }
}
// CI key from the private draft release: its PKCS12 password is derived from the secret (always ASCII)
val ciKeyPassword: String? = System.getenv("AMIN_KEYSTORE_FILE_PASSWORD")?.takeIf { it.isNotBlank() && System.getenv("AMIN_KEYSTORE_FILE") != null }
val storePasswordValue: String? = ciKeyPassword ?: signingValue("AMIN_KEYSTORE_PASSWORD", "storePassword")
val hasReleaseKey = releaseStoreFile != null && storePasswordValue != null
if (!hasReleaseKey) {
    logger.warn("AMIN RACING 3D: no release keystore configured - the release APK is signed with the DEBUG key (not for store upload)")
}

// Internal release number (git tag amin-racing-v<internalVersion>); never shown to players.
val internalVersion = "2.7.0"
// HTTPS update manifest (direct build). Overridable with -PupdateManifestUrl=... for testing.
val updateManifestUrl: String = (findProperty("updateManifestUrl") as String?)
    ?: "https://github.com/amingangmanatgh2-hash/gaming-hub/releases/download/amin-racing-update/update-manifest.json"
// Gift-code backend (Cloudflare Worker) base URL: -PgiftApiUrl=..., env AMIN_GIFT_API_URL or the
// committed file gift-api-url.txt (written after the Worker is deployed). The update manifest can
// also override it at runtime ("services.giftApi"), so a moved backend needs no new APK.
val giftApiUrl: String = (findProperty("giftApiUrl") as String?)
    ?: System.getenv("AMIN_GIFT_API_URL")?.takeIf { it.isNotBlank() }
    ?: rootProject.file("gift-api-url.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.startsWith("https://") }
    ?: ""

android {
    namespace = "com.amin.racing3d"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.amin.racing3d"
        minSdk = 26
        targetSdk = 35
        // Public identity: the player always sees "1.0.0". The internal release number only
        // lives in git tags (amin-racing-v<internalVersion>) and BuildConfig.INTERNAL_VERSION.
        // versionCode must grow with every release and is what the updater compares.
        versionCode = 10
        versionName = "1.0.0"
        resourceConfigurations += listOf("fa", "en")
        buildConfigField("String", "INTERNAL_VERSION", "\"$internalVersion\"")
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateManifestUrl\"")
        buildConfigField("String", "GIFT_API_URL", "\"$giftApiUrl\"")
    }

    buildFeatures {
        buildConfig = true
    }

    // Two store builds with the same applicationId and signing key:
    //  - direct: GitHub releases. In-app updater downloads the APK from the HTTPS manifest,
    //            verifies size + SHA-256 and hands it to the system PackageInstaller.
    //  - myket:  Myket's rules forbid in-app APK downloads, so this build only redirects the
    //            player to Myket (myket://check-update). No REQUEST_INSTALL_PACKAGES permission.
    flavorDimensions += "store"
    productFlavors {
        create("direct") {
            dimension = "store"
            buildConfigField("String", "UPDATE_CHANNEL", "\"direct\"")
        }
        create("myket") {
            dimension = "store"
            buildConfigField("String", "UPDATE_CHANNEL", "\"myket\"")
        }
    }

    signingConfigs {
        // Shared, non-secret debug key committed to the repo so that every CI build of the
        // debug APK carries the same signature (installable as an update over older builds).
        getByName("debug") {
            storeFile = rootProject.file("signing/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            storeType = "pkcs12"
        }
        if (hasReleaseKey) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = storePasswordValue
                keyAlias = if (ciKeyPassword != null) "amin" else signingValue("AMIN_KEY_ALIAS", "keyAlias") ?: "amin"
                keyPassword = ciKeyPassword ?: signingValue("AMIN_KEY_PASSWORD", "keyPassword") ?: storePasswordValue
                storeType = if (releaseStoreFile!!.name.endsWith(".p12")) "pkcs12" else null
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging {
        resources.excludes += listOf("META-INF/*.kotlin_module", "kotlin/**", "DebugProbesKt.bin")
    }
}

dependencies {
    // Intentionally no third-party libraries: the game is pure Kotlin + Android
    // framework + OpenGL ES 3.0. Only the Kotlin standard library is bundled.
}
