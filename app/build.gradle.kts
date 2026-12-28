plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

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
        versionName = "0.3.$build"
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
    buildTypes { release { signingConfig = signingConfigs.findByName("modem") ?: signingConfigs.getByName("debug") } }
    buildFeatures { buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
