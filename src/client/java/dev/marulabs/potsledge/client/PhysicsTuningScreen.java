package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PhysicsRules;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PhysicsTuningScreen extends Screen {
    private record Spec(String name, double min, double max, double step, String format) {
    }

    // The first row is this player's own (PhysicsRules.OWN); the rest are the world's.
    private static final List<Spec> SPECS = List.of(new Spec("mouseSensitivity", .1, 5, .05, "%.2f"),
                                                    new Spec("soundVolume", 0, 100, 1, "%.0f%%"),
                                                    new Spec("stoneFriction", 0, 2, .005, "%.3f"),
                                                    new Spec("potGrip", 0, 20, .01, "%.2f"),
                                                    new Spec("headGrip", 0, 20, .5, "%.1f"),
                                                    new Spec("headSlip", 0, 20, .05, "%.2f"),
                                                    new Spec("gripSpeed", .5, 40, .5, "%.1f"),
                                                    new Spec("gravity", 5, 60, 1, "%.0f"),
                                                    new Spec("airDrag", 0, 2, .01, "%.2f"),
                                                    new Spec("bodyMass", 2, 20, .5, "%.1f"),
                                                    new Spec("hammerBalance", .5, 1, .01, "%.2f"),
                                                    new Spec("swingSpeed", 100, 3600, 10, "%.0f"),
                                                    new Spec("swingGain", 1, 200, 1, "%.0f"),
                                                    new Spec("swingSoft", .01, 2, .01, "%.2f"),
                                                    new Spec("swingForce", 0, 3000, 5, "%.0f"),
                                                    new Spec("extendSpeed", 5, 200, 1, "%.0f"),
                                                    new Spec("extendReach", .3, 4, .05, "%.2f"),
                                                    new Spec("extendForce", 0, 3000, 10, "%.0f"),
                                                    new Spec("cursorSlowGain", 0, 10, .05, "%.2f"),
                                                    new Spec("cursorFastGain", .1, 30, .1, "%.1f"),
                                                    new Spec("cursorGainSpeed", 1000, 40000, 500, "%.0f"),
                                                    new Spec("cursorReturn", 0, 100, .1, "%.1f"),
                                                    new Spec("cursorReturnReach", .1, 10, .05, "%.2f"),
                                                    new Spec("cursorPin", 0, 1, .05, "%.2f"),
                                                    new Spec("cursorPinMoving", 0, 1, .05, "%.2f"),
                                                    new Spec("cameraFollow", 1, 30, .5, "%.1f"),
                                                    new Spec("tiltRock", .1, 20, .05, "%.2f"),
                                                    new Spec("tiltRighting", 1, 60, .5, "%.1f"));

    private static final int HEADER_H = 28;
    private static final int FOOTER_H = 32;
    private static final int ROW_PITCH = 22;
    private static final int LABEL_H = 13;

    private final @Nullable Screen parent;
    private final List<ParamSlider> sliders = new ArrayList<>();
    private final List<Integer> baseYs = new ArrayList<>();
    private double scrollOffset;
    private int maxScroll;
    private boolean copiedNotice;
    private boolean releaseSeen;
    private boolean asked;
    private int seenRevision;
    private Button blockSurfacesButton;

    public PhysicsTuningScreen(@Nullable Screen parent) {
        super(text("tuning"));
        this.parent = parent;
    }

    public static MutableComponent text(String key, Object... args) {
        return Component.translatable("screen.potsledge." + key, args);
    }

    @Override
    protected void init() {
        sliders.clear();
        baseYs.clear();
        copiedNotice = false;
        if (!asked) {
            asked = true;
            PhysicsConfigStore.ask();
        }
        releaseSeen = !ClientPotController.isTuningPhysicalDown();

        int colW = Math.min(170, (width - 28) / 2);
        int leftX = width / 2 - colW - 4;
        int rightX = width / 2 + 4;
        int worldTop = LABEL_H + ROW_PITCH + LABEL_H;
        int contentH = worldTop + (SPECS.size() - 1) / 2 * ROW_PITCH;
        int viewH = Math.max(40, height - HEADER_H - FOOTER_H);
        maxScroll = Math.max(0, contentH - viewH + 6);
        scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll);

        for (int i = 0; i < SPECS.size(); i++) {
            Spec spec = SPECS.get(i);
            int x = i % 2 == 0 ? leftX : rightX;
            int y = HEADER_H + (i < 2 ? LABEL_H : worldTop + (i / 2 - 1) * ROW_PITCH);
            ParamSlider slider = new ParamSlider(x, y, colW, 19, spec);
            sliders.add(addRenderableWidget(slider));
            baseYs.add(y);
        }
        applyScrollLayout();

        int btnY = height - 25;
        int btnGap = 5;
        int btnW = Math.min(102, (width - 24 - btnGap * 3) / 4);
        int totalBtnW = btnW * 4 + btnGap * 3;
        int startBtnX = (width - totalBtnW) / 2;

        addRenderableWidget(Button.builder(text("tuning.reset"), b -> {
            PhysicsConfigStore.reset();
            copiedNotice = false;
            syncFromStore();
        })
                                  .bounds(startBtnX, btnY, btnW, 20)
                                  .build());

        blockSurfacesButton = addRenderableWidget(Button.builder(text("tuning.block_surfaces"), b -> {
            PhysicsConfigStore.save();
            if (minecraft != null) {
                minecraft.setScreen(new BlockSurfaceScreen(this));
            }
        })
                                                        .bounds(startBtnX + (btnW + btnGap), btnY, btnW, 20)
                                                        .tooltip(Tooltip.create(text("tuning.block_surfaces.tooltip")))
                                                        .build());

        addRenderableWidget(Button.builder(text("copy_json"), b -> {
            PhysicsConfigStore.save();
            if (minecraft != null) {
                minecraft.keyboardHandler.setClipboard(PhysicsConfigStore.toJson());
            }
            copiedNotice = true;
        })
                                  .bounds(startBtnX + (btnW + btnGap) * 2, btnY, btnW, 20)
                                  .build());

        addRenderableWidget(Button.builder(parent != null ? CommonComponents.GUI_BACK : CommonComponents.GUI_DONE,
                                           b -> onClose())
                                  .bounds(startBtnX + (btnW + btnGap) * 3, btnY, btnW, 20)
                                  .build());
        syncFromStore();
    }

    private void syncFromStore() {
        seenRevision = PhysicsConfigStore.revision();
        for (ParamSlider slider : sliders) {
            slider.syncFromStore();
        }
        // Its list needs the blocks around the player and the icons of a loaded world.
        blockSurfacesButton.active = minecraft.level != null;
    }

    @Override
    public void tick() {
        if (seenRevision != PhysicsConfigStore.revision()) {
            syncFromStore();
        }
    }

    private void applyScrollLayout() {
        int top = HEADER_H - 2;
        int bottom = height - FOOTER_H + 2;
        for (int i = 0; i < sliders.size(); i++) {
            ParamSlider s = sliders.get(i);
            int y = baseYs.get(i) - (int) Math.round(scrollOffset);
            s.setY(y);
            // A row reaching under the footer would take the clicks meant for its buttons.
            s.visible = y >= top && y + s.getHeight() <= bottom;
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            scrollOffset = Mth.clamp(scrollOffset - scrollY * 14.0, 0, maxScroll);
            applyScrollLayout();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (releaseSeen && ClientPotController.isTuningKey(keyCode, scanCode)) {
            ClientPotController.markTuningHeld();
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (ClientPotController.isTuningKey(keyCode, scanCode)) {
            releaseSeen = true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        PhysicsConfigStore.save();
    }

    @Override
    public boolean isPauseScreen() {
        return parent != null;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (!releaseSeen && !ClientPotController.isTuningPhysicalDown()) {
            releaseSeen = true;
        }
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 10, 0xffffff);
        drawSection(g, text("tuning.own"), 0);
        drawSection(g,
                    text(PhysicsConfigStore.canEdit() ? "tuning.world"
                            : minecraft.level == null ? "tuning.world.outside" : "tuning.world.read_only"),
                    LABEL_H + ROW_PITCH);
        if (copiedNotice) {
            g.drawCenteredString(font, text("tuning.copied"), width / 2, height - FOOTER_H - 10, 0xff98f5a4);
        }
    }

    private void drawSection(GuiGraphics g, Component label, int offset) {
        int y = HEADER_H + offset + 1 - (int) Math.round(scrollOffset);
        if (y >= HEADER_H - 6 && y < height - FOOTER_H - 8) {
            g.drawString(font,
                         label,
                         sliders.getFirst()
                                .getX(),
                         y,
                         0xffb8bcc4);
        }
    }

    private static Component format(Spec spec, double value) {
        return Component.literal(String.format(Locale.ROOT, spec.format, value));
    }

    private static final class ParamSlider extends AbstractSliderButton {
        private final Spec spec;

        ParamSlider(int x, int y, int w, int h, Spec spec) {
            super(x,
                  y,
                  w,
                  h,
                  Component.empty(),
                  toRatio(spec,
                          PhysicsConfigStore.current()
                                            .get(spec.name)));
            this.spec = spec;
            setTooltip(Tooltip.create(CommonComponents.joinLines(text("param." + spec.name
                    + ".tooltip"), text("param.default", format(spec, PhysicsParams.DEFAULT.get(spec.name))))));
            updateMessage();
        }

        private static double toRatio(Spec spec, double actual) {
            return Mth.clamp((actual - spec.min) / (spec.max - spec.min), 0.0, 1.0);
        }

        private double toActual() {
            double raw = spec.min + value * (spec.max - spec.min);
            double snapped = Math.round(raw / spec.step) * spec.step;
            return Mth.clamp(snapped, spec.min, spec.max);
        }

        void syncFromStore() {
            this.value = toRatio(spec,
                                 PhysicsConfigStore.current()
                                                   .get(spec.name));
            this.active = PhysicsRules.OWN.contains(spec.name) || PhysicsConfigStore.canEdit();
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(CommonComponents.optionNameValue(text("param." + spec.name), format(spec, toActual())));
        }

        @Override
        protected void applyValue() {
            PhysicsConfigStore.update(spec.name, toActual());
            updateMessage();
        }

        @Override
        public void onRelease(double mouseX, double mouseY) {
            super.onRelease(mouseX, mouseY);
            PhysicsConfigStore.save();
        }
    }
}
