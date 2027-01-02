plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.zwsys.yunkit"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.zwsys.yunkit"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "1.5.1"
        // jadx-core + smali/dexlib2 + guava push the method count far past 64K.
        multiDexEnabled = true
    }

    androidResources {
        localeFilters += listOf("zh-rCN", "zh", "en")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // jadx-core / smali use Java 11+ library APIs (List.of, java.nio.file …) on minSdk 26.
        isCoreLibraryDesugaringEnabled = true
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
            "META-INF/*.kotlin_module",
            "META-INF/versions/**",
            "DebugProbesKt.bin",
            "META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA", "META-INF/eclipse.inf", ".api_description", "about.html", "ecj.1",
        )
        // Version files shipped by both smali 3.0.9 and APKEditor's bundled org.jf smali 2.5.2 (display only).
        resources.pickFirsts += setOf("smali.properties", "baksmali.properties")
        // 1.5.0: rclone ships as lib/<abi>/librclone.so; it must be extracted to nativeLibraryDir so it can be executed.
        jniLibs.useLegacyPackaging = true
    }

    // 1.5.1: one APK per CPU type, so each phone only carries its own rclone (the universal APK was 86 MB)
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    buildTypes {
        getByName("release") {
            // No signingConfig on purpose: the release APK is produced UNSIGNED.
            // R8 is off: jadx/smali rely on reflection + ServiceLoader and R8 over them needs more RAM
            // than the build sandbox has. multidex handles the method count instead.
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

configurations.configureEach {
    // smali declares the ANTLR *tool* (+ StringTemplate, ANTLR2, jcommander CLI parser) as runtime deps;
    // on device only antlr-runtime is needed.
    exclude(group = "org.antlr", module = "antlr")
    exclude(group = "org.antlr", module = "ST4")
    exclude(group = "antlr", module = "antlr")
    exclude(group = "com.beust", module = "jcommander")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material-icons-core:1.7.8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Miuix (HyperOS-style Compose UI, Apache-2.0). 0.9.x split the old `miuix` artifact into
    // miuix-ui (+ miuix-core / miuix-squircle, transitive) and miuix-preference (ArrowPreference …).
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.4")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.4")
    implementation("top.yukonga.miuix.kmp:miuix-icons-android:0.9.4")

    // Media (Apache-2.0): built-in video player and background music. Local files only.
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")

    // 7z / tar / gz / bz2 / xz extraction (Apache-2.0 / public domain), pure Java.
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")

    // Network (1.2.0): FTP client (Apache-2.0), SFTP (JSch mwiede fork, BSD), WebDAV over OkHttp (Apache-2.0),
    // FTP server (Apache FtpServer, Apache-2.0).
    implementation("commons-net:commons-net:3.11.1")
    implementation("com.github.mwiede:jsch:0.2.21")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 1.5.0 定时同步（WorkManager）、打印图片（PrintHelper）
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("androidx.print:print:1.1.0")
    implementation("org.apache.ftpserver:ftpserver-core:1.2.1")
    implementation("com.hierynomus:smbj:0.13.0")

    // Shizuku (Apache-2.0): elevated shell for browsing restricted dirs, only after the user authorises it.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // Reverse-engineering engines (all pure Java, run on device)
    implementation("com.android.tools.smali:smali:3.0.9")
    implementation("com.android.tools.smali:smali-baksmali:3.0.9")
    implementation("com.android.tools.smali:smali-dexlib2:3.0.9")
    implementation("org.antlr:antlr-runtime:3.5.2")
    implementation("io.github.skylot:jadx-core:1.5.6")
    implementation("io.github.skylot:jadx-dex-input:1.5.6")
    implementation("com.android.tools.build:apksig:9.5.1")

    // REAndroid APKEditor 1.4.8 (Apache-2.0; bundles ARSCLib + its own org.jf smali 2.5.2): AXML/ARSC editing,
    // AntiSplit merge, apktool-style decompile/build. Repacked without ANTLR/jcommander (provided above /
    // not needed) and without the android.* / xmlpull stubs (the platform has them). See notes/NOTES.md.
    implementation(files("libs/apkeditor-1.4.8-yunkit.jar"))
    // MT 管理器插件：v3 官方 API（Apache-2.0）；v2 插件在手机上用 ECJ 编译、dx 转 dex
    implementation(files("libs/mt-plugin-api-3.0.0.jar"))
    implementation("org.eclipse.jdt:ecj:3.18.0")
    implementation("com.jakewharton.android.repackaged:dalvik-dx:16.0.1")
    testImplementation(files("testlibs/apkeditor-android-stubs.jar"))
}
