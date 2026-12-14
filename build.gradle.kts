/**
 * Configure le projet, les dépendances JavaFX et l'accès natif à l'exécution.
 * @author AI
 */
plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
    id("org.beryx.runtime") version "2.0.1"
}

group = "ca.gestioncorrection"
version = "0.0.3"

repositories {
    mavenCentral()
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

javafx {
    version = "21.0.6"
    modules = listOf("javafx.controls", "javafx.fxml")
}

dependencies {
    implementation("io.github.willena:sqlite-jdbc:3.47.2.0")
    implementation("org.apache.poi:poi-ooxml:5.3.0")
    runtimeOnly("org.slf4j:slf4j-simple:2.0.16")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("ca.gestioncorrection.Main")
    /** Autorise les bibliothèques natives JavaFX et SQLite au lancement de l'application. */
    applicationDefaultJvmArgs = listOf("--enable-native-access=javafx.graphics,ALL-UNNAMED")
}

val runtimeDependencyFiles = configurations.runtimeClasspath
val jarOutputDirectory = layout.buildDirectory.dir("libs/${project.name}-${project.version}")
val copyRuntimeDependencies = tasks.register<Sync>("copyRuntimeDependencies") {
    from(runtimeDependencyFiles)
    into(jarOutputDirectory.map { it.dir("lib") })
}
val copyEnvTemplate = tasks.register<Copy>("copyEnvTemplate") {
    from(layout.projectDirectory.file(".env.example"))
    into(jarOutputDirectory)
    rename { ".env" }
    onlyIf { !jarOutputDirectory.get().file(".env").asFile.exists() }
}

tasks.jar {
    dependsOn(copyRuntimeDependencies, copyEnvTemplate)
    destinationDirectory.set(jarOutputDirectory)
    manifest {
        attributes["Main-Class"] = application.mainClass.get()
        attributes["Class-Path"] = runtimeDependencyFiles.get().files
            .joinToString(" ") { "lib/${it.name}" }
    }
}

/** Les tests chargent JavaFX et SQLite sur le classpath, dans le module non nommé. */
tasks.withType<Test>().configureEach {
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

/** Les scripts générés utilisent le classpath plutôt que le module nommé JavaFX. */
tasks.named<CreateStartScripts>("startScripts") {
    defaultJvmOpts = listOf("--enable-native-access=ALL-UNNAMED")
}

/** Inclut les mentions d'auteur dans la documentation générée. */
tasks.named<Javadoc>("javadoc") {
    (options as StandardJavadocDocletOptions).isAuthor = true
}

tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("ui")
    }
}

tasks.register<Test>("uiTest") {
    description = "Tests JavaFX avec affichage graphique."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform {
        includeTags("ui")
    }
}

runtime {
    options.set(listOf("--strip-debug", "--compress", "zip-6", "--no-header-files", "--no-man-pages"))
    jpackage {
        installerType = "exe"
    }
}
