plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

import groovy.json.JsonSlurper
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * D-L3（WO36）构建期盖戳：内置万象方案版本取自随包 resource.zip
 * 内的 shared/version.txt，不再手写常量（常量曾停在 v18.0.15 与
 * 实际内置 18.1.0 脱节，方案页本地版本错报）。配置期读取：zip
 * 不在／条目缺失／内容非法时回落到哨兵值并告警，不让
 * 构建失败——resource.zip 是 gitignored 生成物，干净检出时可
 * 能不在。回落值是哨兵（WO45 P3：旧回落值 18.1.13 与真实
 * 18.1.13 无法区分，WanxiangUpdateManagerTest 钉住
 * BUILTIN_SCHEMA_VERSION == "v18.1.13" 时 zip 缺失也照过；
 * 哨兵使测试在 zip 缺失时失败，显式告警）。
 * 盖戳验证：测试直接读取 app/src/main/assets/resource.zip 中的
 * shared/version.txt，并与构建生成的 BUILTIN_SCHEMA_VERSION 比较；
 * 资源可按已验证的版本随包发布，不要求追到最新版。
 * 注意：构建脚本里 `java` 会解析到 Java 插件扩展，不能写
 * `java.util.zip.ZipFile` 全限定名，故用上面 import；`try` 不作
 * 返回值表达式，用语句形式＋显式 return。
 */
fun readBundledWanxiangVersionForStamp(): String {
    val fallback = "0.0.0-unknown"
    val zipFile = file("src/main/assets/resource.zip")
    if (!zipFile.isFile) {
        logger.warn("D-L3: resource.zip 缺失，BUILTIN_SCHEMA_VERSION 回落到 v$fallback")
        return fallback
    }
    try {
        ZipFile(zipFile).use { zip ->
            val entry = zip.getEntry("shared/version.txt")
            if (entry == null) {
                logger.warn("D-L3: resource.zip 内无 shared/version.txt，BUILTIN_SCHEMA_VERSION 回落到 v$fallback")
                return fallback
            }
            // 有界读 + 严格版本形：该字符串会插进生成的 BuildConfig，
            // 不许任意尾随字符（引号等）跟进来，也不许无界读撑爆构建。
            val raw = zip.getInputStream(entry).use { it.readNBytes(257) }
            if (raw.size > 256) {
                logger.warn("D-L3: shared/version.txt 过长，BUILTIN_SCHEMA_VERSION 回落到 v$fallback")
                return fallback
            }
            val text = String(raw, StandardCharsets.UTF_8).trim()
            if (!text.matches(Regex("\\d+\\.\\d+\\.\\d+([.-][0-9A-Za-z.-]+)?"))) {
                logger.warn("D-L3: shared/version.txt 内容非法（'$text'），BUILTIN_SCHEMA_VERSION 回落到 v$fallback")
                return fallback
            }
            return text
        }
    } catch (e: Exception) {
        logger.warn("D-L3: 读 resource.zip 失败（${e.message}），BUILTIN_SCHEMA_VERSION 回落到 v$fallback")
        return fallback
    }
}

