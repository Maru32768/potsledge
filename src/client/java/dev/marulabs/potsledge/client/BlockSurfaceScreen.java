package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.BlockMaterials;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.Entry;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.Filter;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.Layout;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.Preset;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.Rect;
import dev.marulabs.potsledge.client.BlockSurfaceCatalog.SurfaceField;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.Surface;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.marulabs.potsledge.client.PhysicsTuningScreen.text;

public final class BlockSurfaceScreen extends Screen {
    private static final int NEARBY_RADIUS = 4;
    private static final int PANEL_BG = 0xaa101318;
    private static final int PANEL_BORDER = 0xff3b4252;
    private static final int ROW_SELECTED_BG = 0xcc2b3c54;
    private static final int ROW_HOVER_BG = 0x88202835;
    private static final int COLOR_CUSTOM = 0xffffd466;
    private static final int COLOR_DEFAULT_TABLE = 0xff7fd4ff;
    private static final int COLOR_SLIPPERY = 0xff9ecae8;
    private static final int COLOR_GLOBAL = 0xffb8bcc4;
    private static final int COLOR_INPUT_OK = 0xffe0e0e0;
    private static final int COLOR_INPUT_INVALID = 0xffff7a7a;

    private enum EditOrigin {
        FRICTION_SLIDER,
        FRICTION_INPUT,
        GRIP_SLIDER,
        GRIP_INPUT,
        PRESET;

        static EditOrigin slider(SurfaceField field) {
            return switch (field) {
                case FRICTION -> FRICTION_SLIDER;
                case GRIP_SPEED -> GRIP_SLIDER;
            };
        }

        static EditOrigin input(SurfaceField field) {
            return switch (field) {
                case FRICTION -> FRICTION_INPUT;
                case GRIP_SPEED -> GRIP_INPUT;
            };
        }
    }

    private final @Nullable Screen parent;
    private List<Entry> registryEntries = List.of();
    private final Map<String, ItemStack> iconStacks = new HashMap<>();
    private final Map<String, BlockState> blockStates = new HashMap<>();

    private Layout layout;
    private List<Entry> filtered = List.of();
    private Filter filter = Filter.ALL;
    private String searchQuery = "";
    private @Nullable String selectedId;
    private double scrollOffset;
    private int maxScroll;
    private boolean draggingScrollbar;
    private double dragStartMouseY;
    private double dragStartScroll;

    private EditBox searchBox;
    private Button filterButton;
    private SurfaceSlider frictionSlider;
    private EditBox frictionInput;
    private SurfaceSlider gripSlider;
    private EditBox gripInput;
    private final List<Button> presetButtons = new ArrayList<>();
    private Button resetBlockButton;
    private Button resetAllButton;
    private Button copyJsonButton;
    private boolean confirmResetAll;
    private boolean copiedNotice;
    private boolean syncingControls;
    private boolean entriesBuilt;
    private boolean dirty;
    private boolean asked;
    private int seenRevision;
    private final Map<SurfaceField, String> lastInputText = new EnumMap<>(SurfaceField.class);

