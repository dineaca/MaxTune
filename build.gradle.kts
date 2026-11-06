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
        // No string targetExclude: Spotless resolves string patterns as a fileTree
        // over the project root, which snapshots every build/ dir and races KSP.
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
    // Filter on the name only, so tasks that never run are not realized.
    tasks.named { name ->
        name.startsWith("assemble") && (name.endsWith("Debug") || name.endsWith("Nightly"))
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
