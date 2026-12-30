package kaptainwutax.seedcrackerX.cracker.storage;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Owns connection sessions, dimension blocks, and their runtime seed-analysis stores. */
public final class WorldDataManager {
    private static final Logger LOGGER = LoggerFactory.getLogger("worldDataManager");

    private final List<WorldDataBlock> blocks = new ArrayList<>();
    private final List<WorldDataGroup> groups = new ArrayList<>();
    private final WorldDataRepository repository;
    private final Map<String, DataStorage> runtimeStorage = new HashMap<>();
    private final Map<String, WorldAnalysisContext> analysisContexts = new LinkedHashMap<>();
    private String currentSessionId;
    private Object currentConnection;
    private WorldDataBlock activeBlock;
    private boolean analysisDirty;
    private long lastAnalysisRefresh;

    public WorldDataManager() {
        this(new WorldDataRepository());
    }

    public WorldDataManager(WorldDataRepository repository) {
        this.repository = repository;
        this.blocks.addAll(repository.loadBlocks());
        this.groups.addAll(repository.loadGroups());
        rebuildGroupBlockLinks();
        markAnalysisDirty();
        rebuildGroupAnalyses();
    }

    /** Starts exactly one new session per connection object, even if login hooks repeat. */
    public synchronized WorldDataBlock startSession(Object connectionIdentity, String sourceServer,
                                                    ResourceKey<Level> dimension, DimensionType type) {
        if (connectionIdentity != null && connectionIdentity == currentConnection && currentSessionId != null) {
            return enterDimension(dimension, type);
        }
        currentConnection = connectionIdentity;
        currentSessionId = UUID.randomUUID().toString();
        return enterDimension(dimension, type, sourceServer);
    }

    /** Selects or creates this session's block for the exact registry dimension. */
    public synchronized WorldDataBlock enterDimension(ResourceKey<Level> dimension, DimensionType type) {
        return enterDimension(dimension, type, activeBlock == null ? "unknown" : activeBlock.sourceServer);
    }

    private WorldDataBlock enterDimension(ResourceKey<Level> dimension, DimensionType type, String sourceServer) {
        if (currentSessionId == null) currentSessionId = UUID.randomUUID().toString();
        String dimensionId = dimension.identifier().toString();
        for (WorldDataBlock block : blocks) {
            if (currentSessionId.equals(block.sessionId) && dimensionId.equals(block.dimensionId)) {
                this.activeBlock = block;
                storageFor(block);
                return block;
            }
        }

        WorldDataBlock block = new WorldDataBlock(uniqueBlockId(), currentSessionId,
                sourceServer == null || sourceServer.isBlank() ? "unknown" : sourceServer,
                dimensionId, type.skybox().name().toLowerCase(java.util.Locale.ROOT), System.currentTimeMillis());
        blocks.add(block);
        activeBlock = block;
        storageFor(block);
        persist(block);
        return block;
    }

    /** Ends the active session while leaving every block available for later management. */
    public synchronized void endSession(Object connectionIdentity) {
        if (connectionIdentity != null && currentConnection != connectionIdentity) return;
        String endingSession = currentSessionId;
        if (endingSession != null) {
            for (WorldDataBlock block : blocks) {
                if (!endingSession.equals(block.sessionId)) continue;
                DataStorage storage = runtimeStorage.get(block.id);
                persist(block);
                if (storage != null) storage.getTimeMachine().terminate();
                runtimeStorage.remove(block.id);
            }
        } else if (activeBlock != null) {
            persist(activeBlock);
        }
        currentConnection = null;
        currentSessionId = null;
        activeBlock = null;
    }

    public synchronized WorldDataBlock getActiveBlock() {
        return activeBlock;
    }

    public synchronized DataStorage getActiveStorage() {
        return activeBlock == null ? null : storageFor(activeBlock);
    }

    public synchronized List<WorldDataBlock> getBlocks() {
        return List.copyOf(blocks);
    }

    public synchronized List<WorldDataGroup> getGroups() {
        return List.copyOf(groups);
    }

    public synchronized WorldDataGroup createGroup(String name, String dimensionId) {
        String normalized = requireName(name);
        String groupId;
        do groupId = UUID.randomUUID().toString(); while (findGroup(groupId) != null);
        WorldDataGroup group = new WorldDataGroup(groupId, normalized, dimensionId, System.currentTimeMillis());
        groups.add(group);
        saveGroups();
        markAnalysisDirty();
        return group;
    }

