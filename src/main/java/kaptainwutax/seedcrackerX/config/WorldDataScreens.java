package kaptainwutax.seedcrackerX.config;

import kaptainwutax.seedcrackerX.SeedCracker;
import kaptainwutax.seedcrackerX.cracker.storage.StoredObservation;
import kaptainwutax.seedcrackerX.cracker.storage.WorldAnalysisContext;
import kaptainwutax.seedcrackerX.cracker.storage.WorldDataBlock;
import kaptainwutax.seedcrackerX.cracker.storage.WorldDataGroup;
import kaptainwutax.seedcrackerX.cracker.storage.WorldDataManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Screens for managing collection blocks, logical worlds, and per-observation group assignments. */
public final class WorldDataScreens {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

    private WorldDataScreens() {}

    public static Screen root(Screen parent) {
        return new Home(parent);
    }

    private static WorldDataManager manager() {
        return SeedCracker.get().getWorldDataManager();
    }

    private static String groupName(String id) {
        if (id == null) return "Sem grupo";
        return manager().getGroups().stream().filter(group -> group.id.equals(id)).map(group -> group.name).findFirst().orElse("Grupo removido");
    }

    private static String dimensionName(WorldDataBlock block) {
        return switch (block.dimensionType) {
            case "overworld" -> "Overworld";
            case "none" -> "Nether";
            case "end" -> "End";
            default -> block.dimensionType;
        };
    }

    private abstract static class Base extends Screen {
        protected final Screen parent;
        protected Base(String title, Screen parent) {
            super(Component.literal(title));
            this.parent = parent;
        }

        protected int left() { return Math.max(12, (this.width - 560) / 2); }
        protected Button button(String label, int x, int y, int width, Runnable action) {
            Button widget = Button.builder(Component.literal(label), ignored -> action.run())
                    .bounds(x, y, width, 20).build();
            this.addRenderableWidget(widget);
            return widget;
        }
        protected void info(String text, int x, int y, int width) {
            Button widget = button(text, x, y, width, () -> {});
            widget.active = false;
        }
        protected void backButton() {
            button("Voltar", left(), this.height - 30, 90,
                    () -> Minecraft.getInstance().gui.setScreen(parent));
        }

        
    }

    private static final class Home extends Base {
        Home(Screen parent) { super("Gerenciador de mundos", parent); }
        @Override protected void init() {
            int x = (this.width - 240) / 2;
            button("Blocos de coleta", x, 75, 240, () -> Minecraft.getInstance().gui.setScreen(new Blocks(this, null)));
            button("Mundos lógicos e grupos", x, 105, 240, () -> Minecraft.getInstance().gui.setScreen(new Groups(this)));
            button("Fechar", x, 145, 240, () -> Minecraft.getInstance().gui.setScreen(parent));
        }
        
    }

    private static final class Blocks extends Base {
        private final Set<String> selected = new LinkedHashSet<>();
        private String targetGroupId;
        private int page;
        Blocks(Screen parent, String targetGroupId) { super("Blocos de coleta", parent); this.targetGroupId = targetGroupId; }
        @Override protected void init() { rebuild(); }
        private void rebuild() {
            this.clearWidgets();
            int x = left();
            button("Grupo destino: " + groupName(targetGroupId), x, 48, 235, this::cycleTarget);
            button("Aplicar aos selecionados (" + selected.size() + ")", x + 245, 48, 205, this::assignSelected);
            List<WorldDataBlock> blocks = manager().getBlocks();
            int pages = Math.max(1, (blocks.size() + 5) / 6);
            page = Math.min(page, pages - 1);
            int start = page * 6;
            for (int i = start; i < Math.min(blocks.size(), start + 6); i++) {
                WorldDataBlock block = blocks.get(i);
                int row = i - start;
                int y = 72 + row * 43;
                String check = selected.contains(block.id) ? "[x] " : "[ ] ";
                String label = check + block.id.substring(0, Math.min(8, block.id.length())) + " · " + dimensionName(block)
                        + " · " + block.observations.size() + " obs.";
                button(label, x, y, 330, () -> toggle(block.id));
                button(groupName(block.defaultGroupId), x + 338, y, 135,
                        () -> Minecraft.getInstance().gui.setScreen(new BlockDetails(this, block.id)));
                info(block.sourceServer + " · " + DATE.format(Instant.ofEpochMilli(block.createdAt)), x + 4, y + 21, 470);
            }
            if (page > 0) button("‹", x, this.height - 32, 32, () -> { page--; rebuild(); });
            if (page + 1 < pages) button("›", x + 38, this.height - 32, 32, () -> { page++; rebuild(); });
            backButton();
        }
        private void toggle(String id) { if (!selected.add(id)) selected.remove(id); rebuild(); }
        private void cycleTarget() {
            List<WorldDataGroup> groups = manager().getGroups();
            List<String> ids = new ArrayList<>();
            ids.add(null);
            groups.forEach(group -> ids.add(group.id));
            int index = ids.indexOf(targetGroupId);
            targetGroupId = ids.get((index + 1) % ids.size());
            rebuild();
        }
        private void assignSelected() {
            for (String id : selected) manager().setBlockDefaultGroup(id, targetGroupId);
            selected.clear();
            rebuild();
        }
        
    }

