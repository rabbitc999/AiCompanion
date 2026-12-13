plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.rabbitc.aicompanion"
    compileSdk = 35
    // 本机已安装的 NDK；AGP 8.x 要求显式声明，否则配置期就报 NDK not configured。
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.rabbitc.aicompanion"
        minSdk = 26
        targetSdk = 35
        versionCode = 78
        versionName = "1.6.8"

        // LUA-HAL 插件引擎：插件脚本跑在 native LuaState 里，
        // 只编 64 位，避免 32 位 ABI 上指针/jlong 转换多一套验证面。
        externalNativeBuild {
            cmake {
                cppFlags("")
                arguments("-DANDROID_STL=c++_static")
                abiFilters("arm64-v8a", "x86_64")
            }
        }
        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            // 不写 version：让 AGP 用 local.properties 的 cmake.dir（本机系统 CMake 3.29.2）
        }
    }

    signingConfigs {
        // 正式签名：把 keystore 放到 android/keystore/companion-release.jks，
        // 密码写在 ~/.gradle/gradle.properties（不进仓库）即可被下面读取。
        create("official") {
            val storeFilePath = (project.findProperty("COMPANION_STORE_FILE") as String?)
                ?: "keystore/companion-release.jks"
            val store = rootProject.file(storeFilePath)
            if (store.exists()) {
                storeFile = store
                storePassword = project.findProperty("COMPANION_STORE_PASSWORD") as String?
                keyAlias = (project.findProperty("COMPANION_KEY_ALIAS") as String?) ?: "companion"
                keyPassword = project.findProperty("COMPANION_KEY_PASSWORD") as String?
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // 有正式 keystore 就用它；没有时回落到本机 debug 签名，
            // 这样侧载升级能覆盖已装的调试包、聊天数据不丢。
            signingConfig = if (rootProject.file(
                    (project.findProperty("COMPANION_STORE_FILE") as String?)
                        ?: "keystore/companion-release.jks",
                ).exists()
            ) {
                signingConfigs.getByName("official")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        viewBinding = true
        // 仅用于判断 BuildConfig.DEBUG：调试面板（如主动消息 30 秒测试）只在 debug 包出现
        buildConfig = true
    }

    // v3 种子库只在 debug 包打包进 assets：设置页「换入 v3 种子库 → 下次启动」用来在真机上验证
    // v3→v4（AI 群聊）迁移，release 包里不存在这个文件，也没有入口。
    sourceSets.getByName("debug") {
        assets.srcDirs("src/testFixtures/assets")
    }

}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-sse:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.core:core-ktx:1.15.0")

    // Markdown 附件预览：原生 Spannable 渲染，覆盖标题/列表/表格/代码/LaTeX 公式。
    // ext-latex 内部用 jlatexmath-android 把 $$...$$ 和 $...$ 真正渲染成公式图，
    // 不自己写解析——零依赖只适用于文件抽取那条路（FileTextExtractor），UI 渲染用框架更稳。
    val markwon = "4.6.2"
    implementation("io.noties.markwon:core:$markwon")
    implementation("io.noties.markwon:ext-tables:$markwon")
    implementation("io.noties.markwon:inline-parser:$markwon")
    implementation("io.noties.markwon:ext-latex:$markwon")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
