plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose") }

// GitHub Actions her derlemede numarayı artırır; yerelde 0.
val build = (System.getenv("MODEM_BUILD") ?: "0").toInt()
val keystore: String? = System.getenv("MODEM_KEYSTORE_PATH")

android {
    namespace = "com.lexi.modem"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.lexi.modem"
        minSdk = 26
        targetSdk = 36
        versionCode = build.coerceAtLeast(1)
        versionName = "0.7.$build"
        buildConfigField("String", "UPDATE_REPO", "\"yusufcache-ops/modem\"")
    }
    // Güncellemenin üzerine kurulabilmesi için her sürüm aynı anahtarla imzalanmalı (anahtar GitHub secret'ında).
    signingConfigs {
        if (keystore != null) create("modem") {
            storeFile = file(keystore)
            storePassword = System.getenv("MODEM_PW")
            keyAlias = "modem"
            keyPassword = System.getenv("MODEM_PW")
        }
    }
    buildTypes { release {
        isMinifyEnabled = true
        isShrinkResources = true
        proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        signingConfig = signingConfigs.findByName("modem") ?: signingConfigs.getByName("debug")
    } }
    buildFeatures { buildConfig = true; compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true; unitTests.all { it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2"); it.systemProperty("robolectric.pixelCopyRenderMode", "hardware"); it.maxHeapSize = "2g" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    testDebugImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.11.0")
    testDebugImplementation("org.robolectric:robolectric:4.16")
    testDebugImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
