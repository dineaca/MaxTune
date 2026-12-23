import com.android.build.api.variant.FilterConfiguration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.aboutlibraries.android)
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}

fun String.asBuildConfigString(): String =
    "\"${
        replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }\""

// No default data server: when DataServer.txt holds no URL, DATA_SERVER_URL stays empty
// and the gatekeeper check is skipped.
val fallbackDataServerUrl = ""
val dataServerUrl =
    rootProject
        .file("DataServer.txt")
        .takeIf { it.isFile }
        ?.readText()
        ?.trim()
        ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        ?: fallbackDataServerUrl
val apiBearerToken = System.getenv("API_BEARER_TOKEN")?.trim()
    ?: localProperties.getProperty("API_BEARER_TOKEN")?.trim()
    ?: ""

val discordApplicationId =
    (
        localProperties.getProperty("DISCORD_APPLICATION_ID")
            ?: System.getenv("DISCORD_APPLICATION_ID")
            ?: "1561441298752348334"
        ).trim()
val discordApplicationIdLong = discordApplicationId.toLongOrNull() ?: 1561441298752348334L
val discordRedirectScheme = "discord-$discordApplicationId"
val releaseKeystoreFile = file("keystore/release.keystore")
val releaseStorePassword =
    System.getenv("STORE_PASSWORD")?.takeIf { it.isNotBlank() }
        ?: System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val releaseKeyAlias = System.getenv("KEY_ALIAS")?.takeIf { it.isNotBlank() }
val releaseKeyPassword = System.getenv("KEY_PASSWORD")?.takeIf { it.isNotBlank() }
val hasReleaseSigningConfig =
    releaseKeystoreFile.isFile &&
        releaseStorePassword != null &&
        releaseKeyAlias != null &&
        releaseKeyPassword != null
val abiSplitsEnabled =
    providers.gradleProperty("maxtune.abiSplits").orNull?.trim()?.toBooleanStrictOrNull() ?: true

// APK file names: <app name>-v<version>-<distribution>-<device>-<abi>-<build type>.apk, for example
// MaxTune-v1.0.0-gms-mobile-arm64-release.apk. The ABI uses the release asset names (arm64, armeabi,
// x86, x86_64, universal). .github/workflows/build_apks.yml publishes the APKs under these names, and
// the in-app updater (Updater.kt) finds its release asset by APK_BASE_NAME and the part after the
// version.
fun String.asFileNamePart(): String = replace(Regex("[^A-Za-z0-9._-]"), "_")
val apkBaseName = rootProject.name.asFileNamePart()
val apkAbiNames =
    mapOf(
        "arm64-v8a" to "arm64",
        "armeabi-v7a" to "armeabi",
        "x86" to "x86",
        "x86_64" to "x86_64",
    )

