import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/** Signing from DEVROI_KEYSTORE env or keystore.properties; null = unsigned. */
fun Project.releaseSigning(): com.android.build.api.dsl.ApkSigningConfig? {
    val f = System.getenv("DEVROI_KEYSTORE")?.let(::File) ?: rootProject.file("keystore.properties")
    if (!f.exists()) return null
    val p = Properties().apply { f.inputStream().use { load(it) } }
    return android.signingConfigs.create("release") {
        storeFile = f.absoluteFile.parentFile.resolve(p.getProperty("storeFile"))
        storePassword = p.getProperty("storePassword")
        keyAlias = p.getProperty("keyAlias")
        keyPassword = p.getProperty("keyPassword")
        enableV1Signing = false
        enableV2Signing = true
        enableV3Signing = true
    }
}

android {
    namespace = "com.ng.empiretechlabs.devroi"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig {
        applicationId = "com.ng.empiretechlabs.devroi"
        minSdk = 29
        targetSdk = 36
        versionCode = 7
        versionName = "0.1.5"
    }
    buildTypes {
        release {
            // Mongo sync driver + R8 has been crashy on Connect; keep release unminified until stable.
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = releaseSigning()
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/native-image/**",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module",
            )
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.activity.compose)
    implementation(libs.coroutines.android)
    implementation(libs.mongodb.sync) {
        // Java records codec can VerifyError/crash on older Android when the driver loads.
        exclude(group = "org.mongodb", module = "bson-record-codec")
    }
    implementation(libs.dnsjava)
    implementation(libs.slf4j.nop)
    implementation(libs.datastore)
    implementation(libs.navigation.compose)
    testImplementation(libs.junit)
}
