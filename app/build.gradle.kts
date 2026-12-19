
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val supabaseUrl = (System.getenv("SUPABASE_URL") ?: "")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("\n", "")

val supabaseKey = (System.getenv("SUPABASE_ANON_KEY") ?: "")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("\n", "")

android {
    namespace = "com.riztan.designtracker"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.riztan.designtracker"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        buildConfigField(
            "String",
            "SUPABASE_URL",
            "\"$supabaseUrl\""
        )

        buildConfigField(
            "String",
            "SUPABASE_ANON_KEY",
            "\"$supabaseKey\""
        )
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
