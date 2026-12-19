plugins {
    java
    application
}

group = "self.twilight"
version = providers.gradleProperty("version").getOrElse("0.0.1")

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
            include("self/twilight/launcher/**")
        }
        if (includeDependencies) {
            from({
                configurations.runtimeClasspath.get().filter { it.name.endsWith(".jar") }.map { zipTree(it) }
            })
        }
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "module-info.class")
    }
}

registerFatJar("gameJar", "NotMineCraft", "self.twilight.game.Main", true)
registerFatJar("launcherJar", "NotMineCraftLauncher", "self.twilight.launcher.LauncherMain", false)
