import java.util.Properties

plugins {
    id("com.android.application")
}

val moduleDirectory = rootProject.layout.projectDirectory.dir("module")
val moduleProps = Properties().apply {
    moduleDirectory.file("module.prop").asFile.reader(Charsets.UTF_8).use { load(it) }
}
val bundledModuleId = requireNotNull(moduleProps.getProperty("id"))
require(bundledModuleId.matches(Regex("[a-zA-Z][a-zA-Z0-9._-]*")))
val bundledModuleVersion = requireNotNull(moduleProps.getProperty("version"))
val bundledModuleVersionCode = requireNotNull(moduleProps.getProperty("versionCode")).toInt()
val moduleAssetsDir = layout.buildDirectory.dir("generated/moduleAssets").get().asFile
val moduleArchive = moduleAssetsDir.resolve("module/$bundledModuleId.zip")
val moduleZipScript = rootProject.file("scripts/build-zip.py")
val packageModuleAsset = tasks.register<Exec>("packageModuleAsset") {
    inputs.file(moduleZipScript)
    inputs.dir(moduleDirectory)
    outputs.file(moduleArchive)
    commandLine("python3", moduleZipScript, "--asset-output", moduleArchive)
}

// lint も生成した assets を直接参照するため、依存関係を明示する。
tasks.matching {
    (it.name.startsWith("merge") && it.name.endsWith("Assets")) ||
        (it.name.startsWith("lint") && it.name.contains("Analyze")) ||
        (it.name.startsWith("generate") && it.name.contains("Lint"))
}.configureEach {
    dependsOn(packageModuleAsset)
}

val signingPropsPath =
    System.getenv("GALAXY_MEMORY_DIET_SIGNING_PROPS")
        ?: "${System.getProperty("user.home")}/.android/keystores/galaxy-memory-diet-signing.properties"
val signingPropsFile = file(signingPropsPath)
val releaseSigningProps = Properties().apply {
    if (signingPropsFile.isFile) {
        signingPropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "net.ryuya_dev.galaxymemorydiet"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "net.ryuya_dev.galaxymemorydiet"
        minSdk = 36
        targetSdk = 37
        versionCode = 115
        versionName = "1.0.15"
        require(versionCode == bundledModuleVersionCode && "v$versionName" == bundledModuleVersion) {
            "アプリと module.prop のバージョンが一致しません"
        }
        buildConfigField("String", "BUNDLED_MODULE_ID", "\"$bundledModuleId\"")
        buildConfigField("String", "BUNDLED_MODULE_VERSION_NAME", "\"$bundledModuleVersion\"")
        buildConfigField("int", "BUNDLED_MODULE_VERSION_CODE", bundledModuleVersionCode.toString())
    }

    sourceSets.getByName("main").assets.directories.add(moduleAssetsDir.path)

    androidResources {
        localeFilters += listOf("ja", "en", "ko", "zh-rCN", "zh-rTW", "ru", "pt-rBR", "in", "tr", "es")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (signingPropsFile.isFile) {
            create("release") {
                storeFile = file(releaseSigningProps.getProperty("storeFile"))
                storePassword = releaseSigningProps.getProperty("storePassword")
                keyAlias = releaseSigningProps.getProperty("keyAlias")
                keyPassword = releaseSigningProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            vcsInfo { include = false }
            if (signingPropsFile.isFile) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    packaging {
        resources {
            // 実行時に不要なメタファイルのみ除外（META-INF/services/ は保持）
            excludes +=
                listOf(
                    "DebugProbesKt.bin",
                    "kotlin/**",
                    "META-INF/*.version",
                    "META-INF/androidx/**",
                    "META-INF/LICENSE*",
                    "META-INF/NOTICE*",
                    "META-INF/*.kotlin_module",
                    "META-INF/AL2.0",
                    "META-INF/LGPL2.1",
                )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
    }
}

dependencies {
    implementation("com.google.android.material:material:1.14.0")
    testImplementation("junit:junit:4.13.2")
}