    public synchronized void renameGroup(String groupId, String name) {
        WorldDataGroup group = requireGroup(groupId);
        group.name = requireName(name);
        saveGroups();
    }

    public synchronized void setGroupDimension(String groupId, String dimensionId) {
        WorldDataGroup group = requireGroup(groupId);
        group.dimensionId = dimensionId;
        saveGroups();
        markAnalysisDirty();
    }

    public synchronized void deleteGroup(String groupId) {
        requireGroup(groupId);
        groups.removeIf(group -> group.id.equals(groupId));
        for (WorldDataBlock block : blocks) {
            boolean changed = false;
            if (groupId.equals(block.defaultGroupId)) {
                block.defaultGroupId = null;
                changed = true;
            }
            for (StoredObservation observation : block.observations) {
                if (groupId.equals(observation.groupId)) {
                    observation.groupId = null;
                    changed = true;
                }
            }
            if (changed) persist(block);
        }
        rebuildGroupBlockLinks();
        saveGroups();
        markAnalysisDirty();
    }

    public synchronized void setBlockDefaultGroup(String blockId, String groupId) {
        WorldDataBlock block = requireBlock(blockId);
        if (groupId != null) requireGroup(groupId);
        block.defaultGroupId = groupId;
        persist(block);
        rebuildGroupBlockLinks();
        saveGroups();
        markAnalysisDirty();
    }

    public synchronized void associateBlocks(String groupId, Collection<String> blockIds) {
        requireGroup(groupId);
        for (String blockId : blockIds) requireBlock(blockId);
        for (String blockId : blockIds) setBlockDefaultGroup(blockId, groupId);
    }

    public synchronized void clearBlockGroup(String blockId) {
        setBlockDefaultGroup(blockId, null);
    }

    /** Corrects an imported/unknown dimension without changing the stored observation payloads. */
    public synchronized void setBlockDimension(String blockId, String dimensionId, String dimensionType) {
        WorldDataBlock block = requireBlock(blockId);
        if (dimensionId == null || dimensionId.isBlank() || dimensionType == null || dimensionType.isBlank()) {
            throw new IllegalArgumentException("Dimension id and type are required");
        }
        block.dimensionId = dimensionId;
        block.dimensionType = dimensionType;
        for (StoredObservation observation : block.observations) observation.dimensionId = dimensionId;
        persist(block);
        markAnalysisDirty();
    }