@Suppress("UnstableApiUsage") android {
    namespace = "com.jobeen.hime"
    compileSdk = 37
    // 显式锁定 NDK 版本，避免换机器或 AGP 升级时默认 NDK 悄悄变化、
    // 原生产物不可复现（取本机实际在用版本）
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.jobeen.hime"
        minSdk = 24
        //noinspection OldTargetApi
        targetSdk = 36
        // P1-1：正式版线 versionCode 从 2 起——历史上 versionCode 恒为 1
        //（初版 1.0.0 草稿与预览 v0.0.1.1 均用 1），已装机的预览版
        //（versionCode 1）须能覆盖升级到正式版，故正式版必须高于 1。
        versionCode = 42
        versionName = "0.1.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // 应用名/输入法名不写在 strings.xml 里：debug 需要在同一资源名上
        // 覆盖成不同值（见 buildTypes.debug），resValue 按构建类型生成
        resValue("string", "app_name", "Hime")

        // D-L3 构建期盖戳：内置万象版本由构建期从 resource.zip 内
        // shared/version.txt 取值生成（见文件头 readBundledWanxiangVersionForStamp），
        // 运行时只作 shared/version.txt 读不到时的兜底。
        buildConfigField(
            "String",
            "BUILTIN_SCHEMA_VERSION",
            "\"v${readBundledWanxiangVersionForStamp()}\"",
        )

        ndk {
            //noinspection ChromeOsAbiSupport
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                arguments += "-DANDROID_STL=c++_shared"
                arguments += "-DENABLE_LOGGING=OFF"
                arguments += "-DALSO_LOG_TO_STDERR=OFF"
                arguments += "-DCMAKE_BUILD_TYPE=Release"
            }
        }
    }

    packaging {
        // window-core 与 window-core-jvm
        // 两个包都带同路径 LICENSE 文本，类不冲突、仅资源文件撞路径，排除即可
        resources {
            excludes += "META-INF/androidx/window/window-core/LICENSE.txt"
        }
        jniLibs {
            useLegacyPackaging = true
            // QNN 运行时已删除：剔除 sherpa-onnx AAR 内随包的 QNN 原生库
            //（选包写死 int8 家族、运行时无 QNN 路径，此前为纯死重量）
            excludes += listOf(
                "**/libQnnHtp.so",
                "**/libQnnSystem.so",
                "**/libQnnHtpV81*.so",
            )
        }
    }

    // Hime 专用持久签名：VM 重置会丢 /root/.android 下的 debug key，
    // 为避免签名变化导致无法覆盖安装，所有构建统一用此 key。
    // 密码放在 ~/.gradle/gradle.properties（HIME_*），不进仓库；没有配置时回退默认 debug 签名。
    signingConfigs {
        create("himeStable") {
            val ksPath = project.findProperty("HIME_STORE_FILE") as String?
            if (ksPath != null && file(ksPath).exists()) {
                storeFile = file(ksPath)
                storePassword = project.findProperty("HIME_STORE_PASSWORD") as String?
                keyAlias = project.findProperty("HIME_KEY_ALIAS") as String?
                keyPassword = project.findProperty("HIME_KEY_PASSWORD") as String?
            }
        }
    }

    flavorDimensions += "mode"
    productFlavors {
        create("full") { dimension = "mode" }
        create("offline") { dimension = "mode" }
    }
    buildTypes {
        debug {
            // debug 带 .debug 后缀，与正式版不同包名：同机可并存，
            // 跑仪器测试/调试装包不会覆盖或清掉正式版的数据
            applicationIdSuffix = ".debug"
            // 同机并存时与正式版区分应用名/输入法名，避免启用错输入法
            resValue("string", "app_name", "Hime Debug")
            // debug 不再共用生产签名：.debug 后缀已保证与正式版不同包名、
            // 可同机并存，稳定签名没有必要；debuggable 的包带着生产签名
            // 身份只会放大 debug 专属组件/adb 面。回落默认 debug 签名。
            // 注意：已装的旧 debug 包（生产签名）需卸载后才能装新 debug 包。
        }
        release {
            // 与已发布版本同一把 key，保证覆盖升级；未配 HIME_STORE_FILE 时
            // 不赋值 signingConfig（不回退 debug 签名），且请求 release
            // 产物任务时由文件末尾的 taskGraph 拦截直接抛错（见下）。
            val ksPath = project.findProperty("HIME_STORE_FILE") as String?
            if (ksPath != null && file(ksPath).exists()) {
                signingConfig = signingConfigs.getByName("himeStable")
            }
            // R8 第二步：2026-10-01 开启 isShrinkResources（LauncherIcon 用 getIdentifier 动态查表 hime_icon_* 与 mipmap/ic_*，靠 res/values/keep.xml 保留）
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
        // WO52 3.1b：IRimeService.aidl（:ime Service Binder 面）
        aidl = true
        // app_name 走 resValue 按构建类型生成（见 defaultConfig）
        resValues = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.directories.add("src/main/libs")
            assets {
                directories.add("src/main/assets")
                // 许可证文件单源生成的 assets（见 syncLicenses 任务）
                directories.add("build/generated/licensesAssets")
            }
        }
    }

    // Lint 基线（WO47）：0 个 LocalContextGetResourceValueCall 存量冻结——
    // 回调 lambda 里调不了 stringResource()，换语言不刷新对本应用零影响；
    // 新增的同类错误仍会拦 CI。真缺陷（16 NewApi＋1 NonObservableLocale）已修掉，不在基线里。
    lint {
        baseline = file("lint-baseline.xml")
    }
}

