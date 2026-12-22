plugins {
    id("com.android.application") version "8.5.2"
    id("org.jetbrains.kotlin.android") version "1.9.24"
}

android {
    namespace = "io.github.jaewoneny.bae108"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.jaewoneny.bae108"
        minSdk = 30
        targetSdk = 34
        versionCode = 2
        versionName = "0.2"
    }
    // 시험판 서명 키는 빌드 서버가 한 번 만들어 보관해 두고 계속 쓴다(저장소에는 넣지 않는다).
    // 빌드마다 키가 바뀌면 워치에서 덮어쓰기 설치가 안 된다.
    signingConfigs {
        getByName("debug") {
            val ks = file("debug.keystore")
            if (ks.exists()) {
                storeFile = ks
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // 폴더를 얕게 유지한다: 매니페스트는 이 폴더에, 코드는 src/ 에 둔다.
    sourceSets["main"].apply {
        manifest.srcFile("AndroidManifest.xml")
        java.setSrcDirs(listOf("src"))
        kotlin.setSrcDirs(listOf("src"))
        res.setSrcDirs(listOf("res"))
    }
    lint { abortOnError = false; checkReleaseBuilds = false }
}
