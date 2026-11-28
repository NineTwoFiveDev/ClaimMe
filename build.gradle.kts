import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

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

/** Root package that every shaded dependency is relocated under, so we never clash with other plugins. */
val relocationBase = "dev.ninetwofive.claimme.libs"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    withSourcesJar()
}

dependencies {
    // Provided by the server at runtime.
    compileOnly("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    compileOnly("org.jetbrains:annotations:26.0.2")

    // Soft dependencies, present only if the server owner installs them.
    compileOnly("com.github.retrooper:packetevents-spigot:2.14.0")
    compileOnly("me.clip:placeholderapi:2.11.6")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1") {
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

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = Charsets.UTF_8.name()
        options.release.set(21)
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing", "-Xlint:-serial", "-parameters"))
    }

    test {
        useJUnitPlatform()
        // MySQL/MariaDB tests run only when CLAIMME_TEST_MYSQL=host:port:database:user:password is set.
        environment("CLAIMME_TEST_MYSQL", System.getenv("CLAIMME_TEST_MYSQL") ?: "")
    }

    withType<Javadoc>().configureEach {
        options.encoding = Charsets.UTF_8.name()
        (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:none", "-quiet")
    }

    processResources {
        filteringCharset = Charsets.UTF_8.name()
        val props = mapOf("version" to project.version.toString())
        inputs.properties(props)
        filesMatching("plugin.yml") { expand(props) }
    }

    named<ShadowJar>("shadowJar") {
        archiveClassifier.set("")
        archiveFileName.set("ClaimMe-${project.version}.jar")
        relocate("dev.dejvokep.boostedyaml", "$relocationBase.boostedyaml")
        relocate("com.zaxxer.hikari", "$relocationBase.hikari")
        mergeServiceFiles()
        minimize {
            // HikariCP loads pool/metrics classes reflectively; keep it whole.
            exclude(dependency("com.zaxxer:HikariCP:.*"))
        }
        // BoostedYAML bundles JetBrains annotations; Paper already provides them.
        exclude("org/jetbrains/annotations/**")
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/maven/**")
    }

    jar {
        // The thin jar is never deployed; mark it so it is not confused with the shaded artifact.
        archiveClassifier.set("thin")
    }

    assemble {
        dependsOn(shadowJar)
    }

    runServer {
        minecraftVersion(minecraftVersion)
        jvmArgs(devServerJvmArgs)
    }
}

// `./gradlew runFolia` boots a Folia dev server with the plugin installed, to test region-threading.
runPaper.folia.registerTask {
    minecraftVersion(minecraftVersion)
    jvmArgs(devServerJvmArgs)
}
