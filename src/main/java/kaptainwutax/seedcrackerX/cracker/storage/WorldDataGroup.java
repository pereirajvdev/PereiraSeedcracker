package kaptainwutax.seedcrackerX.cracker.storage;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** A user-defined logical world used to explicitly select compatible data blocks. */
public final class WorldDataGroup {
    public String id;
    public String name;
    public String dimensionId;
    public long createdAt;
    public Set<String> blockIds = new LinkedHashSet<>();

    public WorldDataGroup() {
        this(UUID.randomUUID().toString(), "New group", null, System.currentTimeMillis());
    }

    public WorldDataGroup(String id, String name, String dimensionId, long createdAt) {
        this.id = id;
        this.name = name;
        this.dimensionId = dimensionId;
        this.createdAt = createdAt;
        this.blockIds = new LinkedHashSet<>();
    }
}
