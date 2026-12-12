plugins {
    application
}

dependencies {
    implementation(project(":willowtracker-core"))
    implementation(project(":willowtracker-codec"))
    implementation(project(":willowtracker-audio-javasound"))
}

application {
    mainClass.set("willow.music.tracker.editor.WillowTrackerEditorMain")
}

tasks.jar {
    manifest {
        attributes(
            "Main-Class" to "willow.music.tracker.editor.WillowTrackerEditorMain",
            "Implementation-Title" to "WillowTracker Desktop Editor",
            "Implementation-Version" to project.version
        )
    }
}
