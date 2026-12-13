plugins {
    base
}

allprojects {
    group = "willow.music.tracker"
    version = "0.1.0-SNAPSHOT"

    repositories {
        mavenCentral()
    }
}

subprojects {
    plugins.withType<JavaPlugin> {
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
            withSourcesJar()
        }

        dependencies {
            add("testImplementation", "org.junit.jupiter:junit-jupiter:5.10.2")
            add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher:1.10.2")
        }

        tasks.withType<JavaCompile>().configureEach {
            options.encoding = "UTF-8"
            options.release.set(17)
            options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-serial"))
        }

        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            testLogging {
                events("passed", "skipped", "failed")
                showStandardStreams = false
            }
        }
    }
}

// Root compatibility aliases delegating to the dedicated submodules
tasks.register("runEditor") {
    group = "application"
    description = "Launch WillowTracker Desktop Editor (delegates to :willowtracker-editor:run)."
    dependsOn(":willowtracker-editor:run")
}

tasks.register("runM1Demo") {
    group = "demo"
    description = "Render the M1 original multi-track polyphonic demo song to WAV."
    dependsOn(":willowtracker-tools:runM1Demo")
}

tasks.register("runM5Demo") {
    group = "demo"
    description = "Render 5-bus Full Mix and isolated Bus Stem WAV demos."
    dependsOn(":willowtracker-tools:runM5Demo")
}

tasks.register("runBenchmarks") {
    group = "verification"
    description = "Run 128-voice performance and steady-state zero-allocation benchmarks."
    dependsOn(":willowtracker-tools:runBenchmarks")
}

tasks.register("runCrhExample") {
    group = "demo"
    description = "Run CRH Book-of-Truth 5-bus interactive headless host example."
    dependsOn(":willowtracker-tools:runCrhExample")
}

tasks.register("runHeadlessHostDemo") {
    group = "demo"
    description = "Run standalone headless host demo loading an original self-contained WTK."
    dependsOn(":willowtracker-tools:runHeadlessHostDemo")
}

tasks.register("verifyModuleBoundaries") {
    group = "verification"
    description = "Run jdeps and package boundary audits for model, core, and codec."
    dependsOn(
        ":willowtracker-model:checkModuleBoundaries",
        ":willowtracker-core:checkModuleBoundaries",
        ":willowtracker-codec:checkModuleBoundaries"
    )
}