android {
    namespace = "moe.rukamori.archivetune"
    compileSdk = 37
    ndkVersion = "30.0.16248370"
    compileSdkMinor = 2

    defaultConfig {
    applicationId = "com.dineaca.maxtune"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        val lastfmApiKey =
            localProperties.getProperty("LASTFM_API_KEY")
                ?: System.getenv("LASTFM_API_KEY")
                ?: ""
        val lastfmSecret =
            localProperties.getProperty("LASTFM_SECRET")
                ?: System.getenv("LASTFM_SECRET")
                ?: ""
        buildConfigField("String", "LASTFM_API_KEY", "\"$lastfmApiKey\"")
        buildConfigField("String", "LASTFM_SECRET", "\"$lastfmSecret\"")

        val togetherBearerToken =
            localProperties.getProperty("TOGETHER_BEARER_TOKEN")
                ?: System.getenv("TOGETHER_BEARER_TOKEN")
                ?: ""
        buildConfigField("String", "TOGETHER_BEARER_TOKEN", "\"$togetherBearerToken\"")

        buildConfigField("String", "DATA_SERVER_URL", dataServerUrl.asBuildConfigString())
        buildConfigField("String", "API_BEARER_TOKEN", apiBearerToken.asBuildConfigString())
        buildConfigField("boolean", "GATEKEEPER_ENABLED", "false")
        buildConfigField("boolean", "LEAK_CANARY_TOGGLE_AVAILABLE", "false")

        val nightlyBuildHash =
            (
                localProperties.getProperty("NIGHTLY_BUILD_HASH")
                    ?: System.getenv("NIGHTLY_BUILD_HASH")
                    ?: ""
                ).trim()
        buildConfigField("String", "NIGHTLY_BUILD_HASH", "\"$nightlyBuildHash\"")

        val nightlyVersionName =
            providers.gradleProperty("nightlyVersionName").orNull?.trim().orEmpty()
        if (nightlyVersionName.isNotEmpty()) {
            versionName = nightlyVersionName
        }
        buildConfigField("String", "DISTRIBUTION", "\"gms\"")
        buildConfigField("boolean", "UPDATER_AVAILABLE", "true")

        val githubOwner =
            System.getenv("GITHUB_OWNER")?.trim()
                ?: localProperties.getProperty("GITHUB_OWNER")?.trim()
                ?: "dineaca"
        val githubRepo =
            System.getenv("GITHUB_REPO")?.trim()
                ?: localProperties.getProperty("GITHUB_REPO")?.trim()
                ?: "MaxTune"
        buildConfigField("String", "GITHUB_OWNER", githubOwner.asBuildConfigString())
        buildConfigField("String", "GITHUB_REPO", githubRepo.asBuildConfigString())
        buildConfigField("boolean", "IS_NIGHTLY_BUILD", "false")

        val releaseGithubOwner =
            System.getenv("RELEASE_GITHUB_OWNER")?.trim()
                ?: localProperties.getProperty("RELEASE_GITHUB_OWNER")?.trim()
                ?: githubOwner
        val releaseGithubRepo =
            System.getenv("RELEASE_GITHUB_REPO")?.trim()
                ?: localProperties.getProperty("RELEASE_GITHUB_REPO")?.trim()
                ?: githubRepo
        buildConfigField("String", "RELEASE_GITHUB_OWNER", releaseGithubOwner.asBuildConfigString())
        buildConfigField("String", "RELEASE_GITHUB_REPO", releaseGithubRepo.asBuildConfigString())
        buildConfigField("String", "APK_BASE_NAME", apkBaseName.asBuildConfigString())

        externalNativeBuild {
            cmake {
                cFlags("-ffile-prefix-map=${rootProject.projectDir}=.")
                cppFlags("-ffile-prefix-map=${rootProject.projectDir}=.")
                arguments("-DCMAKE_SHARED_LINKER_FLAGS=-Wl,--build-id=none")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    flavorDimensions += listOf("distribution", "device")
    productFlavors {
        create("gms") {
            dimension = "distribution"
            isDefault = true
            buildConfigField("String", "DISTRIBUTION", "\"gms\"")
            buildConfigField("boolean", "UPDATER_AVAILABLE", "true")
            buildConfigField("String", "DISCORD_APPLICATION_ID", "\"$discordApplicationId\"")
            buildConfigField("long", "DISCORD_APPLICATION_ID_LONG", "${discordApplicationIdLong}L")
            buildConfigField("String", "DISCORD_REDIRECT_SCHEME", "\"$discordRedirectScheme\"")
            manifestPlaceholders["discordRedirectScheme"] = discordRedirectScheme
        }
        create("foss") {
            dimension = "distribution"
            buildConfigField("String", "DISTRIBUTION", "\"foss\"")
            buildConfigField("boolean", "UPDATER_AVAILABLE", "true")
            buildConfigField("String", "DISCORD_APPLICATION_ID", "\"$discordApplicationId\"")
            buildConfigField("long", "DISCORD_APPLICATION_ID_LONG", "${discordApplicationIdLong}L")
            buildConfigField("String", "DISCORD_REDIRECT_SCHEME", "\"$discordRedirectScheme\"")
            manifestPlaceholders["discordRedirectScheme"] = discordRedirectScheme
        }
        create("mobile") {
            dimension = "device"
            buildConfigField("String", "DEVICE", "\"mobile\"")
        }
        create("tv") {
            dimension = "device"
            buildConfigField("String", "DEVICE", "\"tv\"")
        }
    }

    // One compile per variant produces an APK for each ABI plus a universal APK. The installed
    // APK's ABI is read at runtime (InstalledApkArchitecture), as the splits share one BuildConfig.
    // Set maxtune.abiSplits=false (e.g. in ~/.gradle/gradle.properties) for a single universal APK.
    splits {
        abi {
            isEnable = abiSplitsEnabled
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigningConfig) {
                storeFile = releaseKeystoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigningConfig) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            buildConfigField("boolean", "GATEKEEPER_ENABLED", "false")
            applicationIdSuffix = ".debug"
            isDebuggable = true
            buildConfigField("boolean", "LEAK_CANARY_TOGGLE_AVAILABLE", "true")
        }
        create("nightly") {
            applicationIdSuffix = ".nightly"
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            buildConfigField("boolean", "LEAK_CANARY_TOGGLE_AVAILABLE", "true")
            buildConfigField("boolean", "IS_NIGHTLY_BUILD", "true")
            matchingFallbacks += listOf("release")

            val nightlyReleaseOwner =
                System.getenv("NIGHTLY_RELEASE_GITHUB_OWNER")?.trim()
                    ?: localProperties.getProperty("NIGHTLY_RELEASE_GITHUB_OWNER")?.trim()
                    ?: "dineaca"
            val nightlyReleaseRepo =
                System.getenv("NIGHTLY_RELEASE_GITHUB_REPO")?.trim()
                    ?: localProperties.getProperty("NIGHTLY_RELEASE_GITHUB_REPO")?.trim()
                    ?: "MaxTune"
            buildConfigField("String", "RELEASE_GITHUB_OWNER", nightlyReleaseOwner.asBuildConfigString())
            buildConfigField("String", "RELEASE_GITHUB_REPO", nightlyReleaseRepo.asBuildConfigString())
        }
    }

    sourceSets {
        // LeakCanary wiring is identical for the two variants that bundle the library; keeping one
        // copy is what stops them from drifting apart.
        getByName("debug") { kotlin.directories.add("src/leakcanary/kotlin") }
        getByName("nightly") { kotlin.directories.add("src/leakcanary/kotlin") }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = false
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
        prefab = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        lintConfig = file("lint.xml")
        warningsAsErrors = false
        abortOnError = false
        checkDependencies = false
    }

    androidResources {
        generateLocaleConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            keepDebugSymbols += listOf(
                "**/libandroidx.graphics.path.so",
                "**/libdatastore_shared_counter.so",
                // Shipped by quickjs-kt; AGP cannot strip it and packages it as-is anyway.
                "**/libquickjs.so",
            )
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/NOTICE.md"
            excludes += "META-INF/CONTRIBUTORS.md"
            excludes += "META-INF/LICENSE.md"
        }
    }

}

kotlin {
    jvmToolchain(25)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.car.app)
    implementation(libs.guava)
    implementation(libs.coroutines.guava)
    implementation(libs.concurrent.futures)

    implementation(libs.activity)
    implementation(libs.navigation)
    implementation(libs.hilt.navigation)
    implementation(libs.datastore)
    implementation(libs.work.runtime)
    implementation(libs.androidx.browser)

    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.util)
    compileOnly(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.leakcanary.android)
    add("nightlyImplementation", libs.leakcanary.android)
    implementation(libs.compose.animation)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.reorderable)

    implementation(libs.viewmodel)
    implementation(libs.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)

    implementation(libs.material3)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.glass)
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.palette)
    implementation(libs.aboutlibraries.core)
    implementation(libs.markwon.core)
    implementation(libs.markwon.ext.strikethrough)
    implementation(libs.markwon.ext.tables)
    implementation(libs.markwon.ext.tasklist)
    implementation(libs.markwon.html)
    implementation(libs.markwon.image)
    implementation(libs.markwon.linkify)
    implementation(libs.markwon.simple.ext)

    implementation(libs.coil)
    implementation(libs.coil.gif)
    implementation(libs.coil.network.okhttp)

    implementation(libs.shimmer)
    implementation(libs.zxing.core)

    // Glance Widget support
    implementation(libs.glance)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)

    implementation(libs.media3)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.session)
    implementation(libs.media3.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.media3.ui.compose)
    add("gmsImplementation", libs.media3.cast)
    add("gmsImplementation", libs.mediarouter)
    add("gmsImplementation", libs.play.services.auth)
    implementation(libs.squigglyslider)


    implementation(libs.room.runtime)
    implementation(libs.kuromoji.ipadic)
    ksp(libs.room.compiler)
    implementation(libs.room.ktx)

    implementation(libs.apache.lang3)

    implementation(libs.hilt)
    implementation(libs.re2j)
    annotationProcessor(libs.kotlin.metadata.jvm)
    ksp(libs.hilt.compiler)
    ksp(libs.kotlin.metadata.jvm)

    implementation(project(":core"))
    implementation(project(":lyrics:kugou"))
    implementation(project(":lyrics:lrclib"))
    implementation(project(":lyrics:simpmusic"))
    implementation(project(":lyrics:paxsenix"))
    implementation(project(":lyrics:betterlyrics"))
    implementation(project(":lyrics:unison"))
    implementation(project(":lyrics:youlyplus"))
    implementation(project(":lyrics:lrcred"))
    implementation(project(":lyrics:binimum"))
    implementation(project(":lastfm"))
    implementation(project(":canvas"))
    implementation(project(":shazamkit"))
    implementation(project(":spotifycore"))
    implementation(project(":morideobfuscator"))
    implementation(project(":modules"))
    implementation(libs.material.kolor)

    implementation(libs.webkit)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.client.websockets)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.server.content.negotiation)

    coreLibraryDesugaring(libs.desugaring)

    implementation(libs.timber)
    testImplementation(libs.junit)
    testImplementation(libs.turbine)
    testImplementation(libs.org.json)
    implementation(libs.translator)
    implementation(libs.lifecycle.process)
    implementation(libs.compose.material3.adaptive)
    implementation(libs.accompanist.lyrics.ui)
    implementation(libs.accompanist.lyrics.core)
}

