plugins {
    `java-library`
}

dependencies {
    api(project(":willowtracker-core"))
    api(project(":willowtracker-codec"))
    implementation(project(":willowtracker-audio-javasound"))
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
    description = "Run 128-voice performance and steady-state zero-allocation benchmarks."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.benchmarks.EngineBenchmarkMain")
}

tasks.register<JavaExec>("runCrhExample") {
    group = "demo"
    description = "Run CRH Book-of-Truth 5-bus interactive mixing host example."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.adapter.CrhBookOfTruthExample")
}

tasks.register<JavaExec>("runHeadlessHostDemo") {
    group = "demo"
    description = "Run standalone headless host demo loading an original self-contained WTK."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.tools.CrhHeadlessHostDemo")
}

tasks.register<JavaExec>("runVeridisQuoFaithful") {
    group = "demo"
    description = "Local migration/reference tool: render legacy Veridis Quo arrangement to WAV + 5 stems."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.examples.VeridisQuoFaithfulDemoMain")
    args(layout.buildDirectory.dir("demos/veridis_quo_faithful").get().asFile.absolutePath, "true")
}

tasks.register<JavaExec>("runV6Export") {
    group = "demo"
    description = "Local migration/reference tool: export Float32 Full Mix, pre-limiter stems, and isolated presets."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("willow.music.tracker.examples.V6AudioExportMain")
    args(
        providers.gradleProperty("v6Output").getOrElse(layout.buildDirectory.dir("demos/v6").get().asFile.absolutePath),
        "345.1866666667", "true", "true"
    )
}
