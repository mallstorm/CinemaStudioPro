plugins { id("com.android.application"); id("org.jetbrains.kotlin.android"); id("org.jetbrains.kotlin.plugin.compose"); id("com.google.devtools.ksp") }
android { namespace = "com.mallstorm.cinemastudio"; compileSdk = 35
 defaultConfig { applicationId = "com.mallstorm.cinemastudio"; minSdk = 26; targetSdk = 35; versionCode = 4; versionName = "0.4.0-alpha"; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
 buildFeatures { compose = true }
 signingConfigs {
  create("qa") {
   // Public test key for the separate .qa application.
   storeFile = file("signing/qa-debug.keystore")
   storePassword = "android"
   keyAlias = "qa-android-debug"
   keyPassword = "android"
  }
 }
 buildTypes {
  create("qa") {
   initWith(getByName("debug"))
   applicationIdSuffix = ".qa"
   versionNameSuffix = "-capture-export"
   signingConfig = signingConfigs.getByName("qa")
   matchingFallbacks += listOf("debug")
  }
 }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("androidx.activity:activity-compose:1.10.1"); implementation(platform("androidx.compose:compose-bom:2025.02.00")); implementation("androidx.compose.material3:material3"); implementation("androidx.compose.ui:ui") }

dependencies {
 implementation("androidx.camera:camera-camera2:1.4.2")
 implementation("androidx.camera:camera-lifecycle:1.4.2")
 implementation("androidx.camera:camera-video:1.4.2")
 implementation("androidx.camera:camera-view:1.4.2")
 implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
}

dependencies { implementation("androidx.media3:media3-transformer:1.9.4"); implementation("androidx.media3:media3-effect:1.9.4") }
dependencies {
 implementation("androidx.media3:media3-exoplayer:1.9.4")
 implementation("androidx.media3:media3-ui:1.9.4")
}

dependencies {
 androidTestImplementation("androidx.test:runner:1.6.2")
 androidTestImplementation("androidx.test:core:1.6.1")
 androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
 testImplementation("junit:junit:4.13.2")
 androidTestImplementation("junit:junit:4.13.2")
}

dependencies {
 // Room owns the project database schema and migrations.
 implementation("androidx.room:room-runtime:2.6.1")
 ksp("androidx.room:room-compiler:2.6.1")
}