// 许可证单源：根目录 THIRD_PARTY_NOTICES.md 与 licenses/ 是唯一维护源，
// 构建时同步进生成的 assets 目录随 APK 分发（应用内「关于 → 开源许可」
// 读 assets/licenses/）。不要再往 app/src/main/assets 里放手工副本。
val syncLicenses = tasks.register<Copy>("syncLicenses") {
    from(rootProject.file("THIRD_PARTY_NOTICES.md")) {
        into("licenses")
    }
    from(rootProject.file("licenses")) {
        into("licenses")
    }
    into(layout.buildDirectory.dir("generated/licensesAssets"))
}
// 助手资源校验（来源：配置助手移植 S1，Groovy JsonSlurper＋MessageDigest，标准库）：
// 只校验已入仓的资源；构建绝不依赖维护者的本地 skill 目录。
// S1 尚无 assistants/ 资源（S4 入），此时只记一行跳过、不拦构建；
// S4 入资源后同一任务自动校验 layout＋rime 两份 manifest（SHA-256、
// LF 规范化口径与 .gitattributes 一致）。
val verifyAssistantAssets = tasks.register("verifyAssistantAssets") {
    group = "verification"
    description = "Verify bundled assistant skill manifest (layout)"
    val assistantRoot = layout.projectDirectory.dir("src/main/assets/assistants")
    // S4 已落地 layout manifest 的资产：声明输入目录，资产变化即重新校验。
    inputs.dir(assistantRoot)
    doLast {
        fun verify(kind: String, manifestName: String, canonicalLf: Boolean) {
            val root = assistantRoot.dir(kind).asFile
            val manifestFile = root.resolve(manifestName)
            if (!manifestFile.isFile) {
                // 资产已随包发布，manifest 缺失即完整性门失效，必须失败，
                // 不再静默跳过（删 manifest 不能绕过校验）。
                error("Missing $kind assistant manifest: $manifestName")
            }
            val manifest = JsonSlurper().parse(manifestFile) as? Map<*, *>
                ?: error("Invalid $kind assistant manifest")
            require(manifest["version"].toString() == "1") { "Unsupported $kind assistant manifest" }
            val rawFiles = manifest["files"] as? Map<*, *>
                ?: error("Missing $kind assistant manifest files")
            require(rawFiles.isNotEmpty()) { "Empty $kind assistant manifest" }
            val files = rawFiles.entries.associate { (path, hash) ->
                require(path is String && path.isNotBlank() && !path.startsWith("/") &&
                    !path.contains('\\') && path.split('/').none { it.isEmpty() || it == "." || it == ".." }) {
                    "Invalid $kind assistant asset path: $path"
                }
                require(hash is String && hash.matches(Regex("[0-9a-f]{64}"))) {
                    "Invalid $kind assistant asset hash: $path"
                }
                path to hash
            }
            val actual = fileTree(root).files.filter { it.isFile }.map {
                it.relativeTo(root).invariantSeparatorsPath
            }.filterNot { it == manifestName }.toSet()
            require(files.keys == actual) {
                "$kind assistant manifest differs from bundled files: missing=${actual - files.keys}, extra=${files.keys - actual}"
            }
            files.forEach { (path, expected) ->
                val file = root.resolve(path)
                require(file.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())) {
                    "$kind assistant asset escapes its bundle: $path"
                }
                val bytes = file.readBytes().let {
                    if (!canonicalLf) it else StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(it)).toString().replace("\r\n", "\n")
                        .toByteArray(StandardCharsets.UTF_8)
                }
                val actualHash = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                require(actualHash == expected) { "$kind assistant asset changed: $path" }
            }
            logger.lifecycle("Verified $kind assistant assets: ${files.size} files")
        }
        verify("layout", "skill-manifest.json", canonicalLf = true)
        // rime 宿主提示文件（SKILL.md/system.md/index.md/references）与
        // rime-knowledge 子树同在 source-manifest.json 覆盖内，整树校验。
        verify("rime", "source-manifest.json", canonicalLf = true)
        // rime-knowledge：Hime 自家重写的 Rime 知识库（25 文件），manifest 在
        // rime/rime-knowledge/skill-manifest.json；键相对 rime-knowledge/。
        // source-manifest 已补齐宿主文件与嵌套 manifest 的哈希，恢复整树
        // 校验（旧注释的修剪口径作废）；rime-knowledge 子树另有独立清单。
        verify("rime/rime-knowledge", "skill-manifest.json", canonicalLf = true)
    }
}

