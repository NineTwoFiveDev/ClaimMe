package dev.ninetwofive.claimme.migration;

import dev.ninetwofive.claimme.cache.ClaimCache;
import dev.ninetwofive.claimme.model.Claim;
import dev.ninetwofive.claimme.model.ClaimChunk;
import dev.ninetwofive.claimme.model.ClaimRole;
import dev.ninetwofive.claimme.storage.ClaimStorageService;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.IntSupplier;
import org.bukkit.World;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Turns GriefPrevention claims into ClaimMe claims.
 *
 * <p>Each GriefPrevention claim becomes one claim covering every chunk its rectangle touches, with the
 * same owner and every trusted player as {@link ClaimRole#TRUSTED}. Administrative claims become admin
 * claims. Chunks that are already claimed (by an earlier import, or by an overlapping GriefPrevention
 * claim) are left alone, so running the import twice adds nothing. Claims too large to convert sensibly
 * are skipped and counted.</p>
 *
 * <p>{@link #apply} touches the claim cache and resolves worlds, so call it on the global thread.</p>
 */
public final class GriefPreventionImporter {

    /** Largest claim, in chunks, that is converted. Bigger ones are almost always mistakes or world-wide admin claims. */
    public static final int MAX_CHUNKS_PER_CLAIM = 4096;

    /** Owner recorded on admin claims imported from the console. */
    public static final UUID CONSOLE_OWNER = new UUID(0L, 0L);

    private final ClaimCache cache;
    private final ClaimStorageService storage;
    private final IntSupplier defaultFlags;

    /**
     * Creates the importer.
     *
     * @param cache   claim cache
     * @param storage storage
     * @param defaultFlags supplies the flag mask for new claims ({@code protection.default-flags})
     */
    public GriefPreventionImporter(@NotNull ClaimCache cache, @NotNull ClaimStorageService storage,
                                   @NotNull IntSupplier defaultFlags) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.defaultFlags = Objects.requireNonNull(defaultFlags, "defaultFlags");
    }

    /**
     * What an import did.
     *
     * @param imported       claims created
     * @param chunks         chunks claimed
     * @param overlapping    chunks skipped because they were already claimed
     * @param fullyClaimed   claims skipped because every chunk was already claimed
     * @param missingWorld   claims skipped because their world is not loaded
     * @param tooLarge       claims skipped because they exceed {@link #MAX_CHUNKS_PER_CLAIM}
     */
    public record Summary(int imported, int chunks, int overlapping, int fullyClaimed, int missingWorld,
                          int tooLarge) {
    }

    /**
     * Imports claims.
     *
     * @param read        what the reader found
     * @param worlds      resolves a world by name, or {@code null} if it is not loaded
     * @param adminOwner  owner to record on admin claims (the admin running the import)
     * @return what happened
     */
    public @NotNull Summary apply(@NotNull GriefPreventionReader.ReadResult read,
                                  @NotNull Function<String, @Nullable World> worlds, @NotNull UUID adminOwner) {
        int imported = 0;
        int chunks = 0;
        int overlapping = 0;
        int fullyClaimed = 0;
        int missingWorld = 0;
        int tooLarge = 0;
        int flags = defaultFlags.getAsInt();
        for (GriefPreventionClaim source : read.claims()) {
            World world = worlds.apply(source.worldName());
            if (world == null) {
                missingWorld++;
                continue;
            }
            if (source.chunkCount() > MAX_CHUNKS_PER_CLAIM) {
                tooLarge++;
                continue;
            }
            UUID owner = source.isAdminClaim() ? adminOwner : source.ownerId();
            Claim claim = new Claim(UUID.randomUUID(), Objects.requireNonNull(owner), world.getUID(),
                    (source.isAdminClaim() ? "Admin claim " : "Claim ") + source.id(), flags, Instant.now(),
                    source.isAdminClaim());
            claim.markDirty();
            cache.register(claim);
            for (int x = source.minChunkX(); x <= source.maxChunkX(); x++) {
                for (int z = source.minChunkZ(); z <= source.maxChunkZ(); z++) {
                    ClaimChunk chunk = new ClaimChunk(world.getUID(), x, z);
                    if (cache.isClaimed(chunk) || !cache.addChunk(claim, chunk).isSuccess()) {
                        overlapping++;
                    }
                }
            }
            if (claim.chunkCount() == 0) {
                cache.unregister(claim);
                fullyClaimed++;
                continue;
            }
            for (UUID member : source.trusted()) {
                if (!member.equals(owner)) {
                    claim.setRole(member, ClaimRole.TRUSTED);
                }
            }
            storage.save(claim);
            imported++;
            chunks += claim.chunkCount();
        }
        return new Summary(imported, chunks, overlapping, fullyClaimed, missingWorld, tooLarge);
    }
}
