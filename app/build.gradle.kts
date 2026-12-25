import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 签名配置：云端构建时由 workflow 现场生成 keystore.properties；
// 本地若已有 keystore.properties 也会自动使用（该文件与 keystore/ 已 .gitignore）
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties()
val hasKeystore = keystorePropsFile.exists()
if (hasKeystore) {
    FileInputStream(keystorePropsFile).use { keystoreProps.load(it) }
}

android {
    namespace = "com.buddy.voyagerx"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.buddy.voyagerx"
        minSdk = 26 // libxposed api 最低要求 Android 8.0
        targetSdk = 35
        versionCode = 4
        versionName = "1.3.0"
        setProperty("archivesBaseName", "GemDock-v$versionName")
    }

    signingConfigs {
        if (hasKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // 注意：开启混淆时必须保留 java_init.list 里声明的入口类
            // （proguard-rules.pro 已配置 -adaptresourcefilecontents）
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

val abiVersionCodes = mapOf(
    "armeabi-v7a" to 1,
    "arm64-v8a" to 2,
    "x86" to 3,
    "x86_64" to 4
)

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters
                .find { it.filterType == com.android.build.api.variant.FilterConfiguration.FilterType.ABI }
                ?.identifier
            val abiCode = abiVersionCodes[abi] ?: 0
            val baseCode = android.defaultConfig.versionCode ?: 1
            output.versionCode.set(baseCode * 10 + abiCode)
        }
    }
}

dependencies {
    // Xposed / LSPosed 现代 API 102（框架在运行时注入实现，模块侧只编译不打包）
    compileOnly("io.github.libxposed:api:102.0.0")
    // 兼容传统 Xposed / LSPosed 1.8~1.10 API 82/93
    compileOnly("de.robv.android.xposed:api:82")
}