androidComponents {
    onVariants(selector().all()) { variant ->
        val capitalizedVariantName =
            variant.name.replaceFirstChar { character ->
                if (character.isLowerCase()) character.titlecase() else character.toString()
            }
        val generateIconPack =
            tasks.register<GenerateIconPackTask>("generate${capitalizedVariantName}IconPack") {
                // A single launcher icon ships for now: the alternate-icon catalog is empty, so only
                // DefaultIconAlias (@mipmap/ic_launcher) is generated.
                metadataFile.set(rootProject.layout.projectDirectory.file("branding/icon-pack-metadata.json"))
                svgDirectory.set(rootProject.layout.projectDirectory.dir("branding"))
                applicationId.set(variant.applicationId)
                targetActivityClassName.set("moe.rukamori.archivetune.MainActivity")
                resourceOutputDirectory.set(
                    layout.buildDirectory.dir("generated/iconPack/${variant.name}/res"),
                )
                assetOutputDirectory.set(
                    layout.buildDirectory.dir("generated/iconPack/${variant.name}/assets"),
                )
                manifestOutputFile.set(
                    layout.buildDirectory.file(
                        "generated/iconPack/${variant.name}/AndroidManifest.xml",
                    ),
                )
            }

        variant.sources.res?.addGeneratedSourceDirectory(
            generateIconPack,
            GenerateIconPackTask::resourceOutputDirectory,
        )
        variant.sources.assets?.addGeneratedSourceDirectory(
            generateIconPack,
            GenerateIconPackTask::assetOutputDirectory,
        )
        variant.sources.manifests.addGeneratedManifestFile(
            generateIconPack,
            GenerateIconPackTask::manifestOutputFile,
        )

        // APK file names, see apkBaseName. output-metadata.json lists the renamed files.
        val flavorNames =
            listOf("distribution", "device").mapNotNull { dimension ->
                variant.productFlavors.firstOrNull { (flavorDimension, _) -> flavorDimension == dimension }?.second
            }
        variant.outputs.forEach { output ->
            val abi =
                output.filters
                    .firstOrNull { filter -> filter.filterType == FilterConfiguration.FilterType.ABI }
                    ?.identifier
            val abiName = abi?.let { apkAbiNames[it] ?: it } ?: "universal"
            // "v" + version, as in the release tags (v1.0.0); a version that already starts with "v"
            // keeps a single one.
            val versionPart =
                output.versionName.orNull
                    ?.takeIf { it.isNotBlank() }
                    ?.let { versionName -> "v${versionName.removePrefix("v")}" }
                    .orEmpty()
            val fileNameParts =
                listOf(apkBaseName, versionPart) +
                    flavorNames +
                    listOf(abiName, variant.buildType.orEmpty())
            output.outputFileName.set(
                fileNameParts
                    .filter { part -> part.isNotBlank() }
                    .joinToString("-") { part -> part.asFileNamePart() } + ".apk",
            )
        }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        optIn.add("androidx.compose.material3.ExperimentalMaterial3Api")
        optIn.add("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi")
        freeCompilerArgs.addAll(
            "-opt-in=kotlin.RequiresOptIn"
        )
        // Suppress warnings
        suppressWarnings.set(true)
    }
}

configurations.configureEach {
    resolutionStrategy.force(
        "androidx.compose.runtime:runtime:${libs.versions.compose.get()}",
        "androidx.compose.foundation:foundation:${libs.versions.compose.get()}",
        "androidx.compose.ui:ui:${libs.versions.compose.get()}",
        "androidx.compose.ui:ui-util:${libs.versions.compose.get()}",
        "androidx.compose.ui:ui-tooling:${libs.versions.compose.get()}",
        "androidx.compose.animation:animation-graphics:${libs.versions.compose.get()}",
        "org.jetbrains.kotlin:kotlin-metadata-jvm:${libs.versions.kotlinMetadata.get()}",
    )
}
