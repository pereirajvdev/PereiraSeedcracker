package kaptainwutax.seedcrackerX.cracker.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.seedfinding.mcbiome.biome.Biome;
import com.seedfinding.mcbiome.biome.Biomes;
import com.seedfinding.mcfeature.Feature;
import com.seedfinding.mcfeature.decorator.DesertWell;
import com.seedfinding.mcfeature.decorator.EndGateway;
import com.seedfinding.mcfeature.structure.RegionStructure;
import com.seedfinding.mcfeature.structure.Structure;
import kaptainwutax.seedcrackerX.Features;
import kaptainwutax.seedcrackerX.cracker.BiomeData;
import kaptainwutax.seedcrackerX.cracker.HashedSeedData;
import kaptainwutax.seedcrackerX.cracker.PillarData;
import kaptainwutax.seedcrackerX.cracker.decorator.DeepDungeon;
import kaptainwutax.seedcrackerX.cracker.decorator.Dungeon;
import kaptainwutax.seedcrackerX.cracker.decorator.EmeraldOre;
import kaptainwutax.seedcrackerX.cracker.decorator.FullFungusData;
import kaptainwutax.seedcrackerX.cracker.decorator.WarpedFungus;
import kaptainwutax.seedcrackerX.util.HeightContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Converts runtime observation types to stable JSON records and restores them without solver state. */
public final class WorldDataCodec {
    private static final Logger LOGGER = LoggerFactory.getLogger("worldDataCodec");
    private static final Gson GSON = new GsonBuilder().create();

    private WorldDataCodec() {}

    public static synchronized void capture(WorldDataBlock block, DataStorage storage) {
        Map<String, String> groupAssignments = new HashMap<>();
        for (StoredObservation old : block.observations) {
            if (old != null && old.id != null && old.groupId != null) groupAssignments.put(old.id, old.groupId);
        }

        List<StoredObservation> snapshot = new ArrayList<>();
        for (DataStorage.Entry<Feature.Data<?>> entry : storage.snapshotBaseData()) {
            StoredObservation observation = encodeFeature(entry.data, block.dimensionId);
            if (observation != null) snapshot.add(observation);
        }
        for (DataStorage.Entry<BiomeData> entry : storage.snapshotBiomeData()) {
            BiomeData data = entry.data;
            String id = "biome:" + data.biome.getName() + ":" + data.x + ":" + data.z;
            JsonObject payload = new JsonObject();
            payload.addProperty("biome", data.biome.getName());
            payload.addProperty("x", data.x);
            payload.addProperty("z", data.z);
            snapshot.add(new StoredObservation(id, "biome", data.biome.getName(), block.dimensionId,
                    data.x, data.z, null, payload));
        }
        if (storage.pillarData != null) {
            JsonObject payload = new JsonObject();
            payload.add("heights", GSON.toJsonTree(storage.pillarData.getHeights()));
            snapshot.add(new StoredObservation("pillar:dragon", "pillar", "end_pillars", block.dimensionId,
                    0, 0, null, payload));
        }
        if (storage.hashedSeedData != null) {
            JsonObject payload = new JsonObject();
            payload.addProperty("hash", storage.hashedSeedData.getHashedSeed());
            snapshot.add(new StoredObservation("hash:world", "hashed_seed", "world_seed_hash", block.dimensionId,
                    0, 0, null, payload));
        }
        for (StoredObservation observation : snapshot) observation.groupId = groupAssignments.get(observation.id);
        block.observations = snapshot;
    }

    public static void restore(WorldDataBlock block, DataStorage storage) {
        for (StoredObservation observation : block.observations) {
            restoreObservation(observation, storage, block.id);
        }
    }

    public static void restoreObservation(StoredObservation observation, DataStorage storage) {
        restoreObservation(observation, storage, "analysis");
    }