tasks.named("preBuild") {
    dependsOn(syncLicenses)
    dependsOn(verifyAssistantAssets)
}

// release 构建 fail-fast：HIME 持久签名未配置时，release 的 signingConfig
// 不会被赋值，AGP 产出未签名包——能装但覆盖不了已发布版本，且构建不报错、
// 极易误发。仅当本次调用包含 release 产物任务时拦截；debug 构建、单元测试、
// lint 等不受影响（debug 仍可回退默认签名）。产物任务判定：任务名含
// Release 且以前缀 assemble/bundle/install/publish/package/sign 任一
// 开头——旧版只筛前四类，漏了直接跑 packageRelease（assemble 的
// 依赖链外单点产物入口）与签名任务；testReleaseUnitTest、lintRelease、
// mergeReleaseResources 等非产物任务前缀不在此列，恒不拦截。
// 判断按实际任务图（taskGraph.whenReady）而非 startParameter 原始字符串：
// 命令行缩写（aR）与聚合任务（build 经 assemble 带出 assembleRelease）的
// 原始字符串都对不上 Release 任务名，会漏拦；任务图展开后是真实任务名。
val himeKsPath = project.findProperty("HIME_STORE_FILE") as String?
val himeSigningConfigured = himeKsPath != null && file(himeKsPath).exists()
// 生产签名证书 SHA-256（与 tools/verify_release.sh EXPECTED_SIGNER_SHA256
// 同一常量）：本地 release 门不只看 keystore 文件存在，还核对它就是生产
// key，错 key/调试 key 签出的包在构建期就拦下。CI 用临时 key 只验构建
// 时显式传 -PHIME_ALLOW_NONPROD_SIGNER=true 豁免（见 ci.yml）。
val himeExpectedSignerSha256 =
    "3b7c73facdfe4e2c53b6dc1aafe249662d2d5fd211a65ec6d938e118eb074c5a"
val himeAllowNonProdSigner =
    (project.findProperty("HIME_ALLOW_NONPROD_SIGNER") as String?) == "true"
fun himeSignerSha256(): String? {
    val ksPath = himeKsPath ?: return null
    val storePassword = project.findProperty("HIME_STORE_PASSWORD") as String?
    val keyAlias = project.findProperty("HIME_KEY_ALIAS") as String?
    if (storePassword == null || keyAlias == null) return null
    return try {
        val keyStore = KeyStore.getInstance(file(ksPath), storePassword.toCharArray())
        val cert = keyStore.getCertificate(keyAlias) ?: return null
        MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    } catch (e: Exception) {
        null
    }
}
run {
    // whenReady 在 Kotlin DSL 里用对象表达式实现 Action，避免 SAM 推断歧义
    gradle.taskGraph.whenReady(
        object : org.gradle.api.Action<org.gradle.api.execution.TaskExecutionGraph> {
            override fun execute(graph: org.gradle.api.execution.TaskExecutionGraph) {
                val releaseTaskRequested = graph.allTasks.any { task ->
                    val name = task.name
                    name.contains("Release") &&
                        (name.startsWith("assemble") || name.startsWith("bundle") ||
                            name.startsWith("install") || name.startsWith("publish") ||
                            name.startsWith("package") || name.startsWith("sign"))
                }
                if (releaseTaskRequested && !himeSigningConfigured) {
                    throw GradleException(
                        "Hime 签名配置缺失（gradle.properties 未配置 HIME_STORE_FILE 或 key 文件不存在），" +
                            "release 构建已拦截：未签名包无法覆盖升级已发布版本。"
                    )
                }
                if (releaseTaskRequested && himeSigningConfigured && !himeAllowNonProdSigner) {
                    val signer = himeSignerSha256()
                    if (signer != himeExpectedSignerSha256) {
                        throw GradleException(
                            "Hime 签名证书不是生产 key（got=$signer），release 构建已拦截；" +
                                "只验构建的临时 key 请显式传 -PHIME_ALLOW_NONPROD_SIGNER=true。"
                        )
                    }
                }
            }
        }
    )
}

