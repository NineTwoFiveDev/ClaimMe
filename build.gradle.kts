import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import java.util.zip.ZipFile
import xyz.jpenilla.runpaper.task.RunServer

plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

/** Minecraft version the API is compiled against; the JAR runs on this version and newer 1.21.x builds. */
val minecraftVersion = "1.21.4"

/**
 * Maximum heap for the runServer / runFolia dev servers. Override with `-PdevServerMemory=2G`
 * or by adding `devServerMemory=2G` to ~/.gradle/gradle.properties.
 */
val devServerMemory = providers.gradleProperty("devServerMemory").getOrElse("1G")
val devServerJvmArgs = listOf("-Xms256M", "-Xmx$devServerMemory")

/**
 * Which edition `runServer` and `runFolia` start: `premium` (default) or `lite`, e.g. `-Pedition=lite`.
 * `runLiteServer` always starts Lite.
 */
val devEdition = providers.gradleProperty("edition").getOrElse("premium").lowercase()
require(devEdition == "lite" || devEdition == "premium") { "-Pedition must be lite or premium, not $devEdition" }

/** Root package that every shaded dependency is relocated under, so we never clash with other plugins. */
val relocationBase = "dev.ninetwofive.claimme.libs"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    withSourcesJar()
}

// ---------------------------------------------------------------------------------------------------------
// Editions
//
// One codebase builds two jars:
//   src/main     everything in ClaimMe Lite (and shared with Premium)
//   src/premium  Premium-only code: chunk map, glowing walls, economy/upkeep, expiry, GriefPrevention import
//
// The Lite jar is built from src/main alone, so Premium classes are not in it and cannot be switched on.
// src/main/resources holds templates for both editions: lines between `# >>> premium` and `# <<< premium`
// are kept only in Premium, lines between `# >>> lite` and `# <<< lite` only in Lite.
// ---------------------------------------------------------------------------------------------------------

val mainSource: SourceSet = sourceSets.main.get()
val testSource: SourceSet = sourceSets.test.get()

// The templates are not used as-is; each edition gets its own processed copy below.
mainSource.resources.setSrcDirs(emptyList<File>())

val premiumSource: SourceSet = sourceSets.create("premium") {
    compileClasspath += mainSource.output
    runtimeClasspath += mainSource.output
}
val premiumTestSource: SourceSet = sourceSets.create("premiumTest") {
    compileClasspath += mainSource.output + premiumSource.output + testSource.output
    runtimeClasspath += mainSource.output + premiumSource.output + testSource.output
}

configurations {
    named("premiumImplementation") { extendsFrom(implementation.get()) }
    named("premiumCompileOnly") { extendsFrom(compileOnly.get()) }
    named("premiumRuntimeOnly") { extendsFrom(runtimeOnly.get()) }
    named("premiumTestImplementation") { extendsFrom(testImplementation.get(), getByName("premiumImplementation")) }
    named("premiumTestCompileOnly") { extendsFrom(getByName("premiumCompileOnly")) }
    named("premiumTestRuntimeOnly") { extendsFrom(testRuntimeOnly.get()) }
}

