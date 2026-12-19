plugins {
    java
    application
    id("edu.sc.seis.launch4j") version "4.0.0"
}

group = "self.twilight"
version = providers.gradleProperty("version").getOrElse("0.0.3A")

repositories {
    mavenCentral()
}

val lwjglVersion = "3.3.6"
val jomlVersion = "1.10.8"

dependencies {
    implementation(platform("org.lwjgl:lwjgl-bom:$lwjglVersion"))
    implementation("org.lwjgl:lwjgl")
    implementation("org.lwjgl:lwjgl-glfw")
    implementation("org.lwjgl:lwjgl-opengl")
    implementation("org.joml:joml:$jomlVersion")

    runtimeOnly("org.lwjgl:lwjgl::natives-windows")
    runtimeOnly("org.lwjgl:lwjgl-glfw::natives-windows")
    runtimeOnly("org.lwjgl:lwjgl-opengl::natives-windows")
    runtimeOnly("org.lwjgl:lwjgl::natives-linux")
    runtimeOnly("org.lwjgl:lwjgl-glfw::natives-linux")
    runtimeOnly("org.lwjgl:lwjgl-opengl::natives-linux")
    runtimeOnly("org.lwjgl:lwjgl::natives-macos")
    runtimeOnly("org.lwjgl:lwjgl-glfw::natives-macos")
    runtimeOnly("org.lwjgl:lwjgl-opengl::natives-macos")
    runtimeOnly("org.lwjgl:lwjgl::natives-macos-arm64")
    runtimeOnly("org.lwjgl:lwjgl-glfw::natives-macos-arm64")
    runtimeOnly("org.lwjgl:lwjgl-opengl::natives-macos-arm64")

    testImplementation(platform("org.junit:junit-bom:6.0.0"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass = "self.twilight.game.Main"
}

tasks.test {
    useJUnitPlatform()
}

tasks.jar {
    manifest {
        attributes["Main-Class"] = "self.twilight.game.Main"
        attributes["Implementation-Version"] = project.version.toString()
    }
}

fun registerFatJar(name: String, baseName: String, mainClass: String, includeDependencies: Boolean) {
    tasks.register<Jar>(name) {
        dependsOn(tasks.classes)
        archiveBaseName = baseName
        archiveClassifier = ""
        archiveVersion = project.version.toString()
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
        manifest {
            attributes["Main-Class"] = mainClass
            attributes["Implementation-Version"] = project.version.toString()
        }
        from(sourceSets.main.get().output)
        if (!includeDependencies) {
            include("self/twilight/launcher/**", "icons/**")
        }
        if (includeDependencies) {
            from({
                configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) }
            })
        }
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "module-info.class")
    }
}

registerFatJar("gameJar", "NebulaRPG", "self.twilight.game.Main", true)
registerFatJar("launcherJar", "NebulaRPGLauncher", "self.twilight.launcher.LauncherMain", false)

// Windows file versions must be numeric (x.x.x.x). The alpha tag goes into the text version.
val exeFileVersion = run {
    val parts = Regex("\\d+").findAll(project.version.toString()).map { it.value.toIntOrNull() ?: 0 }
        .take(4).toMutableList()
    while (parts.size < 4) parts.add(0)
    parts.joinToString(".")
}

// Windows launcher: wraps the launcher jar in one .exe. It uses Java 25 from PATH or the registry.
launch4j {
    mainClassName = "self.twilight.launcher.LauncherMain"
    jarFiles.set(tasks.named("launcherJar").map { it.outputs.files })
    // The launcher jar is wrapped inside the exe, so no extra libraries are needed next to it.
    copyConfigurable.set(emptyList<Any>())
    outfile = "NebulaRPGLauncher-${project.version}.exe"
    icon = "${projectDir}/src/main/resources/icons/nebulapg.ico"
    headerType = "gui"
    internalName = "NebulaRPGLauncher"
    productName = "NebulaRPG Launcher"
    fileDescription = "NebulaRPG Launcher"
    companyName = "FlamingPhoenixOfficial"
    copyright = "Copyright (c) 2026 FlamingPhoenixOfficial"
    version = exeFileVersion
    textVersion = project.version.toString()
    requires64Bit = true
    jreMinVersion = "25"
    downloadUrl = "https://adoptium.net/"
}

// Optional local file. It is present only on machines that host the private server software.
if (file("server.gradle.kts").exists()) {
    apply(from = "server.gradle.kts")
}
