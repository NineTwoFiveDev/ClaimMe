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

## Tests

```
./gradlew test
```

The MySQL tests are skipped unless `CLAIMME_TEST_MYSQL=host:port:database:user:password` points at a
MySQL or MariaDB database they may create and drop `cmtest_` tables in.

## Project layout

All seven phases are in place.

```
ClaimMe/
├── build.gradle.kts                 Shadow + run-paper, relocated BoostedYAML and HikariCP
├── settings.gradle.kts              Repositories (Paper, ExtendedClip, JitPack)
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
        │   ├── ClaimCommand.java       /claim opens the map, /claim borders toggles borders
        │   └── ClaimAdminCommand.java  /claimadmin reload|version
        ├── model/                   Phase 2: domain model, no Bukkit state
        │   ├── Claim.java           Thread-safe claim: chunks, members, flag bit mask, dirty tracking
        │   ├── ClaimChunk.java      World + chunk X/Z, packed-long key
        │   ├── ClaimRole.java       OWNER, TRUSTED, VISITOR
        │   ├── ClaimFlag.java       Per-claim toggles stored as bits
        │   └── ClaimPermission.java What a role may do, combined with visitor flags
        ├── cache/
        │   └── ClaimCache.java      Phase 2: O(1) ConcurrentHashMap chunk index per world
        ├── storage/                 Phase 3: async persistence
        │   ├── ClaimRepository.java       Non-blocking interface (CompletableFuture)
        │   ├── ClaimStorageService.java   Startup load, batched autosave, deletes, flush on shutdown
        │   ├── ClaimSnapshot.java         Immutable copy written by the DB thread
        │   ├── ClaimRepositories.java     Picks SQLite or MySQL from config
        │   └── sql/
        │       ├── AbstractSqlClaimRepository.java  HikariCP + JDBC, one ordered DB thread
        │       ├── SqliteClaimRepository.java       WAL, foreign keys, single connection
        │       ├── MySqlClaimRepository.java        MySQL 8 / MariaDB 10.5+
        │       ├── SqlDialect.java                  Upsert syntax, types, migration lock
        │       ├── SchemaMigrator.java, Migration.java, Migrations.java
        │       └── TableNames.java                  Validated table prefix
        ├── protection/              Phase 4: decision logic
        │   ├── ProtectionRules.java       Pure rules (roles, crossing, explosions, PvP), unit-tested
        │   ├── ProtectionService.java     Claim lookups, bypass, throttled denial messages, owner names
        │   ├── InteractionClassifier.java Block/entity/item -> permission needed
        │   └── Culprits.java              Finds the player behind arrows, TNT, potions
        ├── listener/                Phase 4: Bukkit events
        │   ├── ProtectionListeners.java   Registers the whole suite
        │   ├── BlockProtectionListener.java       Break, place, buckets, signs, fire, hanging, vehicles
        │   ├── InteractProtectionListener.java    Containers, doors, switches, plates, frames, stands, mobs
        │   ├── EntityProtectionListener.java      PvP, pets, villagers, potions, explosion damage
        │   ├── EnvironmentProtectionListener.java Pistons, liquids, explosions, fire, griefing, spawns
        │   ├── ClaimNotificationListener.java     Entry/exit ActionBar
        │   ├── ClaimItemListener.java             Claim tool, Claim Anchor, first-join anchor
        │   └── BorderListener.java                Shows borders when the claim tool is taken in hand
        ├── claim/                   Phase 5: player-facing claim actions
        │   ├── ClaimService.java    Claim/unclaim, limits, buffer, adjacency, flags, trust
        │   ├── ClaimLimits.java     Chunk and claim allowances (play time, permissions)
        │   ├── ClaimAnchors.java    Claim Anchor item and placed-anchor tracking
        │   └── ActionResult.java
        ├── gui/                     Phase 5: menus
        │   ├── Menu.java, MenuListener.java, MenuContext.java, Items.java
        │   ├── ChunkMapMenu.java    9x5 map that rotates with the player, plus a control bar
        │   ├── ChunkMapLayout.java  Grid-to-world maths, unit-tested
        │   ├── ClaimSettingsMenu.java  Flag toggles, delete
        │   ├── TrustManagerMenu.java, PlayerPickerMenu.java
        │   └── ConfirmMenu.java
        ├── visual/                  Phase 6: claim borders
        │   ├── BorderVisualizer.java   Per-player sessions: toggle, tool hold, flash
        │   ├── BorderGeometry.java     Claim edges around a player, merged, unit-tested
        │   ├── DisplayBorderRenderer.java  Glowing walls from Paper's own display entities (default)
        │   ├── ParticleBorderRenderer.java Dust particle option
        │   └── BorderEdge.java, BorderRelation.java, BorderRenderer.java
        ├── economy/                 Phase 7: money and expiry
        │   ├── EconomyHook.java, VaultEconomyHook.java   Vault, looked up lazily
        │   ├── EconomyService.java  Claim price, refunds, upkeep amounts
        │   ├── UpkeepTask.java      Charges upkeep, grace period, releases unpaid claims
        │   ├── ExpirationTask.java  Releases claims of long-inactive players
        │   └── EconomyMath.java, UpkeepRules.java   Pure rules, unit-tested
        └── migration/               Phase 7: /claimadmin import griefprevention
            ├── GriefPreventionReader.java    Reads GriefPreventionData/ClaimData/*.yml (async)
            ├── GriefPreventionImporter.java  Converts to chunk claims (global thread)
            └── GriefPreventionClaim.java
```
