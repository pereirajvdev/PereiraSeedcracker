package kaptainwutax.seedcrackerX.cracker.storage;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** A persisted collection session for one world and dimension context. */
public final class WorldDataBlock {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public int schemaVersion = CURRENT_SCHEMA_VERSION;
    public String id;
    public String sessionId;
    public String sourceServer;
    public String dimensionId;
    public String dimensionType;
    public long createdAt;
    public String defaultGroupId;
    public boolean legacy;
    public List<StoredObservation> observations = new ArrayList<>();

    public WorldDataBlock() {
        this(UUID.randomUUID().toString(), UUID.randomUUID().toString(), "unknown", "unknown", "unknown", System.currentTimeMillis());
    }

    public WorldDataBlock(String id, String sessionId, String sourceServer, String dimensionId,
                          String dimensionType, long createdAt) {
        this.id = id;
        this.sessionId = sessionId;
        this.sourceServer = sourceServer;
        this.dimensionId = dimensionId;
        this.dimensionType = dimensionType;
        this.createdAt = createdAt;
        this.observations = new ArrayList<>();
    }
}
