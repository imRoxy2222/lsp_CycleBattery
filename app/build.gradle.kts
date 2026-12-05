import java.io.File
import java.util.Properties
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import org.gradle.api.tasks.Input
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 签名配置（keystore.properties 在项目根目录，与 keystore/ 一起提交到私有仓库）
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

/**
 * versionCode 数据源：当前分支提交 commit 数（git rev-list --count HEAD）。
 * 用 ValueSource 包装以兼容配置缓存（值变化时 Gradle 会自动失效缓存）。
 * git 不可用（未初始化仓库/无 git 命令）时回退为 1，保证任何环境都能构建。
 */
interface CommitCountParameters : ValueSourceParameters {
    @get:Input
    val projectDir: Property<String>
}

abstract class CommitCountValueSource : ValueSource<Int, CommitCountParameters> {
    override fun obtain(): Int = try {
        val process = ProcessBuilder("git", "rev-list", "--count", "HEAD")
            .directory(File(parameters.projectDir.get()))
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        process.waitFor()
        output.toIntOrNull() ?: 1
    } catch (_: Throwable) {
        1
    }
}

val commitCount: Int = providers.of(CommitCountValueSource::class.java) {
    parameters.projectDir.set(rootDir.absolutePath)
}.get()

/**
 * versionName 数据源：取最近可达语义化 tag 的版本部分。
 * tag 格式为 <版本>-<commit数>（如 2.2-30），旧格式 N-C 不参与匹配。
 * git 不可用或还没有语义化 tag 时回退为 0.0。
 */
interface VersionNameParameters : ValueSourceParameters {
    @get:Input
    val projectDir: Property<String>
}

abstract class VersionNameValueSource : ValueSource<String, VersionNameParameters> {
    override fun obtain(): String = try {
        val process = ProcessBuilder(
            "git", "describe", "--tags", "--abbrev=0", "--match", "[0-9]*.[0-9]*-[0-9]*"
        )
            .directory(File(parameters.projectDir.get()))
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText().trim()
        val exitCode = process.waitFor()
        val version = output.substringBeforeLast('-')
        if (exitCode == 0 && Regex("""^[0-9]+(\.[0-9]+)+$""").matches(version)) version else "0.0"
    } catch (_: Throwable) {
        "0.0"
    }
}

val releaseVersionName: String = providers.of(VersionNameValueSource::class.java) {
    parameters.projectDir.set(rootDir.absolutePath)
}.get()

android {
    namespace = "io.github.imroxy2222.lsp_coloros17cyclebattery"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.imroxy2222.lsp_coloros17cyclebattery"
        minSdk = 35
        targetSdk = 37
        versionCode = commitCount
        versionName = releaseVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("module") {
            if (keystoreProps.getProperty("storeFile") != null) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            if (keystoreProps.getProperty("storeFile") != null) {
                signingConfig = signingConfigs.getByName("module")
            }
        }
        debug {
            if (keystoreProps.getProperty("storeFile") != null) {
                // Debug 也用同一签名，避免与 Release 安装包签名冲突
                signingConfig = signingConfigs.getByName("module")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    packaging {
        jniLibs {
            // DexKit 要求 so 以解压形式存在，Xposed 环境才能 System.load
            useLegacyPackaging = true
            // libandroidx.graphics.path 自带符号信息、无对应 strip 工具可处理，
            // 显式保留以避免 "Unable to strip ..." 打包警告
            keepDebugSymbols += "**/libandroidx.graphics.path.so"
        }
    }
    buildFeatures {
        compose = true
    }
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        // 模块代码运行在 SystemUI 进程内，宿主的 kotlin.jvm.internal.Intrinsics
        // 经过 R8 裁剪，缺少 checkNotNullParameter/checkNotNullExpressionValue 等方法。
        // 关闭这些编译期空断言，避免 debug 包（未做 R8 优化）加载时报 NoSuchMethodError。
        freeCompilerArgs.addAll(
            "-Xno-param-assertions",
            "-Xno-call-assertions",
            "-Xno-receiver-assertions",
        )
    }
}

dependencies {
    // libxposed API 102：运行时由框架提供，compileOnly
    compileOnly(libs.libxposed.api)
    // 模块 App 与框架通信（RemotePreferences 配置同步）
    implementation(libs.libxposed.service)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}