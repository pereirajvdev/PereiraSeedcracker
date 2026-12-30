package kaptainwutax.seedcrackerX;

import com.mojang.logging.LogUtils;
import kaptainwutax.seedcrackerX.api.SeedCrackerAPI;
import kaptainwutax.seedcrackerX.config.Config;
import kaptainwutax.seedcrackerX.cracker.storage.DataStorage;
import kaptainwutax.seedcrackerX.cracker.storage.LegacyDataMigration;
import kaptainwutax.seedcrackerX.cracker.storage.WorldDataManager;
import kaptainwutax.seedcrackerX.cracker.storage.WorldDataRepository;
import kaptainwutax.seedcrackerX.finder.FinderQueue;
import kaptainwutax.seedcrackerX.init.ClientCommands;
import kaptainwutax.seedcrackerX.util.Database;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;

import java.util.ArrayList;

public class SeedCracker implements ModInitializer {
    public static final Logger LOGGER = LogUtils.getLogger();
    public static final ArrayList<SeedCrackerAPI> entrypoints = new ArrayList<>();
    private static SeedCracker INSTANCE;
    private static final ThreadLocal<DataStorage> DATA_CONTEXT = new ThreadLocal<>();
    private final DataStorage detachedStorage = new DataStorage();
    private WorldDataManager worldDataManager;

    public static SeedCracker get() {
        return INSTANCE;
    }

    @Override
    public void onInitialize() {
        INSTANCE = this;
        Config.load();
        Features.init(Config.get().getVersion());
        WorldDataRepository repository = new WorldDataRepository();
        LegacyDataMigration.migrate(FabricLoader.getInstance().getConfigDir(), repository);
        worldDataManager = new WorldDataManager(repository);
        FabricLoader.getInstance().getEntrypointContainers("pereiraseedcracker", SeedCrackerAPI.class).forEach(entrypoint ->
                entrypoints.add(entrypoint.getEntrypoint()));

        FinderQueue.registerEvents();

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> ClientCommands.registerCommands(dispatcher));

        Database.fetchSeeds();
    }

    public DataStorage getDataStorage() {
        DataStorage scoped = DATA_CONTEXT.get();
        if (scoped != null) return scoped;
        DataStorage active = worldDataManager == null ? null : worldDataManager.getActiveStorage();
        return active == null ? this.detachedStorage : active;
    }

    public static void withDataStorageContext(DataStorage storage, Runnable action) {
        DataStorage previous = DATA_CONTEXT.get();
        DATA_CONTEXT.set(storage);
        try {
            action.run();
        } finally {
            if (previous == null) DATA_CONTEXT.remove();
            else DATA_CONTEXT.set(previous);
        }
    }

    public WorldDataManager getWorldDataManager() {
        return worldDataManager;
    }

    public void reset() {
        SeedCracker.get().getDataStorage().clear();
        FinderQueue.get().finderControl.deleteFinders();
    }
}