    private static final class BlockDetails extends Base {
        private final String blockId;
        BlockDetails(Screen parent, String blockId) { super("Detalhes do bloco", parent); this.blockId = blockId; }
        @Override protected void init() {
            WorldDataBlock block = manager().getBlocks().stream().filter(item -> item.id.equals(blockId)).findFirst().orElse(null);
            if (block == null) { backButton(); return; }
            int x = left();
            info("Servidor: " + block.sourceServer, x, 48, 520);
            info("Dimensão: " + dimensionName(block) + " (" + block.dimensionId + ")", x, 74, 520);
            info("Criado: " + DATE.format(Instant.ofEpochMilli(block.createdAt)), x, 100, 520);
            info("Observações: " + block.observations.size() + " | Grupo padrão: " + groupName(block.defaultGroupId), x, 126, 520);
            button("Gerenciar estruturas e observações", x, 160, 300,
                    () -> Minecraft.getInstance().gui.setScreen(new Observations(this, blockId)));
            button("Alterar grupo padrão", x, 190, 300, () -> Minecraft.getInstance().gui.setScreen(new Blocks(this, block.defaultGroupId)));
            if (block.legacy || "unknown".equals(block.dimensionType)) {
                button("Classificar dimensão: " + dimensionName(block), x, 220, 300, () -> {
                    List<String[]> dimensions = List.of(
                            new String[]{"minecraft:overworld", "overworld"},
                            new String[]{"minecraft:the_nether", "none"},
                            new String[]{"minecraft:the_end", "end"});
                    int current = -1;
                    for (int i = 0; i < dimensions.size(); i++) if (dimensions.get(i)[0].equals(block.dimensionId)) current = i;
                    String[] next = dimensions.get((current + 1) % dimensions.size());
                    manager().setBlockDimension(blockId, next[0], next[1]);
                    Minecraft.getInstance().gui.setScreen(new BlockDetails(parent, blockId));
                });
            }
            int contextY = 255;
            for (WorldAnalysisContext context : manager().getAnalysisContexts().stream()
                    .filter(item -> item.sourceBlockIds.contains(blockId)).limit(3).toList()) {
                String seeds = context.storage.getTimeMachine().worldSeeds.stream().limit(2).map(String::valueOf).toList().toString();
                info("Context " + context.id + " | seeds " + seeds, x, contextY, 520);
                contextY += 24;
            }
            backButton();
        }
        
    }

    private static final class Groups extends Base {
        private int page;
        Groups(Screen parent) { super("Mundos e grupos", parent); }
        @Override protected void init() { rebuild(); }
        private void rebuild() {
            clearWidgets();
            int x = left();
            button("Criar mundo lógico", x, 48, 180,
                    () -> Minecraft.getInstance().gui.setScreen(new GroupName(this, null, "")));
            List<WorldDataGroup> groups = manager().getGroups();
            int pages = Math.max(1, (groups.size() + 7) / 8);
            page = Math.min(page, pages - 1);
            int start = page * 8;
            for (int i = start; i < Math.min(groups.size(), start + 8); i++) {
                WorldDataGroup group = groups.get(i);
                int y = 78 + (i - start) * 28;
                button(group.name + " · " + group.id.substring(0, Math.min(8, group.id.length())) + " · " + group.blockIds.size() + " blocos", x, y, 250,
                        () -> Minecraft.getInstance().gui.setScreen(new GroupDetails(this, group.id)));
                button("Renomear", x + 258, y, 90,
                        () -> Minecraft.getInstance().gui.setScreen(new GroupName(this, group.id, group.name)));
                button("Excluir", x + 356, y, 80, () -> { manager().deleteGroup(group.id); rebuild(); });
            }
            if (page > 0) button("‹", x, height - 32, 32, () -> { page--; rebuild(); });
            if (page + 1 < pages) button("›", x + 38, height - 32, 32, () -> { page++; rebuild(); });
            backButton();
        }
        
    }

