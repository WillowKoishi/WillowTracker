import java.io.ByteArrayOutputStream

plugins {
    `java-library`
}

// Pure declarative data model: ZERO runtime dependencies, ZERO java.desktop, ZERO DSP/Codec/Editor.

val checkModuleBoundaries = tasks.register("checkModuleBoundaries") {
    group = "verification"
    description = "Verify willowtracker-model only depends on java.base and has no Core/Codec/Editor/Desktop imports."
    dependsOn(tasks.jar)
    doLast {
        val jarFile = tasks.jar.get().archiveFile.get().asFile
        val jdepsBin = File(System.getProperty("java.home"), if (System.getProperty("os.name").lowercase().contains("win")) "bin/jdeps.exe" else "bin/jdeps")
        val out = ByteArrayOutputStream()
        val proc = ProcessBuilder(jdepsBin.absolutePath, "--multi-release", "17", "-summary", jarFile.absolutePath)
            .redirectErrorStream(true)
            .start()
        proc.inputStream.copyTo(out)
        val code = proc.waitFor()
        val text = out.toString(Charsets.UTF_8)
        if (code != 0) throw GradleException("jdeps failed for willowtracker-model:\n$text")
        if (text.contains("java.desktop") || text.contains("javax.sound")) {
            throw GradleException("willowtracker-model must not depend on java.desktop or javax.sound:\n$text")
        }
        val forbidden = listOf("willow.music.tracker.editor", "willow.music.tracker.adapter", "willow.music.tracker.codec", "willow.music.tracker.presets", "willow.music.tracker.examples")
        val detail = ByteArrayOutputStream()
        val p2 = ProcessBuilder(jdepsBin.absolutePath, "--multi-release", "17", "-v", jarFile.absolutePath)
            .redirectErrorStream(true)
            .start()
        p2.inputStream.copyTo(detail)
        p2.waitFor()
        val vText = detail.toString(Charsets.UTF_8)
        for (pkg in forbidden) {
            if (vText.contains(pkg)) {
                throw GradleException("willowtracker-model contains forbidden dependency on $pkg")
            }
        }
    }
}

tasks.check {
    dependsOn(checkModuleBoundaries)
}
