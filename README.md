# ClaimMe

Zero-command land claiming for Paper, Purpur and Folia. One JAR runs on all three.

## Supported versions

Minecraft 1.21.4 through 26.3 (the newest release), on Paper, Purpur and Folia, with the same jar.
The server needs the Java version its Minecraft version asks for: Java 21 for 1.21.x, Java 25 for 26.x.
ClaimMe itself is built for Java 21, so it loads on both.

## Editions

One codebase builds two jars:

| | Lite | Premium |
|---|---|---|
| Claiming with the claim tool, Claim Anchor and `/claim` | Claim menu for the chunk you stand in | 9x5 chunk map |
| Full protection, flags, trust roles, entry/exit messages | ✓ | ✓ |
| Play-time chunk earning and limits (also from NineTwoFivePermissions meta) | ✓ | ✓ |
| SQLite and MySQL, Paper and Folia | ✓ | ✓ |
| Claim borders | Particles | Glowing walls (or particles) |
| Economy prices, refunds and upkeep (NineTwoFiveBanking) | | ✓ |
| Inactive-claim expiry | | ✓ |
| `/claimadmin import griefprevention` | | ✓ |

Shared code lives in `src/main`, Premium-only code in `src/premium`. The Lite jar is built from `src/main`
alone, so Premium classes are not in it and no setting can turn them on; `./gradlew check` fails if any
end up there. Premium finds its extra features through `META-INF/services` (`edition/PremiumEdition`).

`src/main/resources` holds one template per file for both editions. Lines between `# >>> premium` and
`# <<< premium` go only into the Premium jar, lines between `# >>> lite` and `# <<< lite` only into Lite.

Both jars are named `ClaimMe` in plugin.yml and use the same database and files, so a server can upgrade
from Lite to Premium by swapping the jar. The Premium options are added to its existing config.yml on start.

## Building

```
./gradlew build
```

This builds `build/libs/ClaimMe-Lite-<version>.jar` and `build/libs/ClaimMe-Premium-<version>.jar`
(`./gradlew liteJar` or `./gradlew premiumJar` builds just one). Gradle itself can run on Java 21 or newer.
If JDK 21 is not installed, Gradle downloads one automatically to compile the plugin.

`./gradlew runServer` and `./gradlew runFolia` start local Paper and Folia test servers with Premium
installed. Add `-Pedition=lite` to either for Lite, or use `./gradlew runLiteServer`. All of them share the
`run/` folder, so you can switch editions on the same world.
They use a 1 GB heap by default; pass `-PdevServerMemory=2G` for more.
They start Minecraft 1.21.4; pass `-PdevServerVersion=26.3` for another version. Other versions use their own
folder (`run-26.3/`), because a world opened on a newer version can't be opened on an older one again, and
26.x servers run on a Java 25 that Gradle downloads if needed.
(starting them means you accept the Minecraft EULA).

## Tests

```
./gradlew check
```

`test` runs the shared tests against Lite; `premiumTest` runs them again plus the Premium tests against
Premium; `verifyLiteJar` checks the Lite jar for Premium code.

```
./gradlew checkLatestApi
```

checks both jars against the newest Paper API (set by `latestPaperApi` in build.gradle.kts). It compiles every
source against that API and then resolves every server call in the built jars against it, which is what would
fail on load if Paper removed or changed something ClaimMe uses. It needs Java 25, which Gradle downloads.
When a new Minecraft version ships, bump `latestPaperApi` and run it.

The MySQL tests are skipped unless `CLAIMME_TEST_MYSQL=host:port:database:user:password` points at a
MySQL or MariaDB database they may create and drop `cmtest_` tables in.

## Developer API

Other plugins can read claims through `dev.ninetwofive.claimme.api.ClaimMeApi`, which both editions
register with Bukkit's ServicesManager once claims are loaded. Only the `api` package is supported for
use outside ClaimMe; everything else may change between releases.

```kotlin
repositories { maven("https://jitpack.io") }
dependencies { compileOnly("com.github.NineTwoFiveDev:ClaimMe:<tag or commit>") }
```

```java
// plugin.yml: softdepend: [ClaimMe]
ClaimMeApi claims = ClaimMeApi.get();          // null if ClaimMe isn't enabled
if (claims != null && !claims.hasClaimWithin(world.getUID(), chunkX, chunkZ, 2, null)) {
    // no claim within 2 chunks
}
```