    private static void restoreObservation(StoredObservation observation, DataStorage storage, String ownerId) {
        try {
            if (observation == null || observation.kind == null || observation.payload == null) return;
            switch (observation.kind) {
                case "feature" -> {
                    Feature.Data<?> data = decodeFeature(observation);
                    if (data != null) storage.restoreBaseData(data);
                }
                case "biome" -> {
                    Biome biome = biome(observation.payload.get("biome").getAsString());
                    if (biome != null) storage.restoreBiomeData(new BiomeData(biome,
                            observation.payload.get("x").getAsInt(), observation.payload.get("z").getAsInt()));
                }
                case "pillar" -> storage.restorePillarData(new PillarData(
                        GSON.fromJson(observation.payload.get("heights"), IntegerArrayList.class)));
                case "hashed_seed" -> storage.restoreHashedSeedData(new HashedSeedData(
                        observation.payload.get("hash").getAsLong()));
                default -> LOGGER.warn("Unknown observation kind '{}' in {}", observation.kind, ownerId);
            }
        } catch (RuntimeException e) {
            LOGGER.error("Could not restore observation {} from {}; source record remains intact", observation.id, ownerId, e);
        }
    }

    public static boolean isDimensionCompatible(WorldDataBlock block, StoredObservation observation) {
        if (observation.kind == null) return false;
        String dimension = block.dimensionType;
        if ("pillar".equals(observation.kind)) return "end".equals(dimension);
        if ("biome".equals(observation.kind)) return "overworld".equals(dimension);
        if (!"feature".equals(observation.kind)) return true;
        String type = observation.type;
        if ("WarpedFungus".equals(type)) return "none".equals(dimension);
        if ("EndCity".equals(type) || "EndGateway".equals(type)) return "end".equals(dimension);
        return "overworld".equals(dimension);
    }

