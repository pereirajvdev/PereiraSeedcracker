package kaptainwutax.seedcrackerX.cracker.storage;

import java.util.Set;

/** Derived solver view. It never owns or edits the source observations in a data block. */
public final class WorldAnalysisContext {
    public final String id;
    public final String groupId;
    public final Long verifiedHash;
    public final Set<String> sourceBlockIds;
    public final DataStorage storage;

    public WorldAnalysisContext(String id, String groupId, Long verifiedHash, Set<String> sourceBlockIds, DataStorage storage) {
        this.id = id;
        this.groupId = groupId;
        this.verifiedHash = verifiedHash;
        this.sourceBlockIds = Set.copyOf(sourceBlockIds);
        this.storage = storage;
    }
}
