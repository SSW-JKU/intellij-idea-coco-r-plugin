// Coco/R is a Maven project and not published, so compile the sources of the git submodule.
// This is a separate project, because the IntelliJ Platform plugin adds the plugin.xml to all source sets of its project.
plugins {
    `java-library`
}

val cocoDir = rootProject.layout.projectDirectory.dir("CocoR-Java")

sourceSets {
    main {
        java.setSrcDirs(listOf(cocoDir.dir("src/main/java")))
        resources.setSrcDirs(listOf(cocoDir.dir("src/main/resources")))
    }
}

tasks {
    // Only if the sources are missing, to keep any other version of Coco/R that is checked out
    val initSubmodule by registering(Exec::class) {
        val pom = cocoDir.file("pom.xml").asFile
        onlyIf("the sources of Coco/R are missing") { !pom.exists() }
        workingDir = rootDir
        commandLine("git", "submodule", "update", "--init", cocoDir.asFile.name)
    }

    processResources {
        dependsOn(initSubmodule)
    }

    // the version required by the pom.xml of Coco/R
    compileJava {
        dependsOn(initSubmodule)
        options.release = 21
        options.encoding = "UTF-8"
    }

    jar {
        dependsOn(initSubmodule)
        from(cocoDir) {
            include("license.txt", "GPL_V2")
            into("META-INF")
        }
    }
}
