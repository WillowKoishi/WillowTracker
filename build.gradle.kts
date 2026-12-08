plugins {
    `java-library`
}

group = "willow.music.tracker"
version = "0.1.0-SNAPSHOT"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
    withSourcesJar()
}

repositories {
    mavenCentral()
}

dependencies {
    // Core engine has ZERO third-party runtime dependencies.
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:1.10.2")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-serial"))
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        showStandardStreams = false
    }
}

tasks.jar {
    manifest {
        attributes(
            "Main-Class" to "willow.music.tracker.editor.WillowTrackerEditorMain",
            "Implementation-Title" to "WillowTracker Engine",
            "Implementation-Version" to project.version,
            "Implementation-Vendor" to "WillowKoishi (https://github.com/WillowKoishi/)"
        )
    }
}

if (System.getProperty("os.name").startsWith("Mac")) {
    val nativeLibrary = layout.buildDirectory.file("generated/native/libwillow_audio_qos.dylib")
    val compileMacAudioQos = tasks.register<Exec>("compileMacAudioQos") {
        val source = layout.projectDirectory.file("src/main/native/willow_audio_qos.c")
        inputs.file(source)
        outputs.file(nativeLibrary)
        doFirst { nativeLibrary.get().asFile.parentFile.mkdirs() }
        val javaHome = System.getProperty("java.home")
        commandLine("clang", "-dynamiclib", "-I$javaHome/include", "-I$javaHome/include/darwin",
                "-o", nativeLibrary.get().asFile.absolutePath, source.asFile.absolutePath)
    }
    tasks.processResources {
        dependsOn(compileMacAudioQos)
        from(nativeLibrary) { into("native") }
    }
}

tasks.register<JavaExec>("runM1Demo") {
    group = "demo"
    description = "Render the M1 original multi-track polyphonic demo song to WAV."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.examples.M1OriginalDemoMain")
    args(layout.buildDirectory.file("demos/m1_original_demo.wav").get().asFile.absolutePath)
}

tasks.register<JavaExec>("runM2Demo") {
    group = "demo"
    description = "Render M2 FM Flute and FM Pipes isolated dry patch WAV demos."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.examples.M2FmDemoMain")
    args(layout.buildDirectory.dir("demos").get().asFile.absolutePath)
}

tasks.register<JavaExec>("runM3Demo") {
    group = "demo"
    description = "Render M3 Analog Bass, Resonant Arp, Phaser Pad (dry), and Sampler WAV demos."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.examples.M3SubtractiveSamplerDemoMain")
    args(layout.buildDirectory.dir("demos").get().asFile.absolutePath)
}

tasks.register<JavaExec>("runM5Demo") {
    group = "demo"
    description = "Render M5 5-bus Full Mix and all 5 isolated Bus Stem WAV demos."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.examples.M5FullMixAndStemsDemoMain")
    args(layout.buildDirectory.dir("demos").get().asFile.absolutePath)
}

tasks.register<JavaExec>("runBenchmarks") {
    group = "verification"
    description = "Run M7 128-voice performance and steady-state zero-allocation benchmarks."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.benchmarks.EngineBenchmarkMain")
}

tasks.register<JavaExec>("runCrhExample") {
    group = "demo"
    description = "Run M7 CRH Book-of-Truth 5-bus interactive mixing host example."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.adapter.CrhBookOfTruthExample")
}

tasks.register<JavaExec>("runEditor") {
    group = "application"
    description = "Launch WillowTracker 1990s Classic Chinese Desktop Tracker (FastTracker II / Impulse Tracker style)."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.editor.WillowTrackerEditorMain")
}

tasks.register<JavaExec>("runVeridisQuoFaithful") {
    group = "demo"
    description = "Render the full 152-bar faithful Veridis Quo procedural arrangement to WAV + 5 stems."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.examples.VeridisQuoFaithfulDemoMain")
    args(layout.buildDirectory.dir("demos/veridis_quo_faithful").get().asFile.absolutePath, "true")
}

tasks.register<JavaExec>("runV6Export") {
    group = "demo"
    description = "Export V6 Float32 Full Mix, pre-limiter stems, dry comparison, and isolated presets."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.examples.V6AudioExportMain")
    args(providers.gradleProperty("v6Output").getOrElse(layout.buildDirectory.dir("demos/v6").get().asFile.absolutePath),
        "345.1866666667", "true", "true")
}