    private static StoredObservation encodeFeature(Feature.Data<?> data, String dimensionId) {
        String type = data.feature.getClass().getSimpleName();
        JsonObject payload = new JsonObject();
        payload.addProperty("featureClass", type);
        payload.addProperty("chunkX", data.chunkX);
        payload.addProperty("chunkZ", data.chunkZ);
        if (data instanceof DesertWell.Data well) {
            payload.addProperty("blockX", well.blockX);
            payload.addProperty("blockZ", well.blockZ);
        } else if (data instanceof EndGateway.Data gateway) {
            payload.addProperty("blockX", gateway.blockX);
            payload.addProperty("blockZ", gateway.blockZ);
            payload.addProperty("height", gateway.height);
        } else if (data instanceof Dungeon.Data dungeon) {
            payload.addProperty("blockX", dungeon.blockX);
            payload.addProperty("blockZ", dungeon.blockZ);
            payload.addProperty("blockY", dungeon.getBlockY());
            payload.addProperty("sizeX", dungeon.size.getX());
            payload.addProperty("sizeY", dungeon.size.getY());
            payload.addProperty("sizeZ", dungeon.size.getZ());
            payload.add("floorCalls", dungeon.floorCalls == null ? null : GSON.toJsonTree(dungeon.floorCalls));
            payload.addProperty("bottomY", dungeon.heightContext.getBottomY());
            payload.addProperty("topY", dungeon.heightContext.getTopY());
            payload.addProperty("biome", dungeon.biome.getName());
        } else if (data instanceof DeepDungeon.Data deepDungeon) {
            payload.addProperty("offsetX", deepDungeon.offsetX);
            payload.addProperty("offsetZ", deepDungeon.offsetZ);
            payload.addProperty("blockY", deepDungeon.blockY);
            payload.addProperty("biome", deepDungeon.biome.getName());
        } else if (data instanceof EmeraldOre.Data ore) {
            payload.addProperty("offsetX", ore.offsetX);
            payload.addProperty("offsetZ", ore.offsetZ);
            payload.addProperty("blockY", ore.blockY);
            payload.addProperty("biome", ore.biome.getName());
        } else if (data instanceof WarpedFungus.Data fungus) {
            payload.addProperty("biome", fungus.biome.getName());
            JsonArray positions = new JsonArray();
            for (BlockPos pos : fungus.posList) {
                JsonArray pair = new JsonArray();
                pair.add(pos.getX());
                pair.add(pos.getZ());
                positions.add(pair);
            }
            payload.add("positions", positions);
            FullFungusData full = fungus.fullFungi;
            payload.add("layerSizes", GSON.toJsonTree(full.layerSizes));
            payload.add("layers", GSON.toJsonTree(full.layers));
            payload.add("vines", GSON.toJsonTree(full.vines));
            payload.add("bigTrunkData", GSON.toJsonTree(full.bigtrunkData));
            payload.addProperty("estimatedData", full.estimatedData);
            payload.addProperty("big", full.big);
            payload.addProperty("height", full.height);
            payload.addProperty("vineLayerSize", full.vineLayerSize);
        }
        String payloadId = UUID.nameUUIDFromBytes(payload.toString().getBytes(StandardCharsets.UTF_8)).toString();
        String id = "feature:" + data.feature.getClass().getName() + ":" + data.chunkX + ":" + data.chunkZ + ":" + payloadId;
        return new StoredObservation(id, "feature", type, dimensionId, data.chunkX, data.chunkZ, null, payload);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Feature.Data<?> decodeFeature(StoredObservation observation) {
        JsonObject p = observation.payload;
        String type = p.get("featureClass").getAsString();
        int chunkX = p.get("chunkX").getAsInt();
        int chunkZ = p.get("chunkZ").getAsInt();
        for (RegionStructure structure : Features.STRUCTURE_TYPES) {
            if (structure.getClass().getSimpleName().equals(type)) return (Feature.Data<?>) structure.at(chunkX, chunkZ);
        }
        return switch (type) {
            case "DesertWell" -> Features.DESERT_WELL.at(p.get("blockX").getAsInt(), p.get("blockZ").getAsInt());
            case "EndGateway" -> Features.END_GATEWAY.at(p.get("blockX").getAsInt(), p.get("blockZ").getAsInt(), p.get("height").getAsInt());
            case "Dungeon" -> Features.DUNGEON.at(p.get("blockX").getAsInt(), p.get("blockY").getAsInt(),
                    p.get("blockZ").getAsInt(), new Vec3i(p.get("sizeX").getAsInt(), p.get("sizeY").getAsInt(), p.get("sizeZ").getAsInt()),
                    p.get("floorCalls") == null || p.get("floorCalls").isJsonNull() ? null : GSON.fromJson(p.get("floorCalls"), int[].class),
                    biome(p.get("biome").getAsString()), new HeightContext(p.get("bottomY").getAsInt(), p.get("topY").getAsInt()));
            case "DeepDungeon" -> Features.DEEP_DUNGEON.at((chunkX << 4) + p.get("offsetX").getAsInt(),
                    p.get("blockY").getAsInt(), (chunkZ << 4) + p.get("offsetZ").getAsInt(), biome(p.get("biome").getAsString()));
            case "EmeraldOre" -> Features.EMERALD_ORE.at((chunkX << 4) + p.get("offsetX").getAsInt(),
                    p.get("blockY").getAsInt(), (chunkZ << 4) + p.get("offsetZ").getAsInt(), biome(p.get("biome").getAsString()));
            case "WarpedFungus" -> decodeFungus(chunkX, chunkZ, p);
            default -> null;
        };
    }

    private static Feature.Data<?> decodeFungus(int chunkX, int chunkZ, JsonObject p) {
        List<BlockPos> positions = new ArrayList<>();
        for (var element : p.getAsJsonArray("positions")) {
            var pair = element.getAsJsonArray();
            positions.add(new BlockPos(pair.get(0).getAsInt(), 0, pair.get(1).getAsInt()));
        }
        FullFungusData fungus = new FullFungusData(
                GSON.fromJson(p.get("layerSizes"), IntegerArrayList.class),
                GSON.fromJson(p.get("layers"), int[][][].class),
                GSON.fromJson(p.get("vines"), IntegerArrayList.class), p.get("big").getAsBoolean(),
                p.get("height").getAsInt(), p.get("vineLayerSize").getAsInt(),
                GSON.fromJson(p.get("bigTrunkData"), IntegerArrayList.class), p.get("estimatedData").getAsInt());
        return Features.WARPED_FUNGUS.at(chunkX << 4, chunkZ << 4, biome(p.get("biome").getAsString()), positions, fungus);
    }

    private static Biome biome(String name) {
        if (name == null) return null;
        try {
            for (Field field : Biomes.class.getFields()) {
                Object value = field.get(null);
                if (value instanceof Biome biome && name.equals(biome.getName())) return biome;
            }
        } catch (IllegalAccessException e) {
            LOGGER.error("Could not resolve biome {}", name, e);
        }
        return null;
    }

    private static final class IntegerArrayList extends ArrayList<Integer> {}
}