    public synchronized void setObservationGroup(String blockId, String observationId, String groupId) {
        WorldDataBlock block = requireBlock(blockId);
        if (groupId != null) requireGroup(groupId);
        StoredObservation observation = block.observations.stream()
                .filter(item -> item.id.equals(observationId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown observation " + observationId));
        observation.groupId = groupId;
        persist(block);
        rebuildGroupBlockLinks();
        saveGroups();
        markAnalysisDirty();
    }

    public synchronized void associateObservations(String blockId, Collection<String> observationIds, String groupId) {
        WorldDataBlock block = requireBlock(blockId);
        if (groupId != null) requireGroup(groupId);
        Set<String> ids = Set.copyOf(observationIds);
        Set<String> found = new HashSet<>();
        for (StoredObservation observation : block.observations) if (ids.contains(observation.id)) found.add(observation.id);
        if (!found.equals(ids)) throw new IllegalArgumentException("One or more observations do not belong to block " + blockId);
        for (StoredObservation observation : block.observations) {
            if (ids.contains(observation.id)) {
                observation.groupId = groupId;
            }
        }
        persist(block);
        rebuildGroupBlockLinks();
        saveGroups();
        markAnalysisDirty();
    }

    public synchronized String getEffectiveGroupId(String blockId, String observationId) {
        WorldDataBlock block = requireBlock(blockId);
        for (StoredObservation observation : block.observations) {
            if (observation.id.equals(observationId)) {
                return observation.groupId == null ? block.defaultGroupId : observation.groupId;
            }
        }
        throw new IllegalArgumentException("Unknown observation " + observationId);
    }

    public synchronized List<WorldAnalysisContext> getAnalysisContexts() {
        return List.copyOf(analysisContexts.values());
    }

    public synchronized List<WorldAnalysisContext> getAnalysisContexts(String groupId) {
        return analysisContexts.values().stream().filter(context -> java.util.Objects.equals(context.groupId, groupId)).toList();
    }

    public synchronized void analyzeGroupsNow() {
        rebuildGroupAnalyses();
    }

    public synchronized void tick() {
        if (analysisDirty && System.currentTimeMillis() - lastAnalysisRefresh >= 750) rebuildGroupAnalyses();
        for (WorldAnalysisContext context : analysisContexts.values()) context.storage.tick();
    }

    public synchronized void saveBlock(WorldDataBlock block) {
        persist(block);
    }

    public synchronized void saveGroups() {
        try {
            repository.saveGroups(groups);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.error("Could not save world groups", e);
        }
    }

    private DataStorage storageFor(WorldDataBlock block) {
        return runtimeStorage.computeIfAbsent(block.id, ignored -> {
            DataStorage storage = new DataStorage();
            WorldDataCodec.restore(block, storage);
            storage.setAnalysisEnabled(!isBlockGroupManaged(block));
            storage.setMutationListener(() -> {
                synchronized (WorldDataManager.this) {
                    WorldDataCodec.capture(block, storage);
                    persist(block);
                    markAnalysisDirty();
                }
            });
            return storage;
        });
    }

    private void persist(WorldDataBlock block) {
        try {
            DataStorage storage = runtimeStorage.get(block.id);
            if (storage != null) WorldDataCodec.capture(block, storage);
            repository.saveBlock(block);
        } catch (IOException | IllegalArgumentException e) {
            LOGGER.error("Could not save data block {}", block.id, e);
        }
    }

    private void rebuildGroupAnalyses() {
        analysisDirty = false;
        lastAnalysisRefresh = System.currentTimeMillis();
        for (WorldAnalysisContext context : analysisContexts.values()) context.storage.getTimeMachine().terminate();
        analysisContexts.clear();

        Map<String, List<ObservationSource>> byGroup = new LinkedHashMap<>();
        Map<String, List<ObservationSource>> ungroupedByBlock = new LinkedHashMap<>();
        Map<String, Long> blockHashes = new HashMap<>();
        for (WorldDataBlock block : blocks) {
            for (StoredObservation observation : block.observations) {
                if ("hashed_seed".equals(observation.kind) && observation.payload != null) {
                    try {
                        if (observation.payload.has("hash") && !observation.payload.get("hash").isJsonNull()) {
                            long hash = observation.payload.get("hash").getAsLong();
                            blockHashes.put(block.id, hash);
                        }
                    } catch (RuntimeException e) {
                        LOGGER.warn("Ignoring invalid seed hash observation {} in block {}", observation.id, block.id, e);
                    }
                    break;
                }
            }
        }

        for (WorldDataBlock block : blocks) {
            for (StoredObservation observation : block.observations) {
                String groupId = observation.groupId == null ? block.defaultGroupId : observation.groupId;
                if (!WorldDataCodec.isDimensionCompatible(block, observation)) {
                    LOGGER.warn("Skipping dimension-incompatible {} observation {} in block {} during seed analysis",
                            observation.type, observation.id, block.id);
                    continue;
                }
                if (groupId == null || findGroup(groupId) == null) {
                    ungroupedByBlock.computeIfAbsent(block.id, ignored -> new ArrayList<>())
                            .add(new ObservationSource(block.id, observation, blockHashes.get(block.id)));
                    continue;
                }
                WorldDataGroup group = findGroup(groupId);
                if (group.dimensionId != null && !group.dimensionId.equals(block.dimensionId)) {
                    LOGGER.warn("Skipping {} observation {} because block dimension {} does not match group {} dimension {}",
                            observation.type, observation.id, block.dimensionId, group.id, group.dimensionId);
                    continue;
                }
                byGroup.computeIfAbsent(groupId, ignored -> new ArrayList<>())
                        .add(new ObservationSource(block.id, observation, blockHashes.get(block.id)));
            }
        }

        for (Map.Entry<String, List<ObservationSource>> entry : byGroup.entrySet()) {
            String groupId = entry.getKey();
            List<ObservationSource> sources = entry.getValue();
            Set<Long> hashes = new LinkedHashSet<>();
            for (ObservationSource source : sources) if (source.blockHash != null) hashes.add(source.blockHash);
            Set<String> sourceBlocks = new LinkedHashSet<>();
            for (ObservationSource source : sources) sourceBlocks.add(source.blockId);
            if (sourceBlocks.size() == 1) {
                addAnalysisContext("group:" + groupId + ":block:" + sourceBlocks.iterator().next(), groupId,
                        hashes.stream().findFirst().orElse(null), sources);
            } else {
                Map<Long, List<ObservationSource>> byHash = new LinkedHashMap<>();
                Map<String, List<ObservationSource>> unverifiedByBlock = new LinkedHashMap<>();
                for (ObservationSource source : sources) {
                    if (source.blockHash == null) unverifiedByBlock.computeIfAbsent(source.blockId, ignored -> new ArrayList<>()).add(source);
                    else byHash.computeIfAbsent(source.blockHash, ignored -> new ArrayList<>()).add(source);
                }
                for (Map.Entry<Long, List<ObservationSource>> hashEntry : byHash.entrySet()) {
                    addAnalysisContext("group:" + groupId + ":hash:" + Long.toUnsignedString(hashEntry.getKey()),
                            groupId, hashEntry.getKey(), hashEntry.getValue());
                }
                for (Map.Entry<String, List<ObservationSource>> blockEntry : unverifiedByBlock.entrySet()) {
                    addAnalysisContext("group:" + groupId + ":unverified:" + blockEntry.getKey(),
                            groupId, null, blockEntry.getValue());
                }
            }
        }
        for (Map.Entry<String, List<ObservationSource>> entry : ungroupedByBlock.entrySet()) {
            addAnalysisContext("block:" + entry.getKey() + ":ungrouped", null, blockHashes.get(entry.getKey()), entry.getValue());
        }
    }

    private void addAnalysisContext(String contextId, String groupId, Long hash, List<ObservationSource> sources) {
        DataStorage storage = new DataStorage();
        Set<String> blockIds = new LinkedHashSet<>();
        for (ObservationSource source : sources) {
            WorldDataCodec.restoreObservation(source.observation, storage);
            blockIds.add(source.blockId);
        }
        storage.startDiscovery();
        analysisContexts.put(contextId, new WorldAnalysisContext(contextId, groupId, hash, blockIds, storage));
    }

    private void markAnalysisDirty() {
        analysisDirty = true;
    }

    private void rebuildGroupBlockLinks() {
        for (WorldDataGroup group : groups) group.blockIds.clear();
        for (WorldDataBlock block : blocks) {
            if (block.defaultGroupId != null && findGroup(block.defaultGroupId) != null) findGroup(block.defaultGroupId).blockIds.add(block.id);
            for (StoredObservation observation : block.observations) {
                if (observation.groupId != null && findGroup(observation.groupId) != null) findGroup(observation.groupId).blockIds.add(block.id);
            }
        }
        for (WorldDataBlock block : blocks) updateAnalysisMode(block);
    }

    private boolean isBlockGroupManaged(WorldDataBlock block) {
        return block.defaultGroupId != null || block.observations.stream().anyMatch(observation -> observation.groupId != null);
    }

    private void updateAnalysisMode(WorldDataBlock block) {
        DataStorage storage = runtimeStorage.get(block.id);
        if (storage != null) storage.setAnalysisEnabled(!isBlockGroupManaged(block));
    }

    private WorldDataBlock requireBlock(String blockId) {
        return blocks.stream().filter(block -> block.id.equals(blockId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown block " + blockId));
    }

    private String uniqueBlockId() {
        while (true) {
            String id = UUID.randomUUID().toString();
            if (blocks.stream().noneMatch(block -> block.id.equals(id))) return id;
        }
    }

    private WorldDataGroup requireGroup(String groupId) {
        WorldDataGroup group = findGroup(groupId);
        if (group == null) throw new IllegalArgumentException("Unknown group " + groupId);
        return group;
    }

    private WorldDataGroup findGroup(String groupId) {
        if (groupId == null) return null;
        return groups.stream().filter(group -> group.id.equals(groupId)).findFirst().orElse(null);
    }

    private static String requireName(String name) {
        if (name == null || name.isBlank() || name.length() > 80) throw new IllegalArgumentException("Group name must be 1 to 80 characters");
        return name.trim();
    }

    private record ObservationSource(String blockId, StoredObservation observation, Long blockHash) {}
}
