plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.aboutlibraries.android) apply false
    alias(libs.plugins.spotless)
}

spotless {
    kotlin {
        // Root the targets at the actual source dirs. String patterns are resolved
        // against the project root, which makes Gradle snapshot the whole tree
        // (including app/build/generated/ksp) and race with KSP/Hilt output.
        target(
            fileTree("app/src/debug") { include("**/*.kt") },
            fileTree("app/src/nightly") { include("**/*.kt") },
            fileTree("app/src/leakcanary") { include("**/*.kt") },
        )
        targetExclude("**/build/**", "**/.gradle/**")
        lineEndings = com.diffplug.spotless.LineEnding.UNIX
        ktfmt("0.54").googleStyle()
    }
}

tasks.named<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}

if (tasks.findByName("prepareKotlinBuildScriptModel") == null) {
    tasks.register("prepareKotlinBuildScriptModel") {}
}

subprojects {
    if (tasks.findByName("prepareKotlinBuildScriptModel") == null) {
        tasks.register("prepareKotlinBuildScriptModel") {}
    }
}

subprojects {
    tasks.matching { task ->
        task.name.startsWith("assemble") &&
            (task.name.endsWith("Debug") || task.name.endsWith("Nightly"))
    }.configureEach {
        dependsOn(rootProject.tasks.named("spotlessApply"))
    }
}

subprojects {
    tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
        compilerOptions {
            if (project.findProperty("enableComposeCompilerReports") == "true") {
                arrayOf("reports", "metrics").forEach {
                    freeCompilerArgs.add("-P")
                    freeCompilerArgs.add(
                        "plugin:androidx.compose.compiler.plugins.kotlin:${it}Destination=${project.layout.buildDirectory}/compose_metrics",
                    )
                }
            }
        }
    }
}

// Force Gradle to fetch fresh SNAPSHOTs instead of turning off the build cache
subprojects {
    configurations.configureEach {
        resolutionStrategy {
            cacheChangingModulesFor(0, "seconds")
        }
    }
}
