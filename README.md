# ClaimMe

Zero-command land claiming for Paper, Purpur and Folia 1.21.4+. One JAR runs on all three.

## Building

```
./gradlew build
```

The plugin JAR is `build/libs/ClaimMe-<version>.jar`. Gradle itself can run on Java 21 or newer. If JDK 21 is not installed, Gradle downloads one automatically to compile the plugin.
`./gradlew runServer` and `./gradlew runFolia` start local Paper and Folia test servers with the plugin installed
They use a 1 GB heap by default; pass `-PdevServerMemory=2G` for more.
(starting them means you accept the Minecraft EULA).

## Project layout

Phase 1 files exist now. The rest show where later phases will go.

```
ClaimMe/
├── build.gradle.kts                 Shadow + run-paper, relocated BoostedYAML and HikariCP
├── settings.gradle.kts              Repositories (Paper, CodeMC, ExtendedClip, JitPack)
├── gradle.properties                group / version
├── gradlew, gradlew.bat, gradle/    Gradle 9.9.1 wrapper
└── src/main/
    ├── resources/
    │   ├── plugin.yml               folia-supported: true, softdepends, permissions
    │   ├── config.yml               Self-updating (config-version), comments preserved
    │   └── messages.yml             MiniMessage strings
    └── java/dev/ninetwofive/claimme/
        ├── ClaimMePlugin.java       Entry point and service wiring
        ├── util/
        │   └── ServerPlatform.java  Paper vs Folia detection
        ├── scheduler/               Phase 1: the only place tasks are scheduled
        │   ├── TaskScheduler.java   Global / region / entity / async API
        │   ├── TaskHandle.java
        │   ├── AbstractTaskScheduler.java
        │   ├── TrackedTask.java
        │   ├── FoliaTaskScheduler.java
        │   └── PaperTaskScheduler.java
        ├── config/                  Phase 1: BoostedYAML
        │   ├── ConfigManager.java   Atomic settings + messages snapshot, async-safe reload
        │   ├── YamlConfigFile.java
        │   ├── PluginSettings.java  Immutable, validated view of config.yml
        │   ├── SettingsReader.java
        │   ├── MessageService.java  MiniMessage rendering with <prefix>
        │   └── ConfigException.java
        ├── command/
        │   └── ClaimAdminCommand.java  /claimadmin reload|version
        ├── model/                   Phase 2: Claim, ClaimChunk, ClaimRole, ClaimFlag
        ├── cache/                   Phase 2: ClaimCache (O(1) packed-long chunk index)
        ├── storage/                 Phase 3: ClaimRepository, SQLite/MySQL, migrations
        ├── listener/                Phase 4: ProtectionListener, entry/exit notifications
        ├── gui/                     Phase 5: ChunkMapMenu, ClaimSettingsMenu, TrustManagerMenu
        ├── visual/                  Phase 6: BorderVisualizer (PacketEvents / Display fallback)
        ├── economy/                 Phase 7: Vault upkeep, expiration task
        └── migration/               Phase 7: GriefPrevention importer
```
