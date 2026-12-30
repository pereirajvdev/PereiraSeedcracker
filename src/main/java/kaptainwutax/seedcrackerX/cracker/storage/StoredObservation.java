package kaptainwutax.seedcrackerX.cracker.storage;

import com.google.gson.JsonObject;

/** Durable representation of one collected observation and its optional group override. */
public final class StoredObservation {
    public String id;
    public String kind;
    public String type;
    public String dimensionId;
    public int chunkX;
    public int chunkZ;
    public String groupId;
    public JsonObject payload;

    public StoredObservation() {
        this.payload = new JsonObject();
    }

    public StoredObservation(String id, String kind, String type, String dimensionId,
                             int chunkX, int chunkZ, String groupId, JsonObject payload) {
        this.id = id;
        this.kind = kind;
        this.type = type;
        this.dimensionId = dimensionId;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.groupId = groupId;
        this.payload = payload == null ? new JsonObject() : payload;
    }
}