dependencies {
    // Provided by the server at runtime.
    compileOnly("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    compileOnly("org.jetbrains:annotations:26.0.2")

    // Soft dependencies, present only if the server owner installs them.
    compileOnly("me.clip:placeholderapi:2.11.6")
    "premiumCompileOnly"("com.github.MilkBowl:VaultAPI:1.7.1") {
        exclude(group = "org.bukkit", module = "bukkit")
    }

    // Shaded and relocated into the plugin JAR.
    implementation("dev.dejvokep:boosted-yaml:1.3.7")
    implementation("com.zaxxer:HikariCP:6.3.0") {
        // Paper already ships SLF4J; bundling a second copy breaks logging bindings.
        exclude(group = "org.slf4j")
    }
    testImplementation("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // Real JDBC drivers for the repository tests (the server provides them at runtime).
    testRuntimeOnly("org.xerial:sqlite-jdbc:3.47.1.0")
    testRuntimeOnly("com.mysql:mysql-connector-j:9.1.0")

    // The SQLite and MySQL JDBC drivers are bundled by Paper/Folia, so they are not shaded.
}

/** Copies the resource templates for one edition, keeping only that edition's marked blocks. */
abstract class EditionResources : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val templates: DirectoryProperty

    @get:Input
    abstract val edition: Property<String>

    @get:Input
    abstract val version: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun process() {
        val target = outputDir.get().asFile
        target.deleteRecursively()
        val source = templates.get().asFile
        val keep = edition.get()
        source.walkTopDown().filter { it.isFile }.forEach { file ->
            val relative = file.relativeTo(source).invariantSeparatorsPath
            val out = target.resolve(relative)
            out.parentFile.mkdirs()
            if (!file.name.endsWith(".yml")) {
                file.copyTo(out, overwrite = true)
                return@forEach
            }
            val kept = StringBuilder()
            var open: String? = null
            file.readLines(Charsets.UTF_8).forEachIndexed { index, line ->
                val marker = line.trim()
                when {
                    marker.startsWith("# >>> ") -> {
                        check(open == null) { "$relative:${index + 1}: block opened inside '$open'" }
                        open = marker.removePrefix("# >>> ").trim()
                        check(open == "lite" || open == "premium") { "$relative:${index + 1}: unknown edition '$open'" }
                    }
                    marker.startsWith("# <<< ") -> {
                        val closing = marker.removePrefix("# <<< ").trim()
                        check(open == closing) { "$relative:${index + 1}: closes '$closing' but '$open' is open" }
                        open = null
                    }
                    open == null || open == keep -> kept.append(line).append('\n')
                }
            }
            check(open == null) { "$relative: block '$open' is never closed" }
            var text = kept.toString()
            if (relative == "plugin.yml") {
                text = text.replace("\${version}", version.get())
            }
            out.writeText(text, Charsets.UTF_8)
        }
    }
}

val liteResources = tasks.register<EditionResources>("liteResources") {
    templates.set(layout.projectDirectory.dir("src/main/resources"))
    edition.set("lite")
    version.set(project.version.toString())
    outputDir.set(layout.buildDirectory.dir("editions/lite/resources"))
}
val premiumResources = tasks.register<EditionResources>("premiumResources") {
    templates.set(layout.projectDirectory.dir("src/main/resources"))
    edition.set("premium")
    version.set(project.version.toString())
    outputDir.set(layout.buildDirectory.dir("editions/premium/resources"))
}

/** Shading rules shared by both edition jars. */
fun ShadowJar.claimMeShading(runtime: Configuration, classes: FileCollection) {
    configurations.set(listOf(runtime))
    sourceSetsClassesDirs.setFrom(classes)
    relocate("dev.dejvokep.boostedyaml", "$relocationBase.boostedyaml")
    relocate("com.zaxxer.hikari", "$relocationBase.hikari")
    mergeServiceFiles()
    filesMatching("META-INF/services/**") {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }
    minimize {
        // HikariCP loads pool/metrics classes reflectively; keep it whole.
        exclude(dependency("com.zaxxer:HikariCP:.*"))
    }
    // BoostedYAML bundles JetBrains annotations; Paper already provides them.
    exclude("org/jetbrains/annotations/**")
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/maven/**")
    destinationDirectory.set(layout.buildDirectory.dir("libs"))
}

val liteJar = tasks.register<ShadowJar>("liteJar") {
    group = "build"
    description = "Builds ClaimMe Lite: src/main only."
    archiveFileName.set("ClaimMe-Lite-${project.version}.jar")
    from(mainSource.output)
    from(liteResources)
    claimMeShading(project.configurations.runtimeClasspath.get(), mainSource.output.classesDirs)
}

val premiumJar = tasks.register<ShadowJar>("premiumJar") {
    group = "build"
    description = "Builds ClaimMe Premium: src/main plus src/premium."
    archiveFileName.set("ClaimMe-Premium-${project.version}.jar")
    from(mainSource.output)
    from(premiumSource.output)
    from(premiumResources)
    claimMeShading(project.configurations.getByName("premiumRuntimeClasspath"),
        mainSource.output.classesDirs + premiumSource.output.classesDirs)
}

/** Fails the build if a Premium class or setting ever ends up in the Lite jar. */
val verifyLiteJar = tasks.register("verifyLiteJar") {
    group = "verification"
    description = "Checks that the Lite jar contains no Premium code."
    val jar = liteJar.flatMap { it.archiveFile }
    val premiumClasses = premiumSource.output.classesDirs
    inputs.file(jar)
    inputs.files(premiumClasses)
    doLast {
        val premiumEntries = premiumClasses.asFileTree.files.flatMap { file ->
            premiumClasses.files.mapNotNull { root ->
                if (file.startsWith(root)) file.relativeTo(root).invariantSeparatorsPath else null
            }
        }.toSet()
        val leaked = mutableListOf<String>()
        ZipFile(jar.get().asFile).use { zip ->
            for (entry in zip.entries()) {
                if (entry.name in premiumEntries || entry.name.startsWith("META-INF/services/dev.ninetwofive.claimme")) {
                    leaked += entry.name
                }
            }
            val config = zip.getInputStream(zip.getEntry("config.yml")).reader().readText()
            for (key in listOf("\neconomy:", "\nexpiration:", "border-mode:", "chunk-map:")) {
                if (key in config) leaked += "config.yml: ${key.trim()}"
            }
        }
        check(leaked.isEmpty()) { "Premium content in the Lite jar: $leaked" }
    }
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = Charsets.UTF_8.name()
        options.release.set(21)
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing", "-Xlint:-serial", "-parameters"))
    }

    // Core tests run against Lite: src/main classes and Lite resources only.
    test {
        useJUnitPlatform()
        classpath = testSource.output + mainSource.output + files(liteResources) +
            configurations.testRuntimeClasspath.get()
        systemProperty("claimme.edition", "lite")
        systemProperty("claimme.sources", "src/main/java")
        // MySQL/MariaDB tests run only when CLAIMME_TEST_MYSQL=host:port:database:user:password is set.
        environment("CLAIMME_TEST_MYSQL", System.getenv("CLAIMME_TEST_MYSQL") ?: "")
    }

    // The same core tests again, plus the Premium tests, against the Premium classes and resources.
    val premiumTest = register<Test>("premiumTest") {
        group = "verification"
        description = "Runs every test against ClaimMe Premium."
        useJUnitPlatform()
        testClassesDirs = premiumTestSource.output.classesDirs + testSource.output.classesDirs
        classpath = premiumTestSource.output + testSource.output + premiumSource.output + mainSource.output +
            files(premiumResources) + configurations.getByName("premiumTestRuntimeClasspath")
        systemProperty("claimme.edition", "premium")
        systemProperty("claimme.sources", "src/main/java${File.pathSeparator}src/premium/java")
        environment("CLAIMME_TEST_MYSQL", System.getenv("CLAIMME_TEST_MYSQL") ?: "")
        shouldRunAfter(test)
    }

    check {
        dependsOn(premiumTest, verifyLiteJar)
    }

    withType<Javadoc>().configureEach {
        options.encoding = Charsets.UTF_8.name()
        (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:none", "-quiet")
    }

    named<Jar>("sourcesJar") {
        from(premiumSource.allJava)
        from(layout.projectDirectory.dir("src/main/resources"))
    }

    // The default shadow jar would only hold src/main without resources; the edition jars replace it.
    named<ShadowJar>("shadowJar") {
        enabled = false
    }

    jar {
        // The thin jar is never deployed; mark it so it is not confused with the edition jars.
        archiveClassifier.set("thin")
    }

    assemble {
        dependsOn(liteJar, premiumJar)
    }
}

// Dev servers: the jar is chosen explicitly, so run-paper must not pick one itself.
runPaper {
    disablePluginJarDetection()
}

val devJar = if (devEdition == "lite") liteJar else premiumJar

tasks.runServer {
    minecraftVersion(minecraftVersion)
    pluginJars(devJar.flatMap { it.archiveFile })
    jvmArgs(devServerJvmArgs)
}

// `./gradlew runLiteServer` boots Paper with ClaimMe Lite, in the same run/ folder, so a world claimed with
// one edition can be opened with the other.
tasks.register<RunServer>("runLiteServer") {
    group = "run paper"
    description = "Runs a Paper dev server with ClaimMe Lite."
    minecraftVersion(minecraftVersion)
    pluginJars(liteJar.flatMap { it.archiveFile })
    runDirectory(file("run"))
    jvmArgs(devServerJvmArgs)
}

// `./gradlew runFolia` boots a Folia dev server with the plugin installed, to test region-threading.
runPaper.folia.registerTask {
    minecraftVersion(minecraftVersion)
    pluginJars(devJar.flatMap { it.archiveFile })
    jvmArgs(devServerJvmArgs)
}