    public BlockSurfaceScreen(@Nullable Screen parent) {
        super(text("block_surfaces"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        if (!entriesBuilt) {
            buildEntries();
            entriesBuilt = true;
        }
        if (!asked) {
            asked = true;
            PhysicsConfigStore.ask();
        }
        layout = BlockSurfaceCatalog.computeLayout(width, height);
        presetButtons.clear();
        confirmResetAll = false;
        copiedNotice = false;

        searchBox = new EditBox(font,
                                layout.searchBox()
                                      .x(),
                                layout.searchBox()
                                      .y(),
                                layout.searchBox()
                                      .width(),
                                layout.searchBox()
                                      .height(),
                                text("block_surfaces.search"));
        searchBox.setHint(text("block_surfaces.search.hint"));
        searchBox.setMaxLength(120);
        searchBox.setValue(searchQuery);
        searchBox.setResponder(text -> {
            searchQuery = text;
            cancelConfirmResetAll();
            rebuildFiltered(true);
        });
        addRenderableWidget(searchBox);

        filterButton = addRenderableWidget(Button.builder(Component.empty(), b -> {
            filter = filter.next();
            cancelConfirmResetAll();
            rebuildFiltered(true);
        })
                                                 .bounds(layout.filterButton()
                                                               .x(),
                                                         layout.filterButton()
                                                               .y(),
                                                         layout.filterButton()
                                                               .width(),
                                                         layout.filterButton()
                                                               .height())
                                                 .build());

        PhysicsParams global = PhysicsConfigStore.current();
        frictionSlider = addRenderableWidget(new SurfaceSlider(layout.frictionSlider(),
                                                               SurfaceField.FRICTION,
                                                               text("block_surfaces.friction.tooltip",
                                                                    SurfaceField.FRICTION.format(global.stoneFriction()))));

        frictionInput = new EditBox(font,
                                    layout.frictionInput()
                                          .x(),
                                    layout.frictionInput()
                                          .y(),
                                    layout.frictionInput()
                                          .width(),
                                    layout.frictionInput()
                                          .height(),
                                    text("block_surfaces.friction"));
        frictionInput.setMaxLength(10);
        frictionInput.setResponder(raw -> onInputChanged(SurfaceField.FRICTION, raw));
        addRenderableWidget(frictionInput);

        for (int i = 0; i < BlockSurfaceCatalog.PRESETS.size(); i++) {
            Preset preset = BlockSurfaceCatalog.PRESETS.get(i);
            Rect r = layout.presetButtons()
                           .get(i);
            Button btn = Button.builder(text(preset.key()), b -> applyPreset(preset))
                               .bounds(r.x(), r.y(), r.width(), r.height())
                               .tooltip(Tooltip.create(text(preset.key() + ".tooltip",
                                                            SurfaceField.FRICTION.format(preset.friction()),
                                                            SurfaceField.GRIP_SPEED.format(preset.gripSpeed()))))
                               .build();
            presetButtons.add(addRenderableWidget(btn));
        }

        gripSlider = addRenderableWidget(new SurfaceSlider(layout.gripSlider(),
                                                           SurfaceField.GRIP_SPEED,
                                                           text("block_surfaces.grip_speed.tooltip",
                                                                SurfaceField.GRIP_SPEED.format(global.gripSpeed()))));

        gripInput = new EditBox(font,
                                layout.gripInput()
                                      .x(),
                                layout.gripInput()
                                      .y(),
                                layout.gripInput()
                                      .width(),
                                layout.gripInput()
                                      .height(),
                                text("block_surfaces.grip_speed"));
        gripInput.setMaxLength(10);
        gripInput.setResponder(raw -> onInputChanged(SurfaceField.GRIP_SPEED, raw));
        addRenderableWidget(gripInput);

        resetBlockButton = addRenderableWidget(Button.builder(text("block_surfaces.reset_block"), b -> {
            Entry selected = selectedEntry();
            if (selected == null) {
                return;
            }
            cancelConfirmResetAll();
            clearCopiedNotice();
            PhysicsConfigStore.resetSurface(selected.id());
            saveNow();
            rebuildFiltered(false);
        })
                                                     .bounds(layout.resetBlockButton()
                                                                   .x(),
                                                             layout.resetBlockButton()
                                                                   .y(),
                                                             layout.resetBlockButton()
                                                                   .width(),
                                                             layout.resetBlockButton()
                                                                   .height())
                                                     .build());

        resetAllButton = addRenderableWidget(Button.builder(text("block_surfaces.reset_all"), b -> {
            clearCopiedNotice();
            if (!confirmResetAll) {
                confirmResetAll = true;
                b.setMessage(text("block_surfaces.reset_all.confirm"));
                return;
            }
            confirmResetAll = false;
            b.setMessage(text("block_surfaces.reset_all"));
            PhysicsConfigStore.resetSurfaces();
            saveNow();
            rebuildFiltered(false);
        })
                                                   .bounds(layout.resetAllButton()
                                                                 .x(),
                                                           layout.resetAllButton()
                                                                 .y(),
                                                           layout.resetAllButton()
                                                                 .width(),
                                                           layout.resetAllButton()
                                                                 .height())
                                                   .tooltip(Tooltip.create(text("block_surfaces.reset_all.tooltip")))
                                                   .build());

        copyJsonButton = addRenderableWidget(Button.builder(text("copy_json"), b -> {
            cancelConfirmResetAll();
            saveNow();
            if (minecraft != null) {
                minecraft.keyboardHandler.setClipboard(PhysicsConfigStore.toJson());
            }
            copiedNotice = true;
            b.setMessage(text("block_surfaces.copied"));
        })
                                                   .bounds(layout.copyJsonButton()
                                                                 .x(),
                                                           layout.copyJsonButton()
                                                                 .y(),
                                                           layout.copyJsonButton()
                                                                 .width(),
                                                           layout.copyJsonButton()
                                                                 .height())
                                                   .build());

        addRenderableWidget(Button.builder(parent != null ? CommonComponents.GUI_BACK : CommonComponents.GUI_DONE,
                                           b -> onClose())
                                  .bounds(layout.doneButton()
                                                .x(),
                                          layout.doneButton()
                                                .y(),
                                          layout.doneButton()
                                                .width(),
                                          layout.doneButton()
                                                .height())
                                  .build());

        rebuildFiltered(false);
        setFocused(null);
    }

    private void buildEntries() {
        iconStacks.clear();
        blockStates.clear();

        Set<String> nearby = collectNearbyBlockIds();
        Map<String, String> modNames = new HashMap<>();
        var entries = new ArrayList<Entry>();

        for (Block block : BuiltInRegistries.BLOCK) {
            BlockState defaultState = block.defaultBlockState();
            if (defaultState.isAir()) {
                continue;
            }
            ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
            String id = key.toString();
            String namespace = key.getNamespace();
            Item item = block.asItem();
            boolean hasItem = item != Items.AIR;

            String displayName = block.getName()
                                      .getString();
            if (displayName.isBlank()) {
                displayName = id;
            }
            String modName = modNames.computeIfAbsent(namespace, BlockSurfaceScreen::resolveModName);
            boolean vanillaSlippery = block.getFriction() >= Surface.SLIPPERY_VANILLA_FRICTION;
            entries.add(new Entry(id, namespace, modName, displayName, vanillaSlippery, nearby.contains(id), false));
            blockStates.put(id, defaultState);
            if (hasItem) {
                iconStacks.put(id, new ItemStack(item));
            }
        }

        registryEntries = List.copyOf(entries);

        if (selectedId == null) {
            selectedId = pickInitialSelection(nearby);
        }
    }

    private static String resolveModName(String namespace) {
        if ("minecraft".equals(namespace)) {
            return "Minecraft";
        }
        return FabricLoader.getInstance()
                           .getModContainer(namespace)
                           .map(mod -> mod.getMetadata()
                                          .getName())
                           .orElse("");
    }

    private @Nullable String pickInitialSelection(Set<String> nearby) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && mc.level != null) {
            Block hitBlock = mc.level.getBlockState(hit.getBlockPos())
                                     .getBlock();
            String hitId = BuiltInRegistries.BLOCK.getKey(hitBlock)
                                                  .toString();
            if (findEntryById(registryEntries, hitId) != null) {
                return hitId;
            }
        }
        if (mc.player != null && mc.player.getMainHandItem()
                                          .getItem() instanceof BlockItem blockItem) {
            String heldId = BuiltInRegistries.BLOCK.getKey(blockItem.getBlock())
                                                   .toString();
            if (findEntryById(registryEntries, heldId) != null) {
                return heldId;
            }
        }
        for (Entry entry : registryEntries) {
            if (nearby.contains(entry.id())) {
                return entry.id();
            }
        }
        return registryEntries.isEmpty() ? null : registryEntries.getFirst()
                                                                 .id();
    }

