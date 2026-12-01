import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import java.util.zip.ZipFile
import xyz.jpenilla.runpaper.task.RunServer

plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

/**
 * Oldest Minecraft version ClaimMe supports. The API is compiled against it, so the jar runs on this version and
 * every newer one, including the 26.x releases (see `checkLatestApi`).
 */
val minecraftVersion = "1.21.4"

/**
 * Newest Paper API that `./gradlew checkLatestApi` checks the jars against. Paper 26.x needs Java 25, which
 * Gradle downloads for that task only; the plugin itself stays Java 21 bytecode so it still loads on 1.21.4.
 */
val latestPaperApi = "26.3.build.264-stable"
val latestApiJava = 25

/**
 * Maximum heap for the runServer / runFolia dev servers. Override with `-PdevServerMemory=2G`
 * or by adding `devServerMemory=2G` to ~/.gradle/gradle.properties.
 */
val devServerMemory = providers.gradleProperty("devServerMemory").getOrElse("1G")
val devServerJvmArgs = listOf("-Xms256M", "-Xmx$devServerMemory")

/**
 * Minecraft version the dev servers start, e.g. `-PdevServerVersion=26.3`. Defaults to [minecraftVersion].
 * Other versions get their own folder (run-26.3/ and so on), because a world opened on a newer version can no
 * longer be opened on an older one.
 */
val devServerVersion = providers.gradleProperty("devServerVersion").getOrElse(minecraftVersion)
val devServerDir = if (devServerVersion == minecraftVersion) "run" else "run-$devServerVersion"
/** Minecraft 26.x servers need Java 25; 1.21.x runs on Java 21. */
val devServerJava = if ((devServerVersion.substringBefore('.').toIntOrNull() ?: 1) >= 26) latestApiJava else 21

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

/**
 * NineTwoFiveBanking's public API, copied from NineTwoFiveBanking 1.0.0 into src/bankingApi. Premium compiles
 * against it for prices and upkeep; the installed NineTwoFiveBanking jar provides the classes at runtime, so
 * it is never shaded.
 */
val bankingApiSource: SourceSet = sourceSets.create("bankingApi")

/**
 * NineTwoFivePermissions' public API, copied from NineTwoFivePermissions 1.0.0 (api module, commit f540502) into
 * src/permissionsApi. Both editions compile against it so claim limits can come from its meta; the installed
 * NineTwoFivePermissions jar provides the classes at runtime, so it is never shaded.
 */
val permissionsApiSource: SourceSet = sourceSets.create("permissionsApi")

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

/** Compile classpath of both editions, with the newest Paper API in place of the 1.21.4 one. */
val latestApiClasspath: Configuration = configurations.create("latestApiClasspath") {
    isCanBeConsumed = false
    isCanBeResolved = true
    extendsFrom(configurations["premiumCompileOnly"], configurations["premiumImplementation"])
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, latestApiJava)
    }
}

dependencies {
    // Provided by the server at runtime.
    compileOnly("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    compileOnly("org.jetbrains:annotations:26.0.2")

    // Soft dependencies, present only if the server owner installs them.
    compileOnly("me.clip:placeholderapi:2.11.6")
    "premiumCompileOnly"(bankingApiSource.output)
    "premiumTestImplementation"(bankingApiSource.output)
    "bankingApiCompileOnly"("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    "bankingApiCompileOnly"("org.jetbrains:annotations:26.0.2")
    compileOnly(permissionsApiSource.output)
    testImplementation(permissionsApiSource.output)
    "permissionsApiCompileOnly"("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    "permissionsApiCompileOnly"("org.jetbrains:annotations:26.0.2")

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

    // Only for `checkLatestApi`: the newest Paper API, which wins over the 1.21.4 one in that classpath.
    latestApiClasspath("io.papermc.paper:paper-api:$latestPaperApi")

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

// ---------------------------------------------------------------------------------------------------------
// Newest Minecraft versions
//
// `./gradlew checkLatestApi` proves the jars built against 1.21.4 also work on the newest Paper/Folia:
//   compileLatestApi   compiles all sources against the newest Paper API (finds removed or changed API)
//   linkLatestApi      resolves every server call in the built jars against it, the way the JVM does on load
// ---------------------------------------------------------------------------------------------------------

val latestJdk = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(latestApiJava)) }

val compileLatestApi = tasks.register<JavaCompile>("compileLatestApi") {
    group = "verification"
    description = "Compiles ClaimMe against the newest Paper API ($latestPaperApi)."
    javaCompiler.set(javaToolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(latestApiJava)) })
    source(mainSource.java, premiumSource.java)
    classpath = latestApiClasspath
    destinationDirectory.set(layout.buildDirectory.dir("latest-api/classes"))
    options.encoding = Charsets.UTF_8.name()
    // The newest API is Java 25 bytecode, which javac reads only when targeting 25. The real jars stay on 21.
    options.release.set(latestApiJava)
    options.compilerArgs.addAll(listOf("-Xlint:deprecation", "-Xlint:removal", "-Xlint:-classfile"))
}

val linkLatestApi = tasks.register<Exec>("linkLatestApi") {
    group = "verification"
    description = "Checks that the built Lite and Premium jars link against the newest Paper API."
    val jars = files(liteJar.flatMap { it.archiveFile }, premiumJar.flatMap { it.archiveFile })
    val tool = layout.projectDirectory.file("gradle/tools/ApiLinkCheck.java")
    inputs.files(jars, latestApiClasspath, tool)
    val marker = layout.buildDirectory.file("latest-api/link-check.ok")
    outputs.file(marker)
    val apiPath = latestApiClasspath.elements.map { set -> set.joinToString(File.pathSeparator) { it.asFile.absolutePath } }
    val java = latestJdk.map { it.executablePath.asFile.absolutePath }
    doFirst {
        executable = java.get()
        args(tool.asFile.absolutePath, apiPath.get())
        args(jars.files.map { it.absolutePath })
    }
    doLast { marker.get().asFile.writeText("ok\n") }
}

tasks.register("checkLatestApi") {
    group = "verification"
    description = "Checks that ClaimMe builds and links against the newest Paper API ($latestPaperApi)."
    dependsOn(compileLatestApi, linkLatestApi)
}

// Dev servers: the jar is chosen explicitly, so run-paper must not pick one itself.
runPaper {
    disablePluginJarDetection()
}

val devJar = if (devEdition == "lite") liteJar else premiumJar

val devServerLauncher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(devServerJava)) }

tasks.runServer {
    minecraftVersion(devServerVersion)
    pluginJars(devJar.flatMap { it.archiveFile })
    runDirectory(file(devServerDir))
    javaLauncher.set(devServerLauncher)
    jvmArgs(devServerJvmArgs)
}

// `./gradlew runLiteServer` boots Paper with ClaimMe Lite, in the same run/ folder, so a world claimed with
// one edition can be opened with the other.
tasks.register<RunServer>("runLiteServer") {
    group = "run paper"
    description = "Runs a Paper dev server with ClaimMe Lite."
    minecraftVersion(devServerVersion)
    pluginJars(liteJar.flatMap { it.archiveFile })
    runDirectory(file(devServerDir))
    javaLauncher.set(devServerLauncher)
    jvmArgs(devServerJvmArgs)
}

// `./gradlew runFolia` boots a Folia dev server with the plugin installed, to test region-threading.
runPaper.folia.registerTask {
    minecraftVersion(devServerVersion)
    pluginJars(devJar.flatMap { it.archiveFile })
    runDirectory(file(devServerDir))
    javaLauncher.set(devServerLauncher)
    jvmArgs(devServerJvmArgs)
}
