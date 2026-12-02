plugins {
    kotlin("jvm")
    application
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":shared"))
    val lwjglVersion = "3.3.6"
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val natives = when {
        os.contains("win") && arch in listOf("amd64", "x86_64") -> "natives-windows"
        os.contains("win") && arch in listOf("aarch64", "arm64") -> "natives-windows-arm64"
        os.contains("linux") && arch in listOf("amd64", "x86_64") -> "natives-linux"
        os.contains("linux") && arch in listOf("aarch64", "arm64") -> "natives-linux-arm64"
        os.contains("mac") && arch in listOf("amd64", "x86_64") -> "natives-macos"
        os.contains("mac") && arch in listOf("aarch64", "arm64") -> "natives-macos-arm64"
        else -> error("Unsupported platform: $os / $arch")
    }
    implementation(platform("org.lwjgl:lwjgl-bom:$lwjglVersion"))
    listOf("lwjgl", "lwjgl-glfw", "lwjgl-opengl").forEach {
        implementation("org.lwjgl:$it")
        runtimeOnly("org.lwjgl:$it::$natives")
    }
    implementation("org.joml:joml:1.10.8")
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}

application {
    mainClass.set("game.client.ClientKt")
    if (System.getProperty("os.name").lowercase().contains("mac")) {
        applicationDefaultJvmArgs = listOf("-XstartOnFirstThread")
    }
}