    private static final class GroupDetails extends Base {
        private final String groupId;
        GroupDetails(Screen parent, String groupId) { super("Detalhes do mundo", parent); this.groupId = groupId; }
        @Override protected void init() {
            WorldDataGroup group = manager().getGroups().stream().filter(item -> item.id.equals(groupId)).findFirst().orElse(null);
            if (group == null) { backButton(); return; }
            int x = left();
            info("ID: " + group.id, x, 48, 520);
            info("Dimensao: " + (group.dimensionId == null ? "qualquer dimensao compativel" : group.dimensionId), x, 74, 520);
            info("Blocos: " + group.blockIds.size() + " | Contextos de analise: " + manager().getAnalysisContexts(groupId).size(), x, 100, 520);
            button("Associar blocos existentes", x, 170, 230,
                    () -> Minecraft.getInstance().gui.setScreen(new Blocks(this, groupId)));
            button("Estruturas / grupos individuais", x + 238, 170, 230,
                    () -> Minecraft.getInstance().gui.setScreen(new Observations(this, null)));
            button("Renomear", x, 199, 110,
                    () -> Minecraft.getInstance().gui.setScreen(new GroupName(this, groupId, group.name)));
            button("Excluir grupo", x + 118, 199, 120, () -> { manager().deleteGroup(groupId); Minecraft.getInstance().gui.setScreen(parent); });
            int y = 232;
            for (String blockId : group.blockIds.stream().limit(4).toList()) {
                WorldDataBlock block = manager().getBlocks().stream().filter(item -> item.id.equals(blockId)).findFirst().orElse(null);
                if (block != null) info(block.id + " | " + dimensionName(block) + " | " + block.sourceServer, x, y, 520);
                y += 24;
            }
            for (WorldAnalysisContext context : manager().getAnalysisContexts(groupId).stream().limit(2).toList()) {
                String seeds = context.storage.getTimeMachine().worldSeeds.stream().limit(2).map(String::valueOf).toList().toString();
                info("Seed context " + context.id + ": " + seeds, x, y, 520);
                y += 24;
            }
            backButton();
        }
        
    }