    private static Set<String> collectNearbyBlockIds() {
        var ids = new HashSet<String>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return ids;
        }
        if (mc.player.getMainHandItem()
                     .getItem() instanceof BlockItem bi) {
            ids.add(BuiltInRegistries.BLOCK.getKey(bi.getBlock())
                                           .toString());
        }
        if (mc.player.getOffhandItem()
                     .getItem() instanceof BlockItem bi) {
            ids.add(BuiltInRegistries.BLOCK.getKey(bi.getBlock())
                                           .toString());
        }
        if (mc.level == null) {
            return ids;
        }
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockState state = mc.level.getBlockState(hit.getBlockPos());
            if (!state.isAir()) {
                ids.add(BuiltInRegistries.BLOCK.getKey(state.getBlock())
                                               .toString());
            }
        }
        BlockPos center = mc.player.getVehicle() != null ? mc.player.getVehicle()
                                                                    .blockPosition()
                : mc.player.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-NEARBY_RADIUS, -NEARBY_RADIUS, -NEARBY_RADIUS),
                                                   center.offset(NEARBY_RADIUS, NEARBY_RADIUS, NEARBY_RADIUS))) {
            BlockState state = mc.level.getBlockState(pos);
            if (!state.isAir()) {
                ids.add(BuiltInRegistries.BLOCK.getKey(state.getBlock())
                                               .toString());
            }
        }
        return ids;
    }

    private static @Nullable Entry findEntryById(List<Entry> list, @Nullable String id) {
        if (id == null) {
            return null;
        }
        for (Entry entry : list) {
            if (entry.id()
                     .equals(id)) {
                return entry;
            }
        }
        return null;
    }

    private @Nullable Entry selectedEntry() {
        return findEntryById(filtered, selectedId);
    }

    @Override
    public void tick() {
        if (seenRevision == PhysicsConfigStore.revision()) {
            return;
        }
        syncEditable();
        // Leaves a number alone while it is being typed.
        if (PhysicsConfigStore.canEdit() && (frictionInput.isFocused() || gripInput.isFocused())) {
            return;
        }
        double scroll = scrollOffset;
        rebuildFiltered(false);
        scrollOffset = Mth.clamp(scroll, 0, maxScroll);
    }

    private void rebuildFiltered(boolean resetScroll) {
        seenRevision = PhysicsConfigStore.revision();
        Map<String, Surface> surfaces = PhysicsConfigStore.surfaces();
        // Rebuilt from the rules each time: a row for an unloaded mod's block goes when its surface is reset
        // and comes back if the server turns the reset down.
        List<Entry> allEntries = BlockSurfaceCatalog.reconcileEntries(registryEntries,
                                                                      surfaces,
                                                                      BlockSurfaceScreen::resolveModName);
        filtered = BlockSurfaceCatalog.filter(allEntries, filter, searchQuery, surfaces);
        updateFilterButtonLabel();
        int contentH = filtered.size() * BlockSurfaceCatalog.ROW_HEIGHT;
        maxScroll = Math.max(0,
                             contentH - layout.listViewport()
                                              .height());
        if (resetScroll) {
            scrollOffset = 0;
        } else {
            scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll);
        }
        if (findEntryById(filtered, selectedId) == null) {
            selectedId = filtered.isEmpty() ? null : filtered.getFirst()
                                                             .id();
        }
        if (!resetScroll) {
            ensureSelectedVisible();
        }
        syncDetailControls();
    }

    private void updateFilterButtonLabel() {
        filterButton.setMessage(text("block_surfaces.filter.count", text(filter.key()), filtered.size()));
        filterButton.setTooltip(Tooltip.create(text("block_surfaces.filter.tooltip")));
    }

    private void ensureSelectedVisible() {
        if (selectedId == null) {
            return;
        }
        for (int i = 0; i < filtered.size(); i++) {
            if (filtered.get(i)
                        .id()
                        .equals(selectedId)) {
                int rowTop = i * BlockSurfaceCatalog.ROW_HEIGHT;
                int rowBottom = rowTop + BlockSurfaceCatalog.ROW_HEIGHT;
                int viewH = layout.listViewport()
                                  .height();
                if (rowTop < scrollOffset) {
                    scrollOffset = rowTop;
                } else if (rowBottom > scrollOffset + viewH) {
                    scrollOffset = rowBottom - viewH;
                }
                scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll);
                return;
            }
        }
    }

    private void selectEntry(Entry entry) {
        if (entry == null) {
            return;
        }
        selectedId = entry.id();
        cancelConfirmResetAll();
        ensureSelectedVisible();
        syncDetailControls();
    }

    private void cancelConfirmResetAll() {
        if (confirmResetAll) {
            confirmResetAll = false;
            if (resetAllButton != null) {
                resetAllButton.setMessage(text("block_surfaces.reset_all"));
            }
        }
    }

    private void clearCopiedNotice() {
        if (copiedNotice) {
            copiedNotice = false;
            if (copyJsonButton != null) {
                copyJsonButton.setMessage(text("copy_json"));
            }
        }
    }

    private Surface.Resolved resolveEntry(Entry entry) {
        BlockState state = blockStates.get(entry.id());
        Surface material = state == null ? Surface.BASE : BlockMaterials.of(state.getBlock());
        return Surface.resolve(entry.id(),
                               entry.vanillaSlippery(),
                               material,
                               PhysicsConfigStore.current(),
                               PhysicsConfigStore.surfaces());
    }

    private void syncDetailControls() {
        syncEditable();
        syncValues();
    }

    private void syncEditable() {
        Entry selected = selectedEntry();
        boolean canEdit = PhysicsConfigStore.canEdit();
        boolean editable = selected != null && canEdit;
        frictionSlider.active = editable;
        frictionInput.setEditable(editable);
        gripSlider.active = editable;
        gripInput.setEditable(editable);
        for (Button btn : presetButtons) {
            btn.active = editable;
        }
        resetBlockButton.active = selected != null && canEdit
                && !Surface.isDefaultEntry(selected.id(), PhysicsConfigStore.surfaces());
        resetAllButton.active = canEdit;
    }

    private SurfaceSlider slider(SurfaceField field) {
        return switch (field) {
            case FRICTION -> frictionSlider;
            case GRIP_SPEED -> gripSlider;
        };
    }

    private EditBox input(SurfaceField field) {
        return switch (field) {
            case FRICTION -> frictionInput;
            case GRIP_SPEED -> gripInput;
        };
    }

    private void syncValues() {
        syncingControls = true;
        try {
            Entry selected = selectedEntry();
            PhysicsParams global = PhysicsConfigStore.current();
            Surface shown = selected == null ? new Surface(global.stoneFriction(), global.gripSpeed())
                    : resolveEntry(selected).surface();
            for (SurfaceField field : SurfaceField.values()) {
                slider(field).setActual(field.get(shown));
                setInputText(field, selected == null ? "" : field.format(field.get(shown)));
            }
        } finally {
            syncingControls = false;
        }
    }

    private void setInputText(SurfaceField field, String text) {
        lastInputText.put(field, text);
        input(field).setValue(text);
        input(field).setTextColor(COLOR_INPUT_OK);
    }

    private void saveNow() {
        PhysicsConfigStore.save();
        dirty = false;
    }

    private void saveIfDirty() {
        if (dirty) {
            saveNow();
        }
    }

    private void applySurfaceValues(Surface values, EditOrigin origin) {
        Entry selected = selectedEntry();
        if (selected == null || !PhysicsConfigStore.canEdit()) {
            return;
        }
        cancelConfirmResetAll();
        clearCopiedNotice();
        Surface next = values.sanitized();
        PhysicsConfigStore.updateSurface(selected.id(), next);
        dirty = true;

        syncingControls = true;
        try {
            // A preset sets every control. Otherwise the one being worked keeps what the player put in it, and
            // only its twin follows.
            for (SurfaceField field : SurfaceField.values()) {
                if (origin == EditOrigin.PRESET || origin == EditOrigin.input(field)) {
                    slider(field).setActual(field.get(next));
                }
                if (origin == EditOrigin.PRESET || origin == EditOrigin.slider(field)) {
                    setInputText(field, field.format(field.get(next)));
                }
            }
            resetBlockButton.active = !Surface.isDefaultEntry(selected.id(), PhysicsConfigStore.surfaces());
        } finally {
            syncingControls = false;
        }
        updateFilterButtonLabel();
    }

    private void applyPreset(Preset preset) {
        applySurfaceValues(new Surface(preset.friction(), preset.gripSpeed()), EditOrigin.PRESET);
        saveNow();
    }

    private void onInputChanged(SurfaceField field, String raw) {
        // EditBox invokes its responder on focus/cursor clicks without changing text; ignore unchanged values.
        if (syncingControls || raw.equals(lastInputText.getOrDefault(field, ""))) {
            return;
        }
        lastInputText.put(field, raw);
        Entry selected = selectedEntry();
        if (selected == null) {
            return;
        }
        var parsed = BlockSurfaceCatalog.parseNumber(raw);
        if (parsed.isEmpty()) {
            input(field).setTextColor(COLOR_INPUT_INVALID);
            return;
        }
        double val = parsed.getAsDouble();
        input(field).setTextColor(val < field.min() || val > field.max() ? COLOR_INPUT_INVALID : COLOR_INPUT_OK);
        applySurfaceValues(field.with(resolveEntry(selected).surface(), val), EditOrigin.input(field));
    }

    private void normalizeNumberInputs() {
        Entry selected = selectedEntry();
        if (selected == null) {
            return;
        }
        Surface current = resolveEntry(selected).surface();
        syncingControls = true;
        try {
            for (SurfaceField field : SurfaceField.values()) {
                setInputText(field, field.format(field.get(current)));
            }
        } finally {
            syncingControls = false;
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (maxScroll > 0 && layout.scrollbar()
                                       .contains(mouseX, mouseY)) {
                draggingScrollbar = true;
                dragStartMouseY = mouseY;
                dragStartScroll = scrollOffset;
                scrollFromBarClick(mouseY);
                return true;
            }
            if (layout.listViewport()
                      .contains(mouseX, mouseY)) {
                int index = rowIndexAt(mouseY);
                if (index >= 0 && index < filtered.size()) {
                    normalizeNumberInputs();
                    saveIfDirty();
                    setFocused(null);
                    selectEntry(filtered.get(index));
                    return true;
                }
            }
        }
        boolean wasFrictionFocused = frictionInput != null && frictionInput.isFocused();
        boolean wasGripFocused = gripInput != null && gripInput.isFocused();
        boolean handled = super.mouseClicked(mouseX, mouseY, button);
        if (!handled) {
            setFocused(null);
            cancelConfirmResetAll();
        }
        if ((wasFrictionFocused && !frictionInput.isFocused()) || (wasGripFocused && !gripInput.isFocused())) {
            normalizeNumberInputs();
            saveIfDirty();
        }
        return handled;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingScrollbar && button == 0 && maxScroll > 0) {
            int trackH = layout.scrollbar()
                               .height();
            int thumbH = scrollbarThumbHeight();
            int travel = Math.max(1, trackH - thumbH);
            double delta = (mouseY - dragStartMouseY) / travel * maxScroll;
            scrollOffset = Mth.clamp(dragStartScroll + delta, 0, maxScroll);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && draggingScrollbar) {
            draggingScrollbar = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0 && (layout.listPanel()
                                    .contains(mouseX, mouseY)
                || !layout.detailPanel()
                          .contains(mouseX, mouseY))) {
            scrollOffset = Mth.clamp(scrollOffset - scrollY * BlockSurfaceCatalog.ROW_HEIGHT * 1.5, 0, maxScroll);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)
                && (frictionInput.isFocused() || gripInput.isFocused())) {
            normalizeNumberInputs();
            saveIfDirty();
            setFocused(null);
            return true;
        }
        boolean numericFocused = frictionInput.isFocused() || gripInput.isFocused();
        if (!numericFocused && !filtered.isEmpty()) {
            if (keyCode == GLFW.GLFW_KEY_DOWN) {
                moveSelection(1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_UP) {
                moveSelection(-1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_PAGE_DOWN) {
                int step = Math.max(1,
                                    layout.listViewport()
                                          .height() / BlockSurfaceCatalog.ROW_HEIGHT);
                moveSelection(step);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_PAGE_UP) {
                int step = Math.max(1,
                                    layout.listViewport()
                                          .height() / BlockSurfaceCatalog.ROW_HEIGHT);
                moveSelection(-step);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void moveSelection(int delta) {
        int currentIndex = 0;
        for (int i = 0; i < filtered.size(); i++) {
            if (filtered.get(i)
                        .id()
                        .equals(selectedId)) {
                currentIndex = i;
                break;
            }
        }
        int nextIndex = Mth.clamp(currentIndex + delta, 0, filtered.size() - 1);
        selectEntry(filtered.get(nextIndex));
    }

    private int rowIndexAt(double mouseY) {
        double rel = mouseY - layout.listViewport()
                                    .y()
                + scrollOffset;
        return rel < 0 ? -1 : (int) (rel / BlockSurfaceCatalog.ROW_HEIGHT);
    }

    private int scrollbarThumbHeight() {
        int trackH = layout.scrollbar()
                           .height();
        int totalH = Math.max(1, filtered.size() * BlockSurfaceCatalog.ROW_HEIGHT);
        return Mth.clamp((int) Math.round((double) trackH * layout.listViewport()
                                                                  .height() / totalH),
                         16,
                         trackH);
    }

    private void scrollFromBarClick(double mouseY) {
        int trackY = layout.scrollbar()
                           .y();
        int trackH = layout.scrollbar()
                           .height();
        int thumbH = scrollbarThumbHeight();
        int travel = Math.max(1, trackH - thumbH);
        double ratio = Mth.clamp((mouseY - trackY - thumbH * 0.5) / travel, 0.0, 1.0);
        scrollOffset = ratio * maxScroll;
        dragStartMouseY = mouseY;
        dragStartScroll = scrollOffset;
    }

    @Override
    public void removed() {
        saveIfDirty();
        super.removed();
    }

    @Override
    public void onClose() {
        saveNow();
        if (minecraft != null && parent != null) {
            minecraft.setScreen(parent);
        } else {
            super.onClose();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return parent != null && parent.isPauseScreen();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        Rect list = layout.listPanel();
        g.fill(list.x(), list.y(), list.right(), list.bottom(), PANEL_BG);
        g.renderOutline(list.x(), list.y(), list.width(), list.height(), PANEL_BORDER);
        Rect detail = layout.detailPanel();
        g.fill(detail.x(), detail.y(), detail.right(), detail.bottom(), PANEL_BG);
        g.renderOutline(detail.x(), detail.y(), detail.width(), detail.height(), PANEL_BORDER);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        g.drawCenteredString(font,
                             PhysicsConfigStore.canEdit() ? title : text("block_surfaces.read_only", title),
                             width / 2,
                             7,
                             0xffffff);
        Entry tooltipTarget = renderListPanel(g, mouseX, mouseY);
        Entry detailTooltipTarget = renderDetailHeader(g, mouseX, mouseY);

        Entry activeTooltip = tooltipTarget != null ? tooltipTarget : detailTooltipTarget;
        if (activeTooltip != null) {
            renderEntryTooltip(g, activeTooltip, mouseX, mouseY);
        }
    }

    private @Nullable Entry renderListPanel(GuiGraphics g, int mouseX, int mouseY) {
        Rect view = layout.listViewport();

        if (filtered.isEmpty()) {
            Component emptyMessage = text(switch (filter) {
                case MODDED -> searchQuery.isBlank() ? "block_surfaces.empty.no_mods" : "block_surfaces.empty.modded";
                case NEARBY -> "block_surfaces.empty.nearby";
                case CONFIGURED -> "block_surfaces.empty.configured";
                case ALL -> "block_surfaces.empty.all";
            });
            g.drawCenteredString(font,
                                 emptyMessage,
                                 view.x() + view.width() / 2,
                                 view.y() + view.height() / 2 - 4,
                                 0xff9aa0a6);
            return null;
        }

        int hoveredRow = view.contains(mouseX, mouseY) ? rowIndexAt(mouseY) : -1;
        Entry hoveredEntry = (hoveredRow >= 0 && hoveredRow < filtered.size()) ? filtered.get(hoveredRow) : null;

        int firstRow = Math.max(0, (int) (scrollOffset / BlockSurfaceCatalog.ROW_HEIGHT));
        int lastRow = Math.min(filtered.size() - 1,
                               (int) ((scrollOffset + view.height()) / BlockSurfaceCatalog.ROW_HEIGHT) + 1);

        g.enableScissor(view.x(), view.y(), view.right(), view.bottom());
        for (int i = firstRow; i <= lastRow; i++) {
            Entry entry = filtered.get(i);
            int rowY = view.y() + i * BlockSurfaceCatalog.ROW_HEIGHT - (int) Math.round(scrollOffset);
            boolean selected = entry.id()
                                    .equals(selectedId);
            boolean hovered = i == hoveredRow;

            if (selected) {
                g.fill(view.x(), rowY, view.right(), rowY + BlockSurfaceCatalog.ROW_HEIGHT - 1, ROW_SELECTED_BG);
                g.renderOutline(view.x(), rowY, view.width(), BlockSurfaceCatalog.ROW_HEIGHT - 1, 0xff6ea8fe);
            } else if (hovered) {
                g.fill(view.x(), rowY, view.right(), rowY + BlockSurfaceCatalog.ROW_HEIGHT - 1, ROW_HOVER_BG);
            }

            Surface.Resolved resolved = resolveEntry(entry);
            int valueColor = sourceColor(resolved.source());
            if (resolved.source() == Surface.Source.CUSTOM) {
                g.fill(view.x() + 1, rowY + 2, view.x() + 3, rowY + BlockSurfaceCatalog.ROW_HEIGHT - 3, COLOR_CUSTOM);
            } else if (resolved.source() == Surface.Source.DEFAULT_TABLE) {
                g.fill(view.x()
                        + 1,
                       rowY + 2,
                       view.x() + 3,
                       rowY + BlockSurfaceCatalog.ROW_HEIGHT - 3,
                       COLOR_DEFAULT_TABLE);
            }

            int iconX = view.x() + 5;
            int iconY = rowY + (BlockSurfaceCatalog.ROW_HEIGHT - 16) / 2;
            renderBlockIcon(g, entry, iconX, iconY, 1.0f);

            String frictionText = SurfaceField.FRICTION.format(resolved.surface()
                                                                       .friction());
            int valueW = font.width(frictionText);
            int valueX = view.right() - valueW - 5;
            g.drawString(font, frictionText, valueX, rowY + 8, valueColor, false);

            int textX = iconX + 20;
            int maxTextW = Math.max(24, valueX - textX - 5);
            String name = ellipsize(entry.displayName(), maxTextW);
            String idText = ellipsize(entry.id(), maxTextW);
            g.drawString(font, name, textX, rowY + 3, entry.missing() ? 0xffd08888 : 0xfff0f2f5, false);
            g.drawString(font, idText, textX, rowY + 14, entry.isModded() ? 0xff9cd6a4 : 0xff8c94a0, false);
        }
        g.disableScissor();

        if (maxScroll > 0) {
            Rect bar = layout.scrollbar();
            g.fill(bar.x(), bar.y(), bar.right(), bar.bottom(), 0x66000000);
            int thumbH = scrollbarThumbHeight();
            int thumbY = bar.y() + (int) Math.round((scrollOffset / maxScroll) * (bar.height() - thumbH));
            g.fill(bar.x(), thumbY, bar.right(), thumbY + thumbH, draggingScrollbar ? 0xffb8d4ff : 0xff7b889c);
        }

        return hoveredEntry;
    }

    private @Nullable Entry renderDetailHeader(GuiGraphics g, int mouseX, int mouseY) {
        Rect panel = layout.detailPanel();
        Entry selected = selectedEntry();
        if (selected == null) {
            g.drawCenteredString(font,
                                 text("block_surfaces.select"),
                                 panel.x() + panel.width() / 2,
                                 panel.y() + 18,
                                 0xff9aa0a6);
            return null;
        }

        Rect iconRect = layout.detailIcon();
        g.fill(iconRect.x(), iconRect.y(), iconRect.right(), iconRect.bottom(), 0xaa1d222b);
        g.renderOutline(iconRect.x(), iconRect.y(), iconRect.width(), iconRect.height(), PANEL_BORDER);
        float iconScale = (iconRect.width() - 4) / 16.0f;
        renderBlockIcon(g, selected, iconRect.x() + 2, iconRect.y() + 2, iconScale);

        int textX = iconRect.right() + 6;
        int maxTextW = Math.max(30, panel.right() - 6 - textX);
        Surface.Resolved resolved = resolveEntry(selected);

        String displayName = ellipsize(selected.displayName(), maxTextW);
        String idLine = ellipsize(selected.id(), maxTextW);
        String statusLine = ellipsize(sourceLabel(selected, resolved.source()).getString(), maxTextW);

        int lineStartY = iconRect.height() < 32 ? iconRect.y() : iconRect.y() + 1;
        g.drawString(font, displayName, textX, lineStartY, 0xffffffff, false);
        g.drawString(font, idLine, textX, lineStartY + 11, selected.isModded() ? 0xff9cd6a4 : 0xff9aa4b2, false);
        g.drawString(font, statusLine, textX, lineStartY + 22, sourceColor(resolved.source()), false);

        if (mouseX >= iconRect.x() && mouseX < panel.right() - 4 && mouseY >= iconRect.y()
                && mouseY < iconRect.bottom() + 4) {
            return selected;
        }
        return null;
    }

    private void renderEntryTooltip(GuiGraphics g, Entry entry, int mouseX, int mouseY) {
        Surface.Resolved resolved = resolveEntry(entry);
        var lines = new ArrayList<Component>();
        lines.add(Component.literal(entry.displayName()));
        lines.add(Component.literal(entry.id())
                           .withStyle(s -> s.withColor(entry.isModded() ? 0x9cd6a4 : 0x9aa4b2)));
        lines.add(text("block_surfaces.values",
                       SurfaceField.FRICTION.format(resolved.surface()
                                                            .friction()),
                       SurfaceField.GRIP_SPEED.format(resolved.surface()
                                                              .gripSpeed())).withStyle(s -> s.withColor(sourceColor(resolved.source()) & 0xffffff)));
        lines.add(text("block_surfaces.source",
                       sourceLabel(entry, resolved.source())).withStyle(s -> s.withColor(0xc8ced8)));
        g.renderComponentTooltip(font, lines, mouseX, mouseY);
    }

    private void renderBlockIcon(GuiGraphics g, Entry entry, int x, int y, float scale) {
        ItemStack stack = iconStacks.get(entry.id());
        if (stack != null && !stack.isEmpty()) {
            if (Math.abs(scale - 1.0f) < 1e-3f) {
                g.renderFakeItem(stack, x, y);
            } else {
                g.pose()
                 .pushPose();
                g.pose()
                 .translate(x, y, 0);
                g.pose()
                 .scale(scale, scale, 1.0f);
                g.renderFakeItem(stack, 0, 0);
                g.pose()
                 .popPose();
            }
            return;
        }
        BlockState state = blockStates.get(entry.id());
        if (state != null && minecraft != null) {
            TextureAtlasSprite sprite = minecraft.getBlockRenderer()
                                                 .getBlockModelShaper()
                                                 .getParticleIcon(state);
            if (sprite != null) {
                int size = Math.max(8, Math.round(16 * scale));
                g.blit(x, y, 0, size, size, sprite);
                return;
            }
        }
        int size = Math.max(12, Math.round(16 * scale));
        g.fill(x, y, x + size, y + size, 0xff2b2f38);
        g.renderOutline(x, y, size, size, 0xff626a7a);
        g.drawCenteredString(font, "?", x + size / 2, y + (size - 8) / 2, 0xffd08888);
    }

    private String ellipsize(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) {
            return text;
        }
        int ellipsisW = font.width("…");
        if (maxWidth <= ellipsisW) {
            return "";
        }
        return font.plainSubstrByWidth(text, maxWidth - ellipsisW) + "…";
    }

    private static int sourceColor(Surface.Source source) {
        return switch (source) {
            case CUSTOM -> COLOR_CUSTOM;
            case DEFAULT_TABLE -> COLOR_DEFAULT_TABLE;
            case SLIPPERY_FALLBACK -> COLOR_SLIPPERY;
            case MATERIAL_DEFAULT -> COLOR_GLOBAL;
        };
    }

    private static Component sourceLabel(Entry entry, Surface.Source source) {
        if (entry.missing() && source != Surface.Source.MATERIAL_DEFAULT
                && source != Surface.Source.SLIPPERY_FALLBACK) {
            return text("block_surfaces.source.missing");
        }
        return text(switch (source) {
            case CUSTOM -> "block_surfaces.source.custom";
            case DEFAULT_TABLE -> "block_surfaces.source.default_table";
            case SLIPPERY_FALLBACK -> "block_surfaces.source.slippery";
            case MATERIAL_DEFAULT -> "block_surfaces.source.material";
        });
    }

    private final class SurfaceSlider extends AbstractSliderButton {
        private final SurfaceField field;
        private double actual;

        SurfaceSlider(Rect rect, SurfaceField field, Component tooltip) {
            super(rect.x(), rect.y(), rect.width(), rect.height(), Component.empty(), 0.0);
            this.field = field;
            this.actual = field.min();
            setTooltip(Tooltip.create(tooltip));
            updateMessage();
        }

        void setActual(double nextActual) {
            this.actual = Mth.clamp(nextActual, field.min(), field.max());
            this.value = Mth.clamp((this.actual - field.min()) / (field.max() - field.min()), 0.0, 1.0);
            updateMessage();
        }

        private void apply(Entry selected) {
            applySurfaceValues(field.with(resolveEntry(selected).surface(), actual), EditOrigin.slider(field));
        }

        @Override
        protected void updateMessage() {
            setMessage(CommonComponents.optionNameValue(text(field.key()), Component.literal(field.format(actual))));
        }

        @Override
        protected void applyValue() {
            Entry selected = selectedEntry();
            if (selected == null) {
                return;
            }
            actual = field.snap(field.min() + value * (field.max() - field.min()));
            // Do not overwrite this.value during slider interaction so fractional key increments do not snap back.
            apply(selected);
            updateMessage();
        }

        @Override
        public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
            if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT) {
                Entry selected = selectedEntry();
                if (selected == null) {
                    return false;
                }
                double next = field.step(actual, keyCode == GLFW.GLFW_KEY_RIGHT ? 1 : -1);
                if (next == actual) {
                    return true;
                }
                setActual(next);
                apply(selected);
                saveIfDirty();
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            super.onRelease(mouseX, mouseY);
            saveIfDirty();
        }
    }
}
