package kaptainwutax.seedcrackerX.cracker.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Versioned JSON persistence for blocks and groups. Writes retain a previous-file backup. */
public final class WorldDataRepository {
    private static final Logger LOGGER = LoggerFactory.getLogger("worldDataRepository");
    private static final int GROUPS_SCHEMA_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path root;
    private final Path blocks;
    private final Path groups;

    public WorldDataRepository() {
        this(FabricLoader.getInstance().getConfigDir());
    }

    /** Allows storage to be exercised with an isolated directory in tests and recovery tools. */
    public WorldDataRepository(Path configDirectory) {
        this.root = configDirectory.resolve("pereiraseedcracker").resolve("data");
        this.blocks = root.resolve("blocks");
        this.groups = root.resolve("groups.json");
    }

    public Path getRootDirectory() {
        return root;
    }

    public Path getBlocksDirectory() {
        return blocks;
    }

    public synchronized List<WorldDataBlock> loadBlocks() {
        List<WorldDataBlock> result = new ArrayList<>();
        try {
            Files.createDirectories(blocks);
            try (DirectoryStream<Path> files = Files.newDirectoryStream(blocks, "block_*.json")) {
                for (Path file : files) {
                    WorldDataBlock block = readJson(file, WorldDataBlock.class);
                    if (block == null || !isValidBlock(block)) {
                        quarantine(file);
                        continue;
                    }
                    result.add(block);
                }
            }
        } catch (IOException e) {
            LOGGER.error("Could not load data blocks", e);
        }
        return result;
    }

    public synchronized List<WorldDataGroup> loadGroups() {
        if (!Files.exists(groups)) return new ArrayList<>();
        GroupFile file = readJson(groups, GroupFile.class);
        if (file == null || file.schemaVersion > GROUPS_SCHEMA_VERSION || file.groups == null) {
            quarantine(groups);
            return new ArrayList<>();
        }
        Set<String> ids = new HashSet<>();
        List<WorldDataGroup> valid = new ArrayList<>();
        for (WorldDataGroup group : file.groups) {
            if (group != null && group.id != null && !group.id.isBlank() && group.name != null && ids.add(group.id)) {
                if (group.blockIds == null) group.blockIds = new java.util.LinkedHashSet<>();
                valid.add(group);
            }
        }
        return valid;
    }

    public synchronized void saveBlock(WorldDataBlock block) throws IOException {
        if (!isValidBlock(block)) throw new IllegalArgumentException("Invalid data block");
        Files.createDirectories(blocks);
        writeJson(blocks.resolve("block_" + block.id + ".json"), block);
    }

    public synchronized boolean blockFileExists(String id) {
        return Files.exists(blocks.resolve("block_" + id + ".json"));
    }

    public synchronized void saveGroups(List<WorldDataGroup> groups) throws IOException {
        Set<String> ids = new HashSet<>();
        for (WorldDataGroup group : groups) {
            if (group == null || group.id == null || group.id.isBlank() || group.name == null || !ids.add(group.id)) {
                throw new IllegalArgumentException("Groups must have unique IDs and non-null names");
            }
        }
        Files.createDirectories(root);
        writeJson(this.groups, new GroupFile(GROUPS_SCHEMA_VERSION, groups));
    }

    private static boolean isValidBlock(WorldDataBlock block) {
        if (block == null || block.schemaVersion < 1 || block.schemaVersion > WorldDataBlock.CURRENT_SCHEMA_VERSION
                || block.id == null || !block.id.matches("[A-Za-z0-9_-]{1,100}")
                || block.sessionId == null || block.sourceServer == null
                || block.dimensionId == null || block.dimensionType == null || block.observations == null) return false;
        Set<String> observationIds = new HashSet<>();
        for (StoredObservation observation : block.observations) {
            if (observation == null || observation.id == null || observation.id.isBlank()
                    || observation.kind == null || observation.type == null || observation.dimensionId == null
                    || observation.payload == null || !observationIds.add(observation.id)) return false;
        }
        return true;
    }

    private static <T> T readJson(Path file, Class<T> type) {
        T parsed = parseJson(file, type);
        if (parsed != null) return parsed;

        Path backup = file.resolveSibling(file.getFileName() + ".bak");
        if (Files.exists(backup)) {
            T recovered = parseJson(backup, type);
            if (recovered != null) {
                quarantine(file);
                try {
                    Files.copy(backup, file, StandardCopyOption.REPLACE_EXISTING);
                    LOGGER.warn("Recovered {} from its previous JSON backup", file);
                } catch (IOException e) {
                    LOGGER.error("Could not restore backup {}; data was still loaded from backup", file, e);
                }
                return recovered;
            }
        }
        return null;
    }

    private static <T> T parseJson(Path file, Class<T> type) {
        try {
            return GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), type);
        } catch (IOException | JsonParseException | IllegalStateException e) {
            LOGGER.error("Could not read {}; preserving it for recovery", file, e);
            return null;
        }
    }

    private static void writeJson(Path target, Object value) throws IOException {
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Path backup = target.resolveSibling(target.getFileName() + ".bak");
        byte[] bytes = GSON.toJson(value).getBytes(StandardCharsets.UTF_8);
        Files.write(temp, bytes);
        if (Files.exists(target)) Files.copy(target, backup, StandardCopyOption.REPLACE_EXISTING);
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void quarantine(Path file) {
        if (!Files.exists(file)) return;
        Path recovery = file.resolveSibling(file.getFileName() + ".corrupt-" + System.currentTimeMillis());
        try {
            Files.move(file, recovery, StandardCopyOption.REPLACE_EXISTING);
            LOGGER.warn("Moved invalid JSON to {}", recovery);
        } catch (IOException e) {
            LOGGER.error("Could not quarantine invalid JSON {}; original remains in place", file, e);
        }
    }

    private static final class GroupFile {
        int schemaVersion;
        List<WorldDataGroup> groups;

        GroupFile(int schemaVersion, List<WorldDataGroup> groups) {
            this.schemaVersion = schemaVersion;
            this.groups = new ArrayList<>(groups);
        }
    }
}