// Room 架构导出（配合 @Database exportSchema=true）：每次版本升级把
// schema JSON 生成到 app/schemas 并随代码提交，供迁移测试比对
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // sherpa-onnx 1.13.5-qnn：唯一本地 AAR，来源 k2-fsa/sherpa-onnx releases；
    // sha256: 49fb0cb0e8ff126471080886f47cae6e71fc253ce0e348036da4c7ca7dd74f3a
    implementation(files("libs/sherpa-onnx-1.13.5-qnn.aar"))
    // Pinned offline copy; source, hash and license are recorded beside the JAR.
    implementation(files("libs/snakeyaml-2.0.jar"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.timber)
    // B3：图标主题 SVG→Drawable（AndroidSvgRenderer）。
    implementation(libs.androidsvg)
    implementation(libs.okhttp)
    implementation(libs.rhino)
    implementation(libs.commons.compress)
    implementation(libs.zxing.android.embedded)
    implementation(libs.splitties.bitflags)
    implementation(libs.splitties.views.dsl)
    implementation(libs.splitties.views.dsl.constraintlayout)
    implementation(libs.kaml)
    implementation(libs.kodein.di)
    implementation(libs.iconics.core)
    implementation(libs.androidx.recyclerview)
    implementation(libs.flexbox)
    implementation(libs.bravh)
    implementation(libs.paging.runtime)
    implementation(libs.androidx.preference)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.room.paging)
    implementation(libs.splitties.systemservices)
    implementation(libs.splitties.resources)
    implementation(libs.splitties.views.dsl.recyclerview)
    implementation(libs.splitties.views.recyclerview)
    implementation(libs.splitties.views.dsl.coordinatorlayout)
    // B-D9 跟进：主源码直接用 androidx.appcompat（见上 libs.versions.toml 注），直引。
    implementation(libs.androidx.appcompat)
    constraints {
        // B-D9 删 material 1.14.0 的连锁：material 以前以传递约束把一批 androidx
        // 构件拉到新版；删掉后 Gradle 按其他库的要求解析到旧版，旧版未进
        // verification-metadata.xml，CI 依赖校验失败，且运行时版本也被降级。
        // 钉住基底（staging 4a50dfd5）已解析且已校验的版本，恢复除 material
        // 之外的原解析图。版本来源：基底 verification-metadata.xml + 基底
        // fullDebugRuntimeClasspath 解析结果（本地复现核对）。
        // constraintlayout：Splitties 只要求 1.1.3，material 带入 2.2.1。
        implementation("androidx.constraintlayout:constraintlayout:2.2.1")
        // 以下 7 个是 CI 21 个校验失败构件涉及的模块（基底解析版本）：
        // appcompat 1.2.0 / appcompat-resources / customview 1.0.0 /
        // drawerlayout 1.0.0 / dynamicanimation 1.0.0 / emoji2 1.2.0 /
        // fragment 1.1.0 均回落到旧版未校验版本。
        implementation("androidx.appcompat:appcompat:1.7.0")
        implementation("androidx.appcompat:appcompat-resources:1.7.0")
        implementation("androidx.customview:customview:1.2.0")
        implementation("androidx.drawerlayout:drawerlayout:1.1.1")
        implementation("androidx.dynamicanimation:dynamicanimation:1.1.0")
        implementation("androidx.emoji2:emoji2:1.4.0")
        implementation("androidx.fragment:fragment:1.5.4")
        // emoji2-views-helper：同机制同族（基底 1.4.0，删后回落到 appcompat
        // 1.7.0 要求的 1.2.0；1.2.0 虽已校验但属运行时降级，一并钉住）。
        implementation("androidx.emoji2:emoji2-views-helper:1.4.0")
        // 其余 4 个失败模块（documentfile / legacy-support-core-utils /
        // localbroadcastmanager / print）不另钉：基底解析图里根本没有它们，
        // 它们只是 appcompat 1.2.0 / fragment 1.1.0 的传递依赖，appcompat
        // 钉回 1.7.0 后即随旧版一起消失（元数据里也无任何版本条目）。
    }
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.autofill)
    // 折叠屏：分体两半居中在折痕两边、半折时键盘铺满下半屏（KeyboardFoldWatcher，§3.2-19）。
    implementation(libs.androidx.window)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    // rebase 跟进：#333 的 PerfPanelSupport 用 material 的 Hct，B-D9 删依赖后
    // 编译不到 Hct，恢复本行（其余 B-D9 内容不动）。
    implementation(libs.material)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.backdrop)
    implementation(libs.shapes)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    debugImplementation(libs.androidx.compose.ui.tooling)
    // 自定义 lint 规则（lint-checks 模块）：随 v0.0.1.7 出，历轮教训规则化。
    lintChecks(project(":lint-checks"))
}
