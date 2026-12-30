package kaptainwutax.seedcrackerX.cracker.storage;

import com.google.gson.JsonObject;
import com.seedfinding.mccore.version.MCVersion;
import com.seedfinding.mcfeature.structure.DesertPyramid;
import com.seedfinding.mcfeature.structure.Structure;
import kaptainwutax.seedcrackerX.Features;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class WorldDataSystemTest {
    @TempDir Path temp;

    @Test
    void repositoryRoundTripsVersionedBlocksAndKeepsBackup() throws Exception {
        WorldDataRepository repository = new WorldDataRepository(temp);
        WorldDataBlock block = block("block_one", "session_one", "minecraft:overworld", "overworld");
        block.observations.add(feature("village-one", "Village", 12, -3));
        repository.saveBlock(block);

        block.sourceServer = "updated-server";
        repository.saveBlock(block);

        Path file = repository.getBlocksDirectory().resolve("block_block_one.json");
        assertTrue(Files.exists(file.resolveSibling(file.getFileName() + ".bak")));
        WorldDataBlock loaded = repository.loadBlocks().getFirst();
        assertEquals("updated-server", loaded.sourceServer);
        assertEquals("Village", loaded.observations.getFirst().type);
        assertEquals(1, loaded.schemaVersion);
    }

    @Test
    void corruptJsonIsRecoveredFromBackupWithoutDiscardingCorruptCopy() throws Exception {
        WorldDataRepository repository = new WorldDataRepository(temp);
        WorldDataBlock block = block("block_recovery", "session_one", "minecraft:overworld", "overworld");
        repository.saveBlock(block);
        block.sourceServer = "new-server";
        repository.saveBlock(block);
        Path file = repository.getBlocksDirectory().resolve("block_block_recovery.json");
        Files.writeString(file, "{ invalid json");

        WorldDataBlock loaded = repository.loadBlocks().getFirst();
        assertEquals("server", loaded.sourceServer);
        assertTrue(Files.exists(file.resolveSibling(file.getFileName() + ".bak")));
        try (var files = Files.list(repository.getBlocksDirectory())) {
            assertTrue(files.anyMatch(path -> path.getFileName().toString().contains("corrupt-")));
        }
    }

    @Test
    void groupDefaultsAndObservationOverridesRemainIndependent() throws Exception {
        WorldDataRepository repository = new WorldDataRepository(temp);
        WorldDataBlock block = block("block_one", "session_one", "minecraft:overworld", "overworld");
        block.observations.add(feature("village-one", "Village", 12, -3));
        block.observations.add(feature("temple-one", "DesertPyramid", 25, 40));
        repository.saveBlock(block);

        WorldDataManager manager = new WorldDataManager(repository);
        WorldDataGroup first = manager.createGroup("Overworld A", null);
        WorldDataGroup second = manager.createGroup("Overworld B", null);
        manager.setBlockDefaultGroup(block.id, first.id);
        manager.setObservationGroup(block.id, "temple-one", second.id);
        assertEquals(first.id, manager.getEffectiveGroupId(block.id, "village-one"));
        assertEquals(second.id, manager.getEffectiveGroupId(block.id, "temple-one"));

        manager.setBlockDefaultGroup(block.id, second.id);
        assertEquals(second.id, manager.getEffectiveGroupId(block.id, "temple-one"));
        assertEquals(second.id, repository.loadBlocks().getFirst().observations.get(1).groupId);

        manager.setObservationGroup(block.id, "village-one", second.id);
        manager.associateObservations(block.id, Set.of("village-one", "temple-one"), first.id);
        assertEquals(first.id, manager.getEffectiveGroupId(block.id, "village-one"));
        assertEquals(first.id, manager.getEffectiveGroupId(block.id, "temple-one"));
    }

    @Test
    void groupedAnalysisPartitionsConflictingHashesAndUnverifiedBlocks() throws Exception {
        WorldDataRepository repository = new WorldDataRepository(temp);
        WorldDataBlock a = block("block_a", "session_a", "minecraft:overworld", "overworld");
        WorldDataBlock b = block("block_b", "session_b", "minecraft:overworld", "overworld");
        WorldDataBlock c = block("block_c", "session_c", "minecraft:overworld", "overworld");
        a.observations.add(feature("village-a", "Village", 1, 2));
        b.observations.add(feature("village-b", "Village", 5, 6));
        c.observations.add(feature("village-c", "Village", 9, 10));
        a.observations.add(hash(111));
        b.observations.add(hash(222));
        repository.saveBlock(a);
        repository.saveBlock(b);
        repository.saveBlock(c);

        WorldDataManager manager = new WorldDataManager(repository);
        WorldDataGroup world = manager.createGroup("World", null);
        manager.associateBlocks(world.id, Set.of(a.id, b.id, c.id));
        manager.analyzeGroupsNow();

        assertEquals(3, manager.getAnalysisContexts(world.id).size());
        assertTrue(manager.getAnalysisContexts(world.id).stream().anyMatch(context -> context.sourceBlockIds.equals(Set.of(a.id))));
        assertTrue(manager.getAnalysisContexts(world.id).stream().anyMatch(context -> context.sourceBlockIds.equals(Set.of(b.id))));
        assertTrue(manager.getAnalysisContexts(world.id).stream().anyMatch(context -> context.sourceBlockIds.equals(Set.of(c.id))));
    }

    @Test
    void sameServerAndEvenSameGroupDoNotMergeUnverifiedBlocks() throws Exception {
        WorldDataRepository repository = new WorldDataRepository(temp);
        WorldDataBlock a = block("block_unverified_a", "session_a", "minecraft:overworld", "overworld");
        WorldDataBlock b = block("block_unverified_b", "session_b", "minecraft:overworld", "overworld");
        a.observations.add(feature("village-a", "Village", 1, 2));
        b.observations.add(feature("village-b", "Village", 5, 6));
        repository.saveBlock(a);
        repository.saveBlock(b);

        WorldDataManager manager = new WorldDataManager(repository);
        assertEquals(2, manager.getAnalysisContexts().size());
        assertNotEquals(manager.getAnalysisContexts().get(0).sourceBlockIds, manager.getAnalysisContexts().get(1).sourceBlockIds);

        WorldDataGroup group = manager.createGroup("Manual grouping", null);
        manager.associateBlocks(group.id, Set.of(a.id, b.id));
        manager.analyzeGroupsNow();
        assertEquals(2, manager.getAnalysisContexts(group.id).size());
        assertTrue(manager.getAnalysisContexts(group.id).stream().allMatch(context -> context.sourceBlockIds.size() == 1));
    }

    @Test
    void explicitLogicalWorldCanContainSupportedOverworldNetherAndEndBlocks() throws Exception {
        WorldDataRepository repository = new WorldDataRepository(temp);
        WorldDataBlock overworld = block("block_ow", "session_ow", "minecraft:overworld", "overworld");
        WorldDataBlock nether = block("block_n", "session_n", "minecraft:the_nether", "none");
        WorldDataBlock end = block("block_e", "session_e", "minecraft:the_end", "end");
        overworld.observations.add(feature("village", "Village", 1, 2));
        nether.observations.add(feature("fungus", "WarpedFungus", 3, 4));
        end.observations.add(feature("city", "EndCity", 5, 6));
        overworld.observations.add(hash(777));
        nether.observations.add(hash(777));
        end.observations.add(hash(777));
        repository.saveBlock(overworld);
        repository.saveBlock(nether);
        repository.saveBlock(end);

        WorldDataManager manager = new WorldDataManager(repository);
        WorldDataGroup world = manager.createGroup("Linked dimensions", null);
        manager.associateBlocks(world.id, Set.of(overworld.id, nether.id, end.id));
        manager.analyzeGroupsNow();

        assertEquals(1, manager.getAnalysisContexts(world.id).size());
        assertEquals(Set.of(overworld.id, nether.id, end.id), manager.getAnalysisContexts(world.id).getFirst().sourceBlockIds);
    }

    @Test
    void dimensionScopedGroupRejectsOtherDimensions() throws Exception {
        WorldDataRepository repository = new WorldDataRepository(temp);
        WorldDataBlock overworld = block("block_scoped_ow", "session_ow", "minecraft:overworld", "overworld");
        WorldDataBlock nether = block("block_scoped_n", "session_n", "minecraft:the_nether", "none");
        overworld.observations.add(feature("village", "Village", 1, 2));
        nether.observations.add(feature("fungus", "WarpedFungus", 3, 4));
        repository.saveBlock(overworld);
        repository.saveBlock(nether);

        WorldDataManager manager = new WorldDataManager(repository);
        WorldDataGroup group = manager.createGroup("Overworld only", "minecraft:overworld");
        manager.associateBlocks(group.id, Set.of(overworld.id, nether.id));
        manager.analyzeGroupsNow();

        assertEquals(1, manager.getAnalysisContexts(group.id).size());
        assertEquals(Set.of(overworld.id), manager.getAnalysisContexts(group.id).getFirst().sourceBlockIds);
    }

    @Test
    void rebuildingAnalysisContextsDoesNotEditCollectedObservations() throws Exception {
        WorldDataRepository repository = new WorldDataRepository(temp);
        WorldDataBlock block = block("block_immutable", "session_one", "minecraft:overworld", "overworld");
        StoredObservation original = feature("village-original", "Village", 12, -3);
        original.payload.addProperty("extra", "kept");
        block.observations.add(original);
        repository.saveBlock(block);

        WorldDataManager manager = new WorldDataManager(repository);
        WorldDataGroup group = manager.createGroup("World", null);
        manager.setBlockDefaultGroup(block.id, group.id);
        manager.analyzeGroupsNow();

        WorldDataBlock persisted = repository.loadBlocks().getFirst();
        assertEquals(1, persisted.observations.size());
        assertEquals("village-original", persisted.observations.getFirst().id);
        assertEquals("kept", persisted.observations.getFirst().payload.get("extra").getAsString());
        assertEquals(group.id, persisted.defaultGroupId);
        assertNull(persisted.observations.getFirst().groupId);
    }

    @Test
    void migrationKeepsLegacyFilesAndLeavesDimensionUnclassified() throws Exception {
        WorldDataRepository repository = new WorldDataRepository(temp);
        Path legacy = temp.resolve("SeedCrackerX saved structures");
        Files.createDirectories(legacy);
        Path source = legacy.resolve("old-server.txt");
        Files.writeString(source, Structure.getName(DesertPyramid.class) + ";12;-7\n");

        var previous = new java.util.ArrayList<>(Features.STRUCTURE_TYPES);
        try {
            Features.STRUCTURE_TYPES.clear();
            Features.STRUCTURE_TYPES.add(new DesertPyramid(MCVersion.latest()));
            LegacyDataMigration.migrate(temp, repository);
            LegacyDataMigration.migrate(temp, repository);
        } finally {
            Features.STRUCTURE_TYPES.clear();
            Features.STRUCTURE_TYPES.addAll(previous);
        }

        assertTrue(Files.exists(source));
        assertEquals(1, repository.loadBlocks().size());
        WorldDataBlock imported = repository.loadBlocks().getFirst();
        assertTrue(imported.legacy);
        assertEquals("unknown", imported.dimensionId);
        assertEquals("unknown", imported.dimensionType);
        assertEquals(1, imported.observations.size());
        assertEquals(12, imported.observations.getFirst().chunkX);
        assertEquals(-7, imported.observations.getFirst().chunkZ);
    }

    private static WorldDataBlock block(String id, String session, String dimensionId, String type) {
        return new WorldDataBlock(id, session, "server", dimensionId, type, 1_700_000_000_000L);
    }

    private static StoredObservation feature(String id, String type, int chunkX, int chunkZ) {
        JsonObject payload = new JsonObject();
        payload.addProperty("featureClass", type);
        payload.addProperty("chunkX", chunkX);
        payload.addProperty("chunkZ", chunkZ);
        return new StoredObservation(id, "feature", type, "unknown", chunkX, chunkZ, null, payload);
    }

    private static StoredObservation hash(long seedHash) {
        JsonObject payload = new JsonObject();
        payload.addProperty("hash", seedHash);
        return new StoredObservation("hash:" + seedHash, "hashed_seed", "world_seed_hash", "unknown", 0, 0, null, payload);
    }
}
