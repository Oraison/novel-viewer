import java.util.Properties

plugins {
    id("com.android.application")
}

// 릴리스 서명 키 정보.
// - PC: 프로젝트 맨 위의 keystore.properties에 적습니다(git에 올라가지 않음).
// - GitHub Actions: 저장소 Secrets에서 받은 NV_KEYSTORE_* 환경 변수를 씁니다.
// 둘 다 없으면 릴리스도 디버그 키로 서명합니다.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(prop: String, env: String): String? =
    keystoreProps.getProperty(prop)?.takeIf { it.isNotBlank() }
        ?: System.getenv(env)?.takeIf { it.isNotBlank() }
val releaseStoreFile = signingValue("storeFile", "NV_KEYSTORE_FILE")
val releaseStorePassword = signingValue("storePassword", "NV_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("keyAlias", "NV_KEY_ALIAS")
// 키 비밀번호를 따로 정하지 않았다면 키스토어 비밀번호와 같습니다.
val releaseKeyPassword = signingValue("keyPassword", "NV_KEY_PASSWORD") ?: releaseStorePassword
val hasReleaseKey = releaseStoreFile?.let { file(it).exists() } == true &&
    releaseStorePassword != null && releaseKeyAlias != null

// 앱 버전. gradle.properties의 appVersion을 쓰고, GitHub Actions는 태그(v1.2.3)에서 받아 넘깁니다.
// versionCode는 버전 숫자로 계산합니다(1.2.3 → 10203).
val appVersion = (findProperty("appVersion") as String?)?.trim()?.removePrefix("v") ?: "1.0.0"
val appVersionCode = appVersion.split(".").map { it.toIntOrNull() ?: 0 }.let { v ->
    v.getOrElse(0) { 0 } * 10000 + v.getOrElse(1) { 0 } * 100 + v.getOrElse(2) { 0 }
}

android {
    namespace = "com.personal.novelviewer"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.personal.novelviewer"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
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
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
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
