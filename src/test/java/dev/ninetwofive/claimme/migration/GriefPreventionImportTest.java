package dev.ninetwofive.claimme.migration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.model.ClaimRole;
import dev.ninetwofive.claimme.scheduler.TaskScheduler;
import dev.ninetwofive.claimme.storage.ClaimStorageService;
import dev.ninetwofive.claimme.storage.sql.SqliteClaimRepository;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GriefPreventionImportTest {

    private static final Logger LOGGER = Logger.getLogger("ClaimMeTest");
    private static final UUID OWNER = UUID.fromString("0f5c7b52-1a0e-4b8c-9a8d-3f2e1d0c9b8a");
    private static final UUID FRIEND = UUID.fromString("7a6b5c4d-3e2f-4a1b-8c9d-0e1f2a3b4c5d");
    private static final UUID WORLD_ID = UUID.randomUUID();
    private static final World WORLD = (World) Proxy.newProxyInstance(World.class.getClassLoader(),
            new Class<?>[] {World.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getUID" -> WORLD_ID;
                case "getName" -> "world";
                case "hashCode" -> WORLD_ID.hashCode();
                case "equals" -> proxy == args[0];
                default -> throw new UnsupportedOperationException(method.getName());
            });
    private static final TaskScheduler NO_SCHEDULER = (TaskScheduler) Proxy.newProxyInstance(
            TaskScheduler.class.getClassLoader(), new Class<?>[] {TaskScheduler.class}, (proxy, method, args) -> {
                throw new UnsupportedOperationException(method.getName());
            });

    @TempDir
    Path folder;

    private ClaimCache cache;
    private ClaimStorageService storage;

    @BeforeEach
    void setUp() {
        cache = new ClaimCache();
        storage = new ClaimStorageService(new SqliteClaimRepository(folder.resolve("claims.db"), LOGGER), cache,
                NO_SCHEDULER, LOGGER);
        storage.loadIntoCache(Duration.ofSeconds(30));
    }

    @AfterEach
    void tearDown() {
        storage.shutdown(Duration.ofSeconds(30));
    }

    private static String claimFile(String lesser, String greater, String owner, String parent) {
        return "Lesser Boundary Corner: " + lesser + "\n"
                + "Greater Boundary Corner: " + greater + "\n"
                + "Owner: '" + owner + "'\n"
                + "Builders:\n- " + FRIEND + "\n- public\n"
                + "Containers: []\n"
                + "Accessors:\n- '[some.permission]'\n"
                + "Managers: []\n"
                + "Parent Claim ID: " + parent + "\n"
                + "inheritNothing: false\n";
    }

    @Test
    void parsesCornersOwnerAndTrust() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(claimFile("world;-20;64;5", "world;40;100;31", OWNER.toString(), "-1"));
        Optional<GriefPreventionClaim> parsed = GriefPreventionReader.parse(7, yaml);
        assertTrue(parsed.isPresent());
        GriefPreventionClaim claim = parsed.get();
        assertEquals("world", claim.worldName());
        assertEquals(OWNER, claim.ownerId());
        assertEquals(java.util.Set.of(FRIEND), claim.trusted(), "public and permission entries are skipped");
        assertEquals(-2, claim.minChunkX());
        assertEquals(2, claim.maxChunkX());
        assertEquals(0, claim.minChunkZ());
        assertEquals(1, claim.maxChunkZ());
        assertEquals(10, claim.chunkCount());
    }

    @Test
    void readsAFolderSkippingSubdivisionsAndBrokenFiles() throws Exception {
        Files.writeString(folder.resolve("1.yml"), claimFile("world;0;64;0", "world;15;64;15", OWNER.toString(), "-1"));
        Files.writeString(folder.resolve("2.yml"), claimFile("world;2;64;2", "world;5;64;5", OWNER.toString(), "1"));
        Files.writeString(folder.resolve("3.yml"), "Lesser Boundary Corner: nonsense\n");
        Files.writeString(folder.resolve("_nextClaimID"), "4");
        GriefPreventionReader.ReadResult read = new GriefPreventionReader(LOGGER).readFolder(folder);
        assertEquals(1, read.claims().size());
        assertEquals(1, read.subclaims());
        assertEquals(1, read.unreadable());
    }

    @Test
    void importsClaimsAndSkipsWhatIsTaken() throws Exception {
        YamlConfiguration first = new YamlConfiguration();
        first.loadFromString(claimFile("world;0;64;0", "world;31;64;15", OWNER.toString(), "-1"));
        YamlConfiguration admin = new YamlConfiguration();
        admin.loadFromString(claimFile("world;16;64;0", "world;47;64;15", "", "-1"));
        GriefPreventionReader.ReadResult read = new GriefPreventionReader.ReadResult(
                java.util.List.of(GriefPreventionReader.parse(1, first).orElseThrow(),
                        GriefPreventionReader.parse(2, admin).orElseThrow()), 0, 0);
        GriefPreventionImporter importer = new GriefPreventionImporter(cache, storage, () -> 0);
        UUID adminId = UUID.randomUUID();

        GriefPreventionImporter.Summary summary = importer.apply(read, name -> "world".equals(name) ? WORLD : null, adminId);
        assertEquals(2, summary.imported());
        assertEquals(3, summary.chunks(), "chunk 1,0 overlaps and goes to the first claim");
        assertEquals(1, summary.overlapping());

        Claim owned = cache.getClaimAt(new ClaimChunk(WORLD_ID, 0, 0));
        assertNotNull(owned);
        assertEquals(OWNER, owned.ownerId());
        assertEquals(ClaimRole.TRUSTED, owned.roleOf(FRIEND));
        assertFalse(owned.isAdminClaim());
        Claim adminClaim = cache.getClaimAt(new ClaimChunk(WORLD_ID, 2, 0));
        assertNotNull(adminClaim);
        assertTrue(adminClaim.isAdminClaim());
        assertEquals(adminId, adminClaim.ownerId());

        GriefPreventionImporter.Summary again = importer.apply(read, name -> WORLD, adminId);
        assertEquals(0, again.imported(), "a second run adds nothing");
        assertEquals(2, again.fullyClaimed());

        GriefPreventionImporter.Summary missing = importer.apply(read, name -> null, adminId);
        assertEquals(2, missing.missingWorld());
        assertNull(cache.getClaimAt(new ClaimChunk(WORLD_ID, 9, 9)));
    }
}
