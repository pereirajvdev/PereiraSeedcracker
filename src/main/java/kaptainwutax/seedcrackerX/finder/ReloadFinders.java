package kaptainwutax.seedcrackerX.finder;

import kaptainwutax.seedcrackerX.finder.decorator.EndPillarsFinder;
import kaptainwutax.seedcrackerX.finder.decorator.ore.EmeraldOreFinder;
import kaptainwutax.seedcrackerX.finder.structure.*;
import kaptainwutax.seedcrackerX.util.HeightContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

public class ReloadFinders {
    private static final Object SEARCH_CONTEXT_LOCK = new Object();
    private static int loadedMinY = Integer.MIN_VALUE;
    private static int loadedMaxY = Integer.MIN_VALUE;
    public Minecraft client = Minecraft.getInstance();

    public static void reloadHeight(int minY, int maxY) {
        synchronized (SEARCH_CONTEXT_LOCK) {
            if (loadedMinY == minY && loadedMaxY == maxY) return;
            Finder.CHUNK_POSITIONS.clear();
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    for (int y = minY; y < maxY; y++) {
                        Finder.CHUNK_POSITIONS.add(new BlockPos(x, y, z));
                    }
                }
            }
            Finder.heightContext = new HeightContext(minY, maxY);

            EmeraldOreFinder.reloadSearchPositions();
            EndPillarsFinder.BedrockMarkerFinder.reloadSearchPositions();
            AbstractTempleFinder.reloadSearchPositions();
            BuriedTreasureFinder.reloadSearchPositions();
            EndCityFinder.reloadSearchPositions();
            MonumentFinder.reloadSearchPositions();
            OutpostFinder.reloadSearchPositions();
            IglooFinder.reloadSearchPositions();
            TrialChambersFinder.reloadSearchPositions();
            loadedMinY = minY;
            loadedMaxY = maxY;
        }
    }

    public static void withWorldSearchContext(net.minecraft.world.level.Level world, Runnable action) {
        synchronized (SEARCH_CONTEXT_LOCK) {
            var dimension = world.dimensionType();
            reloadHeight(dimension.minY(), dimension.minY() + dimension.logicalHeight());
            action.run();
        }
    }

    public void reload() {
        int renderdistance = client.options.renderDistance().get();

        int playerChunkX = (int) (Math.round(client.player.getX()) >> 4);
        int playerChunkZ = (int) (Math.round(client.player.getZ()) >> 4);
        for (int i = playerChunkX - renderdistance; i < playerChunkX + renderdistance; i++) {
            for (int j = playerChunkZ - renderdistance; j < playerChunkZ + renderdistance; j++) {
                FinderQueue.get().onChunkData(client.level, new ChunkPos(i, j));
            }
        }
    }
}
