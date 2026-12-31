import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
}

// -Pminify=true turns R8 on for the release build (see the comment in buildTypes below).
val minifyRelease = project.findProperty("minify")?.toString() == "true"

android {
    namespace = "com.example.explorerpro"
    compileSdk = 36
    buildToolsVersion = "36.1.0"
    defaultConfig {
        applicationId = "com.example.explorerpro"
        minSdk = 26
        targetSdk = 36
        versionCode = 89
        versionName = "4.0.0"
        vectorDrawables {
            useSupportLibrary = true
        }
    }
    signingConfigs {
        create("release") {
            storeFile = File(rootDir.absolutePath + File.separator + "key.jks")
            keyAlias = "explorerpro"
            storePassword = "explorerpro"
            keyPassword = "explorerpro"
            enableV1Signing = true
            enableV2Signing = true
        }
    }
    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            isShrinkResources = false
            isDebuggable = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        release {
            signingConfig = signingConfigs.getByName("release")
            // R8 (shrinking and renaming) makes the APK smaller, but an R8 build of this app had never been run on a
            // phone when the first one closed itself at start. Off by default until a minified build is proven to open
            // and work; switch it on with  ./gradlew assembleRelease -Pminify=true  (the keep rules are ready).
            isMinifyEnabled = minifyRelease
            isShrinkResources = minifyRelease
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    buildFeatures {
        viewBinding = true
        // Shizuku's service is an AIDL interface; the service reports the app version to Shizuku
        aidl = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlin {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
        }
    }
    lint {
        // A lint warning must never stop the APK from being built on GitHub.
        abortOnError = false
        checkReleaseBuilds = false
    }
    packaging {
        jniLibs {
            excludes += setOf("META-INF/{AL2.0,LGPL2.1}")
        }
        resources {
            excludes += setOf(
                "**/*.md",
                "**/*.version",
                "**/*.properties",
                "**/**/*.properties",
                "META-INF/{AL2.0,LGPL2.1}",
                "META-INF/CHANGES",
                // several SSH jars carry these under the same names
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST",
                // every BouncyCastle jar carries this OSGi file under the same name; Android does not use it
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json"
            )
        }
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity:1.12.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.10.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    // Video player. The FFmpeg decoder (GPL-3.0) adds EAC3, AC3 and DTS; its version must match Media3.
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
    implementation("com.google.android.material:material:1.13.0")
    // StateFlow / Dispatchers.Main (view model, file operations)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // repeatOnLifecycle / lifecycleScope (the screens collect the view model state)
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    // QR code of the Wi-Fi server address (pure Java, same version as the WifiP2P sample)
    implementation("com.google.zxing:core:3.5.4")
    // Network locations (open-source libraries; check each licence before a store release):
    // SMB2/3 shares, SFTP over SSH, and HTTP for WebDAV. BouncyCastle is needed by SFTP on Android.
    implementation("com.hierynomus:smbj:0.13.0")
    implementation("com.hierynomus:sshj:0.38.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    // The certificate part of the same release (PDFBox uses it too, see below); brings bcutil with it.
    implementation("org.bouncycastle:bcpkix-jdk18on:1.78.1")
    // Music tag editor (LGPL-2.1+), the library Ordo Music uses for ID3, Vorbis and MP4 tags
    implementation("net.jthink:jaudiotagger:3.0.1")
    // APK signing and verification (AOSP apksig port, Apache 2.0), the version Wize uses
    implementation("com.github.MuntashirAkon:apksig-android:4.4.0")
    // Fingerprint or face unlock for the vault (BiometricPrompt)
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Transfer queue and scheduled backups (WorkManager, Apache 2.0)
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // 7z archives: Apache Commons Compress (Apache 2.0) and the XZ decoder it uses for LZMA (public domain)
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.tukaani:xz:1.10")
    // Zstandard (.zst, .tar.zst): the native library Commons Compress needs for it. Android needs the AAR, which carries the
    // .so files for every ABI (about 1 MB more in the APK). BSD licence; the version Commons Compress 1.27.1 is built with.
    implementation("com.github.luben:zstd-jni:1.5.6-4@aar")
    // Reads the text of a PDF with the place of every letter: selecting, copying and searching text. Android's PDF renderer only
    // draws pages. Apache 2.0; adds about 6 MB to the APK.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0") {
        // PDFBox brings BouncyCastle's "jdk15to18" jars: the same classes as the "jdk18on" jars above, which SSH and SMB use.
        // An APK can hold a class only once ("Duplicate class org.bouncycastle..."), so PDFBox gets the newer set instead.
        exclude(group = "org.bouncycastle")
    }
    // Password-protected ZIP (read ZipCrypto and AES, write AES-256). Apache 2.0, the version FreeFile builds with.
    implementation("net.lingala.zip4j:zip4j:2.11.5")
    // RAR reading (junrar, the library Amaze and Ghost Files use). Check its licence before a store release.
    implementation("com.github.junrar:junrar:7.5.5")
    // Shizuku: shell rights without root (Android/data of other apps). The same version Ghost Files builds with.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // The real terminal: Termux's terminal emulator and view (Apache 2.0), prebuilt with their native PTY code
    implementation("com.github.termux.termux-app:terminal-emulator:v0.118.0")
    implementation("com.github.termux.termux-app:terminal-view:v0.118.0")
    // SFTP server: Apache MINA SSHD (Apache 2.0), the version Ghost Files builds with
    implementation("org.apache.sshd:sshd-core:2.13.2")
    implementation("org.apache.sshd:sshd-sftp:2.13.2")
    // Lua for the script screen (pure Java, MIT licence), the version FreeFile builds with
    implementation("org.luaj:luaj-jse:3.0.1")
    // Unit tests for the pure logic (run on the JVM, no phone needed)
    testImplementation("junit:junit:4.13.2")
}
