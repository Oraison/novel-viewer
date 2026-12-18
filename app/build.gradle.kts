plugins {
    id("com.android.application")
}

android {
    namespace = "com.personal.novelviewer"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.personal.novelviewer"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        release {
            // 앱 크기를 줄이기 위해 코드·리소스 축소를 켭니다.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 개인용이라 디버그 키로 서명합니다. 배포할 계획이면 별도 키를 만드세요.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Kotlin의 jvmTarget도 이 값을 따릅니다.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.webkit:webkit:1.12.1")
}
