import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val madeAt: ZonedDateTime = ZonedDateTime.now(ZoneId.of("Asia/Seoul"))

// 서명 키는 GitHub Secrets에서 받아요. 늘 같은 키여야 폰에 덮어 설치돼요
val ksPath: String? = System.getenv("KEYSTORE_PATH")

android {
    namespace = "io.github.korassaultrifle.schoolalarm"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.korassaultrifle.schoolalarm"
        minSdk = 30
        targetSdk = 35 // 안드로이드 17은 35부터 스스로 바뀌게 해 줘요. 해마다 하나씩 올라가요
        // 나중에 만든 게 늘 더 커요. NEXT는 스스로 바뀌는지 시험할 때 쓰는 한 버전 높은 앱
        versionCode = (madeAt.toEpochSecond() / 60).toInt() + if (System.getenv("NEXT") != null) 1 else 0
        versionName = madeAt.format(DateTimeFormatter.ofPattern("yyyy.MM.dd"))
    }

    // 시간표를 앱에도 넣어 둬요. 인터넷이 없어도 울리게
    sourceSets.getByName("main").assets.srcDir(rootProject.file("../data"))

    signingConfigs {
        if (ksPath != null) {
            create("own") {
                storeFile = file(ksPath)
                storePassword = System.getenv("KEYSTORE_PASS")
                keyAlias = "schoolalarm"
                keyPassword = System.getenv("KEYSTORE_PASS")
                storeType = "pkcs12"
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.findByName("own") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
