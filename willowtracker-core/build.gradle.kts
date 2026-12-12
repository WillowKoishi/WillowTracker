import java.io.ByteArrayOutputStream
import java.util.jar.JarFile

plugins {
    `java-library`
}

dependencies {
    api(project(":willowtracker-model"))
}

tasks.jar {
    manifest {
        attributes(
            "Implementation-Title" to "WillowTracker Core Engine",
            "Implementation-Version" to project.version,
            "Implementation-Vendor" to "WillowKoishi (https://github.com/WillowKoishi/)"
        )
    }
}

val checkModuleBoundaries = tasks.register("checkModuleBoundaries") {
    group = "verification"
    description = "Verify willowtracker-core has zero java.desktop, editor, adapter, codec, presets, or native libraries."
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
        if (code != 0) throw GradleException("jdeps failed for willowtracker-core:\n$text")
        if (text.contains("java.desktop") || text.contains("javax.sound")) {
            throw GradleException("willowtracker-core must not depend on java.desktop or javax.sound:\n$text")
        }
        JarFile(jarFile).use { jf ->
            jf.entries().asSequence().forEach { entry ->
                val name = entry.name.lowercase()
                if (name.endsWith(".dylib") || name.endsWith(".dll") || name.endsWith(".so")
                    || name.contains("veridis") || name.startsWith("willow/music/tracker/editor/")
                    || name.startsWith("willow/music/tracker/adapter/") || name.startsWith("willow/music/tracker/codec/")
                    || name.startsWith("willow/music/tracker/presets/")
                ) {
                    throw GradleException("Forbidden entry in willowtracker-core JAR: ${entry.name}")
                }
            }
        }
    }
}

tasks.check {
    dependsOn(checkModuleBoundaries)
}