    private static final class Observations extends Base {
        private final String onlyBlockId;
        private final Set<String> selected = new LinkedHashSet<>();
        private String targetGroupId;
        private String typeFilter;
        private int page;
        Observations(Screen parent, String onlyBlockId) { super("Associação de observações", parent); this.onlyBlockId = onlyBlockId; }
        @Override protected void init() { rebuild(); }
        private List<ObservationRef> filtered() {
            List<ObservationRef> all = new ArrayList<>();
            for (WorldDataBlock block : manager().getBlocks()) {
                if (onlyBlockId != null && !onlyBlockId.equals(block.id)) continue;
                for (StoredObservation observation : block.observations) all.add(new ObservationRef(block, observation));
            }
            if (typeFilter == null) return all;
            return all.stream().filter(ref -> typeFilter.equals(ref.observation.type)).toList();
        }
        private void rebuild() {
            clearWidgets();
            int x = left();
            List<ObservationRef> observations = filtered();
            List<String> types = observations.stream().map(ref -> ref.observation.type).distinct().toList();
            button("Tipo: " + (typeFilter == null ? "Todos" : typeFilter), x, 48, 200, () -> {
                if (types.isEmpty()) return;
                int index = typeFilter == null ? -1 : types.indexOf(typeFilter);
                typeFilter = index + 1 >= types.size() ? null : types.get(index + 1);
                page = 0;
                rebuild();
            });
            button("Grupo destino: " + groupName(targetGroupId), x + 208, 48, 200, this::cycleTarget);
            button("Aplicar aos selecionados (" + selected.size() + ")", x + 416, 48, 160, this::assignSelected);
            int pages = Math.max(1, (observations.size() + 8) / 9);
            page = Math.min(page, pages - 1);
            int start = page * 9;
            for (int i = start; i < Math.min(observations.size(), start + 9); i++) {
                ObservationRef ref = observations.get(i);
                StoredObservation observation = ref.observation;
                int row = i - start;
                int y = 76 + row * 24;
                String selectionKey = selectionKey(ref);
                String name = (selected.contains(selectionKey) ? "[x] " : "[ ] ") + observation.type + " · "
                        + observation.chunkX + ", " + observation.chunkZ + " · " + groupName(effectiveGroup(ref));
                button(name, x, y, 440, () -> toggle(selectionKey));
                button(ref.block.id.substring(0, Math.min(7, ref.block.id.length())), x + 448, y, 90,
                        () -> Minecraft.getInstance().gui.setScreen(new BlockDetails(this, ref.block.id)));
            }
            if (page > 0) button("‹", x, height - 32, 32, () -> { page--; rebuild(); });
            if (page + 1 < pages) button("›", x + 38, height - 32, 32, () -> { page++; rebuild(); });
            backButton();
        }
        private String effectiveGroup(ObservationRef ref) {
            return ref.observation.groupId == null ? ref.block.defaultGroupId : ref.observation.groupId;
        }
        private String selectionKey(ObservationRef ref) { return ref.block.id + ":" + ref.observation.id; }
        private void toggle(String id) { if (!selected.add(id)) selected.remove(id); rebuild(); }
        private void cycleTarget() {
            List<String> ids = new ArrayList<>();
            ids.add(null);
            manager().getGroups().forEach(group -> ids.add(group.id));
            int index = ids.indexOf(targetGroupId);
            targetGroupId = ids.get((index + 1) % ids.size());
            rebuild();
        }
        private void assignSelected() {
            List<ObservationRef> refs = filtered().stream().filter(ref -> selected.contains(selectionKey(ref))).toList();
            for (ObservationRef ref : refs) manager().setObservationGroup(ref.block.id, ref.observation.id, targetGroupId);
            selected.clear();
            rebuild();
        }
        
    }

    private static final class GroupName extends Base {
        private final String groupId;
        private final String initialName;
        private EditBox nameBox;
        private String dimensionId;
        private boolean dimensionInitialized;
        GroupName(Screen parent, String groupId, String initialName) {
            super(groupId == null ? "Criar mundo lógico" : "Renomear mundo lógico", parent);
            this.groupId = groupId;
            this.initialName = initialName;
        }
        @Override protected void init() {
            this.nameBox = new EditBox(this.font, (this.width - 280) / 2, 82, 280, 22, Component.literal("Nome do grupo"));
            this.nameBox.setMaxLength(80);
            this.nameBox.setValue(initialName);
            this.addRenderableWidget(nameBox);
            if (!dimensionInitialized) {
                if (groupId != null) {
                    dimensionId = manager().getGroups().stream().filter(group -> group.id.equals(groupId))
                            .map(group -> group.dimensionId).findFirst().orElse(null);
                }
                dimensionInitialized = true;
            }
            int x = (this.width - 240) / 2;
            button("Dimensao: " + (dimensionId == null ? "qualquer" : dimensionId), x, 112, 240, () -> {
                String currentName = nameBox.getValue();
                List<String> dimensions = new ArrayList<>();
                dimensions.add(null);
                dimensions.add("minecraft:overworld");
                dimensions.add("minecraft:the_nether");
                dimensions.add("minecraft:the_end");
                int index = dimensions.indexOf(dimensionId);
                dimensionId = dimensions.get((index + 1) % dimensions.size());
                clearWidgets();
                init();
                nameBox.setValue(currentName);
            });
            button("Salvar", x, 142, 115, () -> {
                try {
                    if (groupId == null) manager().createGroup(nameBox.getValue(), dimensionId);
                    else {
                        manager().renameGroup(groupId, nameBox.getValue());
                        manager().setGroupDimension(groupId, dimensionId);
                    }
                    Minecraft.getInstance().gui.setScreen(parent);
                } catch (IllegalArgumentException ignored) {}
            });
            button("Cancelar", x + 125, 142, 115, () -> Minecraft.getInstance().gui.setScreen(parent));
        }
        
    }

    private record ObservationRef(WorldDataBlock block, StoredObservation observation) {}
}
