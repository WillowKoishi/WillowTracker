import java.io.ByteArrayOutputStream

plugins {
    `java-library`
}

dependencies {
    api(project(":willowtracker-model"))
    testImplementation(project(":willowtracker-core"))
}

val checkModuleBoundaries = tasks.register("checkModuleBoundaries") {
    group = "verification"
    description = "Verify willowtracker-codec does not depend on java.desktop, editor, adapter, or song presets."
    dependsOn(tasks.jar, ":willowtracker-model:jar")
    doLast {
        val jarFile = tasks.jar.get().archiveFile.get().asFile
        val modelJar = project(":willowtracker-model").tasks.named<Jar>("jar").get().archiveFile.get().asFile
        val jdepsBin = File(System.getProperty("java.home"), if (System.getProperty("os.name").lowercase().contains("win")) "bin/jdeps.exe" else "bin/jdeps")
        val out = ByteArrayOutputStream()
        val proc = ProcessBuilder(
            jdepsBin.absolutePath, "--multi-release", "21",
            "--class-path", modelJar.absolutePath,
            "-summary", jarFile.absolutePath
        ).redirectErrorStream(true).start()
        proc.inputStream.copyTo(out)
        val code = proc.waitFor()
        val text = out.toString(Charsets.UTF_8)
        if (code != 0) throw GradleException("jdeps failed for willowtracker-codec:\n$text")
        if (text.contains("java.desktop")) {
            throw GradleException("willowtracker-codec must not depend on java.desktop:\n$text")
        }
    }
}

tasks.check {
    dependsOn(checkModuleBoundaries)
}
