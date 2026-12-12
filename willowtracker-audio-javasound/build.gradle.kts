plugins {
    `java-library`
}

dependencies {
    api(project(":willowtracker-core"))
}

if (System.getProperty("os.name").startsWith("Mac")) {
    val nativeLibrary = layout.buildDirectory.file("generated/native/libwillow_audio_qos.dylib")
    val compileMacAudioQos = tasks.register<Exec>("compileMacAudioQos") {
        val source = layout.projectDirectory.file("src/main/native/willow_audio_qos.c")
        inputs.file(source)
        outputs.file(nativeLibrary)
        doFirst { nativeLibrary.get().asFile.parentFile.mkdirs() }
        val javaHome = System.getProperty("java.home")
        commandLine(
            "clang", "-dynamiclib", "-I$javaHome/include", "-I$javaHome/include/darwin",
            "-o", nativeLibrary.get().asFile.absolutePath, source.asFile.absolutePath
        )
    }
    tasks.processResources {
        dependsOn(compileMacAudioQos)
        from(nativeLibrary) { into("native") }
    }
}
