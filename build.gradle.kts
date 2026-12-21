import java.util.zip.ZipFile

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
version = "0.1.1"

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
    implementation("net.java.dev.jna:jna:5.17.0")
    implementation("io.github.willena:sqlite-jdbc:3.47.2.0")
    implementation("org.apache.poi:poi-ooxml:5.3.0")
    runtimeOnly("org.slf4j:slf4j-simple:2.0.16")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("ca.gestioncorrection.Launcher")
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

val hostOs = System.getProperty("os.name").lowercase()
val windowsInstallerResources = layout.buildDirectory.dir("installer-resources/windows")

/** Complète le modèle du JDK sans supprimer ses actions d'installation. */
val prepareWindowsInstallerResources = tasks.register("prepareWindowsInstallerResources") {
    outputs.dir(windowsInstallerResources)
    onlyIf { hostOs.startsWith("windows") }
    doLast {
        val jmod = file("${System.getProperty("java.home")}\\jmods\\jdk.jpackage.jmod")
        val template = ZipFile(jmod).use { zip ->
            val entry = zip.getEntry("classes/jdk/jpackage/internal/resources/main.wxs")
                ?: error("Le modèle WiX du JDK est introuvable.")
            zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
        val actionAnchor = "    <InstallExecuteSequence>"
        val sequenceAnchor = "    </InstallExecuteSequence>"
        check(template.contains(actionAnchor) && template.contains(sequenceAnchor)) {
            "Le modèle WiX du JDK ne correspond pas au modèle attendu."
        }
        val action = """
    <!-- Initialise la clé dans le coffre de l'utilisateur qui installe. -->
    <CustomAction Id="InitializeDatabaseKey" Directory="INSTALLDIR"
      ExeCommand="&quot;[INSTALLDIR]gestion-correction.exe&quot; --initialize-installed-key"
      Execute="deferred" Impersonate="yes" Return="check" />

""".trimStart()
        val sequence = """
      <Custom Action="InitializeDatabaseKey" After="InstallFiles">NOT REMOVE="ALL"</Custom>
""".trimStart()
        val output = windowsInstallerResources.get().file("main.wxs").asFile
        output.parentFile.mkdirs()
        output.writeText(template.replace(actionAnchor, action + actionAnchor)
            .replace(sequenceAnchor, sequence + sequenceAnchor), Charsets.UTF_8)
    }
}

tasks.named("jpackageImage") { dependsOn(prepareWindowsInstallerResources) }
tasks.named("jpackage") { dependsOn(prepareWindowsInstallerResources) }

runtime {
    options.set(listOf("--strip-debug", "--no-header-files", "--no-man-pages"))
    /** JavaFX utilise aussi ce module, qui n'est pas détecté sur le classpath. */
    modules.set(listOf("jdk.unsupported"))
    additive.set(true)
    jpackage {
        jvmArgs = listOf("--enable-native-access=ALL-UNNAMED", "-Dgestioncorrection.installed=true")
        when {
            hostOs.startsWith("windows") -> {
                installerType = "exe"
                resourceDir = windowsInstallerResources.get().asFile
                installerOptions = listOf("--win-per-user-install", "--win-menu", "--win-shortcut")
            }
            hostOs.startsWith("mac") -> {
                installerType = "pkg"
                resourceDir = file("src").resolve("installer").resolve("macos")
                installerOptions = listOf("--install-dir", "/Applications",
                    "--mac-package-identifier", "ca.gestioncorrection.app")
            }
            else -> {
                skipInstaller = true
            }
        }
    }
}
