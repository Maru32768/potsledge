package dev.marulabs.gettingoverit.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

public final class PhysicsTuningScreen extends Screen {
    private record Spec(String name, String label, String tooltip, double min, double max, double step, String format) {}

    private static final List<Spec> SPECS = List.of(
            new Spec("mouseSensitivity", "マウス感度", "ハンマー操作のマウス感度(既定:1.5)", .1, 2.4, .05, "%.2f"),
            new Spec("stoneFriction", "地形の摩擦", "氷以外のブロックの摩擦の強さ", 0, 20, .5, "%.1f"));

    private static final int HEADER_H = 28;
    private static final int FOOTER_H = 32;
    private static final int ROW_PITCH = 22;

    private final List<ParamSlider> sliders = new ArrayList<>();
    private final List<Integer> baseYs = new ArrayList<>();
    private double scrollOffset;
    private int maxScroll;
    private boolean copiedNotice;
    private boolean releaseSeen;

    public PhysicsTuningScreen() {
        super(Component.translatable("screen.getting-over-it-with-minecraft.tuning"));
    }

    @Override protected void init() {
        sliders.clear();
        baseYs.clear();
        copiedNotice = false;
        releaseSeen = !ClientPotController.isTuningPhysicalDown();

        int colW = Math.min(170, (width - 28) / 2);
        int leftX = width / 2 - colW - 4;
        int rightX = width / 2 + 4;
        int rows = (SPECS.size() + 1) / 2;
        int contentH = rows * ROW_PITCH;
        int viewH = Math.max(40, height - HEADER_H - FOOTER_H);
        maxScroll = Math.max(0, contentH - viewH + 6);
        scrollOffset = Mth.clamp(scrollOffset, 0, maxScroll);

        for (int i = 0; i < SPECS.size(); i++) {
            Spec spec = SPECS.get(i);
            int x = (i % 2 == 0) ? leftX : rightX;
            int y = HEADER_H + (i / 2) * ROW_PITCH;
            ParamSlider slider = new ParamSlider(x, y, colW, 19, spec);
            sliders.add(addRenderableWidget(slider));
            baseYs.add(y);
        }
        applyScrollLayout();

        int btnY = height - 25;
        int btnW = Math.min(104, (width - 32) / 3);
        int totalBtnW = btnW * 3 + 12;
        int startBtnX = (width - totalBtnW) / 2;

        addRenderableWidget(Button.builder(Component.literal("初期値に戻す"), b -> {
            PhysicsConfigStore.reset();
            copiedNotice = false;
            for (ParamSlider slider : sliders) slider.syncFromStore();
        }).bounds(startBtnX, btnY, btnW, 20).build());

        addRenderableWidget(Button.builder(Component.literal("JSONコピー"), b -> {
            PhysicsConfigStore.save();
            if (minecraft != null) minecraft.keyboardHandler.setClipboard(PhysicsConfigStore.toJson());
            copiedNotice = true;
        }).bounds(startBtnX + btnW + 6, btnY, btnW, 20).build());

        addRenderableWidget(Button.builder(Component.literal("完了"), b -> onClose())
                .bounds(startBtnX + (btnW + 6) * 2, btnY, btnW, 20).build());
    }

    private void applyScrollLayout() {
        int top = HEADER_H - 2;
        int bottom = height - FOOTER_H + 2;
        for (int i = 0; i < sliders.size(); i++) {
            ParamSlider s = sliders.get(i);
            int y = baseYs.get(i) - (int) Math.round(scrollOffset);
            s.setY(y);
            s.visible = y + s.getHeight() > top && y < bottom;
        }
    }

    @Override public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (maxScroll > 0) {
            scrollOffset = Mth.clamp(scrollOffset - scrollY * 14.0, 0, maxScroll);
            applyScrollLayout();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (releaseSeen && ClientPotController.isTuningKey(keyCode, scanCode)) {
            ClientPotController.markTuningHeld();
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (ClientPotController.isTuningKey(keyCode, scanCode)) {
            releaseSeen = true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override public void onClose() {
        PhysicsConfigStore.save();
        super.onClose();
    }

    @Override public boolean isPauseScreen() {
        return false;
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (!releaseSeen && !ClientPotController.isTuningPhysicalDown()) releaseSeen = true;
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 10, 0xffffff);
        if (copiedNotice) {
            g.drawCenteredString(font, "設定JSONをクリップボードへコピーしました", width / 2, height - FOOTER_H - 10, 0xff98f5a4);
        }
    }

    private static final class ParamSlider extends AbstractSliderButton {
        private final Spec spec;

        ParamSlider(int x, int y, int w, int h, Spec spec) {
            super(x, y, w, h, Component.empty(), toRatio(spec, PhysicsConfigStore.current().get(spec.name)));
            this.spec = spec;
            setTooltip(Tooltip.create(Component.literal(spec.tooltip)));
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
            this.value = toRatio(spec, PhysicsConfigStore.current().get(spec.name));
            updateMessage();
        }

        @Override protected void updateMessage() {
            setMessage(Component.literal(spec.label + ": " + String.format(Locale.ROOT, spec.format, toActual())));
        }

        @Override protected void applyValue() {
            PhysicsConfigStore.update(PhysicsConfigStore.current().with(spec.name, toActual()));
            updateMessage();
        }
    }
}
