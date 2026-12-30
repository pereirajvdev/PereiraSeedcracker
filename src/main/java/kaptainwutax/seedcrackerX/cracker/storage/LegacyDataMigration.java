package kaptainwutax.seedcrackerX.cracker.storage;

import com.google.gson.JsonObject;
import com.seedfinding.mcfeature.structure.RegionStructure;
import com.seedfinding.mcfeature.structure.Structure;
import kaptainwutax.seedcrackerX.Features;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** Imports the old text snapshots without deleting, renaming, or assuming their dimension. */
public final class LegacyDataMigration {
    private static final Logger LOGGER = LoggerFactory.getLogger("legacyDataMigration");
    private static final String OLD_DIRECTORY = "SeedCrackerX saved structures";
    private static final String MARKER = "legacy-migration-v1.json";

    private LegacyDataMigration() {}

    public static void migrate(Path configDirectory, WorldDataRepository repository) {
        Path marker = repository.getRootDirectory().resolve(MARKER);
        if (Files.exists(marker)) {
            try {
                JsonObject existing = new com.google.gson.Gson().fromJson(Files.readString(marker, StandardCharsets.UTF_8), JsonObject.class);
                if (existing != null && existing.has("schemaVersion") && existing.get("schemaVersion").getAsInt() == 1
                        && existing.has("complete") && existing.get("complete").getAsBoolean()) return;
            } catch (RuntimeException | IOException ignored) {
                // An invalid marker is preserved below and the deterministic IDs make retry safe.
            }
            try {
                Files.move(marker, marker.resolveSibling(marker.getFileName() + ".corrupt-" + System.currentTimeMillis()),
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                LOGGER.error("Could not quarantine invalid migration marker {}; migration will continue", marker, e);
            }
        }

        Path legacyDirectory = configDirectory.resolve(OLD_DIRECTORY);
        if (!Files.isDirectory(legacyDirectory)) return;

        List<String> report = new ArrayList<>();
        int importedFiles = 0;
        int importedObservations = 0;
        boolean migrationFailed = false;
        try (var files = Files.list(legacyDirectory)) {
            for (Path source : files.filter(Files::isRegularFile).filter(path -> path.getFileName().toString().endsWith(".txt")).toList()) {
                String id = stableId(source.getFileName().toString());
                if (repository.blockFileExists(id)) {
                    report.add(source.getFileName() + ": already imported");
                    continue;
                }
                WorldDataBlock block = new WorldDataBlock(id, "legacy-" + id,
                        source.getFileName().toString(), "unknown", "unknown", Files.getLastModifiedTime(source).toMillis());
                block.legacy = true;
                Set<String> observationIds = new HashSet<>();
                int rejectedLines = 0;
                for (String line : Files.readAllLines(source, StandardCharsets.UTF_8)) {
                    String[] fields = line.split(";", -1);
                    if (fields.length != 3) {
                        rejectedLines++;
                        continue;
                    }
                    RegionStructure<?, ?> structure = findStructure(fields[0]);
                    if (structure == null) {
                        rejectedLines++;
                        continue;
                    }
                    try {
                        int chunkX = Integer.parseInt(fields[1]);
                        int chunkZ = Integer.parseInt(fields[2]);
                        String type = structure.getClass().getSimpleName();
                        String observationId = "legacy:" + type + ":" + chunkX + ":" + chunkZ;
                        if (!observationIds.add(observationId)) continue;
                        JsonObject payload = new JsonObject();
                        payload.addProperty("featureClass", type);
                        payload.addProperty("chunkX", chunkX);
                        payload.addProperty("chunkZ", chunkZ);
                        block.observations.add(new StoredObservation(observationId,
                                "feature", type, "unknown", chunkX, chunkZ, null, payload));
                    } catch (NumberFormatException e) {
                        rejectedLines++;
                    }
                }
                try {
                    repository.saveBlock(block);
                    importedFiles++;
                    importedObservations += block.observations.size();
                    report.add(source.getFileName() + ": imported " + block.observations.size() + " observations; dimension left unknown; rejected lines " + rejectedLines);
                } catch (IOException e) {
                    migrationFailed = true;
                    report.add(source.getFileName() + ": failed to write imported block: " + e.getMessage());
                    LOGGER.error("Could not import legacy file {}; original remains untouched", source, e);
                }
            }
        } catch (IOException e) {
            LOGGER.error("Could not scan legacy structure directory {}; originals remain untouched", legacyDirectory, e);
            return;
        }

        if (report.isEmpty() || migrationFailed) return;
        JsonObject result = new JsonObject();
        result.addProperty("schemaVersion", 1);
        result.addProperty("complete", true);
        result.addProperty("importedFiles", importedFiles);
        result.addProperty("importedObservations", importedObservations);
        result.add("files", new com.google.gson.Gson().toJsonTree(report));
        try {
            Files.createDirectories(marker.getParent());
            Path tempMarker = marker.resolveSibling(marker.getFileName() + ".tmp");
            Files.writeString(tempMarker, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(result), StandardCharsets.UTF_8);
            try {
                Files.move(tempMarker, marker, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempMarker, marker, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tempMarker);
            }
        } catch (IOException e) {
            LOGGER.error("Could not write migration marker {}; deterministic block IDs will prevent duplicate import", marker, e);
        }
    }

    private static RegionStructure<?, ?> findStructure(String name) {
        for (RegionStructure<?, ?> structure : Features.STRUCTURE_TYPES) {
            if (name.equals(Structure.getName(structure.getClass()))) return structure;
        }
        return null;
    }

    private static String stableId(String fileName) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(fileName.getBytes(StandardCharsets.UTF_8));
            return "legacy_" + HexFormat.of().formatHex(hash, 0, 12);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