Every method is safe from any thread, including async and Folia region threads. Area queries cover a
square of chunks and clamp the radius to `maxQueryRadius()` (32). `claimAt` and `claimsNear` return
immutable `ClaimInfo` snapshots. `isClaimed` and `hasClaimWithin` allocate nothing. `dataVersion()`
changes whenever a claim is created, deleted, resized, transferred or has its trust changed.
`claimsOwnedBy(owner)` and `ownedChunkCount(owner)` look up a player's claims across every world (API
version 2). `apiVersion()` goes up whenever methods are added; check it before calling a method newer
than the ClaimMe your users may run.

## Project layout

All seven phases are in place.

```
ClaimMe/
├── build.gradle.kts                 Shadow + run-paper, relocated BoostedYAML and HikariCP
├── settings.gradle.kts              Repositories (Paper, ExtendedClip, JitPack)
├── gradle.properties                group / version
├── gradlew, gradlew.bat, gradle/    Gradle 9.9.1 wrapper
└── src/
    ├── premium/java/                Premium-only classes (same packages as below)
    ├── premiumTest/java/            Premium-only tests
    └── main/
        ├── resources/
        │   ├── plugin.yml               folia-supported: true, softdepends, permissions
        │   ├── config.yml               Self-updating (config-version), comments preserved
        │   └── messages.yml             MiniMessage strings
        └── java/dev/ninetwofive/claimme/
            ├── ClaimMePlugin.java       Entry point and service wiring
            ├── api/                     Public, read-only API for other plugins (see Developer API)
            │   ├── ClaimMeApi.java      Claim lookups and area checks, safe from any thread
            │   ├── ClaimInfo.java       Immutable claim snapshot
            │   └── ChunkCoord.java
            ├── apiimpl/
            │   └── CacheBackedClaimMeApi.java  Registered with the ServicesManager, backed by ClaimCache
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
            │   ├── ClaimCommand.java       /claim opens the main menu, /claim borders toggles borders
            │   ├── ClaimAdminCommand.java  /claimadmin reload|version, plus edition subcommands
            │   └── ImportSubcommand.java   Premium: /claimadmin import griefprevention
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
            ├── edition/                 Lite vs Premium
            │   ├── Edition.java         What differs; the defaults are Lite
            │   ├── EditionContext.java
            │   └── PremiumEdition.java  Premium (src/premium), found via META-INF/services
            ├── claim/                   Phase 5: player-facing claim actions
            │   ├── ClaimService.java    Claim/unclaim, limits, buffer, adjacency, flags, trust
            │   ├── ClaimLimits.java     Chunk and claim allowances (play time, permissions)
            │   ├── PermissionsLimits.java NineTwoFivePermissions meta/limit overrides (only class touching its API)
            │   ├── ClaimAnchors.java    Claim Anchor item and placed-anchor tracking
            │   ├── ClaimPricing.java    Claim prices and refunds (free in Lite)
            │   └── ActionResult.java
            ├── gui/                     Phase 5: menus
            │   ├── Menu.java, MenuListener.java, MenuContext.java, Items.java
            │   ├── ClaimHomeMenu.java   Lite main menu: claim/unclaim where you stand, settings, borders
            │   ├── ChunkMapMenu.java    Premium: 9x5 map that rotates with the player, plus a control bar
            │   ├── ChunkMapLayout.java  Grid-to-world maths, unit-tested
            │   ├── ClaimSettingsMenu.java  Flag toggles, delete
            │   ├── TrustManagerMenu.java, PlayerPickerMenu.java
            │   └── ConfirmMenu.java
            ├── visual/                  Phase 6: claim borders
            │   ├── BorderVisualizer.java   Per-player sessions: toggle, tool hold, flash
            │   ├── BorderGeometry.java     Claim edges around a player, merged, unit-tested
            │   ├── DisplayBorderRenderer.java  Premium: glowing walls from Paper's own display entities (default)
            │   ├── ParticleBorderRenderer.java Dust particle option
            │   └── BorderEdge.java, BorderRelation.java, BorderRenderer.java
            ├── economy/                 Phase 7 (Premium): money and expiry
            │   ├── EconomyHook.java, BankingEconomyHook.java   NineTwoFiveBanking
            │   ├── EconomyService.java  Claim price, refunds, upkeep amounts
            │   ├── UpkeepTask.java      Charges upkeep, grace period, releases unpaid claims
            │   ├── ExpirationTask.java  Releases claims of long-inactive players
            │   └── EconomyMath.java, UpkeepRules.java   Pure rules, unit-tested
            └── migration/               Phase 7 (Premium): /claimadmin import griefprevention
                ├── GriefPreventionReader.java    Reads GriefPreventionData/ClaimData/*.yml (async)
                ├── GriefPreventionImporter.java  Converts to chunk claims (global thread)
                └── GriefPreventionClaim.java
```
