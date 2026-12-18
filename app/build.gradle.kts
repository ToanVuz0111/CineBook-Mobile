import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

fun apiUrlLiteral(value: String, release: Boolean = false): String {
    val url = URI(value)
    require(url.host != null && url.userInfo == null && url.query == null && url.fragment == null &&
        url.path.endsWith("/") && (url.scheme == "https" || (!release && url.scheme == "http"))) {
        "Supply an absolute API base URL with a trailing slash. Release requires HTTPS."
    }
    return "\"" + url.toASCIIString() + "\""
}

android {
    namespace = "com.cinebook.mobile"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.cinebook.mobile"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        debug {
            val url = providers.gradleProperty("cinebook.debugApiUrl").getOrElse("http://10.0.2.2:8080/api/")
            buildConfigField("String", "API_BASE_URL", apiUrlLiteral(url))
        }
        release {
            val url = providers.gradleProperty("cinebook.releaseApiUrl").orNull
            buildConfigField("String", "API_BASE_URL", url?.let { apiUrlLiteral(it, release = true) } ?: "null")
            optimization {
                enable = false
            }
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
}

dependencies {
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.retrofit.core)
    implementation(libs.retrofit.moshi)
    implementation(libs.moshi.kotlin)
    implementation(libs.okhttp)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.coil.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
