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
        versionCode = 1
        versionName = "0.1"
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
