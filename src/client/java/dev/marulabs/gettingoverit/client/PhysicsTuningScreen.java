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
            new Spec("mouseSensitivity", "マウス感度", "ハンマー操作のマウス感度(既定:1.95)", .1, 5, .05, "%.2f"),
            new Spec("stoneFriction", "地形の摩擦の基準", "ブロック摩擦画面で個別設定していないブロック(氷系を除く)は、材質ごとの既定値がこの値に比例して変わる(既定:0.175)", 0, 2, .005, "%.3f"),
            new Spec("potGrip", "壺の底の摩擦倍率", "壺の底の摩擦を、ブロックの摩擦係数の何倍にするか(既定:4.57)", 0, 20, .01, "%.2f"),
            new Spec("headGrip", "ヘッドの摩擦倍率(低速)", "ヘッドが面に沿って｢食いつく速さの上限｣以下で動きながら当たったときの摩擦を、ブロックの摩擦係数の何倍にするか。大きいほど食いつく(既定:6)", 0, 20, .5, "%.1f"),
            new Spec("headSlip", "ヘッドの摩擦倍率(高速)", "ヘッドが面に沿って｢食いつく速さの上限｣の2倍以上で動きながら当たったときの摩擦を、ブロックの摩擦係数の何倍にするか。小さいほど滑る(既定:0.1)", 0, 20, .05, "%.2f"),
            new Spec("gripSpeed", "食いつく速さの上限", "ヘッドが面に沿ってこの速さ(ブロック/秒)以下で当たると低速の摩擦倍率、2倍以上では高速の摩擦倍率になる。大きいほど、速く振っても食いつく。個別設定していないブロック(氷系を除く)は、材質ごとの既定値がこの値に比例して変わる(既定:6.5)", .5, 40, .5, "%.1f"),
            new Spec("gravity", "重力", "重力加速度(ブロック/秒²、既定:22)", 5, 60, 1, "%.0f"),
            new Spec("airDrag", "空気抵抗", "速さが減っていく割合(1/秒、既定:0.22)", 0, 2, .01, "%.2f"),
            new Spec("bodyMass", "体の重さ", "ハンマーを1としたときの体(壺と上半身)の質量(既定:7)", 2, 20, .5, "%.1f"),
            new Spec("hammerBalance", "ハンマーの重心", "ハンマーの質量が肩からヘッドまでのどこにあるか(1でヘッド、既定:0.6)", .5, 1, .01, "%.2f"),
            new Spec("swingSpeed", "回転の最高速度", "ハンマーが回る速さの上限(度/秒、既定:1400)", 100, 3600, 10, "%.0f"),
            new Spec("swingGain", "回転の追従", "角度のずれ1ラジアンあたりの回転の速さ(ラジアン/秒、既定:75)", 1, 200, 1, "%.0f"),
            new Spec("swingSoft", "回転を弱める角度", "角度のずれがこの値(ラジアン)より小さいと、ずれに比例して追従が弱まる。大きいほど、ゆっくり合わせる(既定:0.5)", .01, 2, .01, "%.2f"),
            new Spec("swingForce", "回転の力", "回転のモーターがヘッドに掛ける力の上限(ハンマーの質量×ブロック/秒²、既定:270)", 0, 3000, 5, "%.0f"),
            new Spec("extendSpeed", "伸縮の最高速度", "ハンマーが伸び縮みする速さの上限(ブロック/秒、既定:40)", 5, 200, 1, "%.0f"),
            new Spec("extendReach", "伸縮が最高速度になる距離", "カーソルまでの距離と長さの差がこの値(ブロック)以上で最高速度になる。それより小さい差では、差の2乗に比例して遅くなる(既定:1.75)", .3, 4, .05, "%.2f"),
            new Spec("extendForce", "伸縮の力", "伸縮のモーターの力の上限(ハンマーの質量×ブロック/秒²、既定:700)", 0, 3000, 10, "%.0f"),
            new Spec("cursorSlowGain", "カーソルの移動量(低速)", "マウスが遅いときの、感度を掛けた1000カウントあたりの移動量(ブロック、既定:1.2)", 0, 10, .05, "%.2f"),
            new Spec("cursorFastGain", "カーソルの移動量(高速)", "マウスが速いときの、感度を掛けた1000カウントあたりの移動量(ブロック、既定:10)", .1, 30, .1, "%.1f"),
            new Spec("cursorGainSpeed", "移動量が最大になる速さ", "移動量が高速の値に達するマウスの速さ(感度を掛けたカウント/秒、既定:15500)。それより遅いときは、速さの2.5乗に比例して低速の値から増える", 1000, 40000, 500, "%.0f"),
            new Spec("cursorReturn", "カーソルの戻り", "カーソルがヘッドのすぐ近くにあるときに、ヘッドへ戻る強さ(1/秒、既定:7.2)", 0, 100, .1, "%.1f"),
            new Spec("cursorReturnReach", "戻りの届く距離", "カーソルがヘッドからこの距離(ブロック)離れると、戻りが約4割に弱まる。さらに離れるとほとんど戻らない(既定:1.1)", .1, 10, .05, "%.2f"),
            new Spec("cursorPin", "カーソルの固定(静止時)", "マウスを止めている間、体が動いた分のうちカーソルがその場に残る割合。1でワールドに固定、0で体と一緒に動く(既定:1)", 0, 1, .05, "%.2f"),
            new Spec("cursorPinMoving", "カーソルの固定(操作中)", "マウスを動かしている間、体が動いた分のうちカーソルがその場に残る割合。1でワールドに固定、0で体と一緒に動く(既定:1)", 0, 1, .05, "%.2f"),
            new Spec("cameraFollow", "カメラの追従", "カメラが体を追う速さ(臨界減衰の固有角振動数、1/秒、既定:8.5)。小さいほど遅れて追う。30でカメラを肩に固定する", 1, 30, .5, "%.1f"),
            new Spec("tiltRock", "壺の底の平たさ", "壺が傾いたときに、支える点が底の中央からずれる量(傾き1ラジアンあたりのブロック、既定:0.5)。小さいほど、足場の端や坂で大きく傾く", .1, 20, .05, "%.2f"),
            new Spec("tiltRighting", "壺の起き上がり", "支えが無いときに壺がまっすぐに戻る速さ(臨界減衰の固有角振動数、1/秒、既定:7.5)。大きいほど、宙で早く戻り、足場の上での傾きも小さくなる", 1, 60, .5, "%.1f"));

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
        int btnGap = 5;
        int btnW = Math.min(102, (width - 24 - btnGap * 3) / 4);
        int totalBtnW = btnW * 4 + btnGap * 3;
        int startBtnX = (width - totalBtnW) / 2;

        addRenderableWidget(Button.builder(Component.literal("初期値に戻す"), b -> {
            PhysicsConfigStore.reset();
            copiedNotice = false;
            for (ParamSlider slider : sliders) slider.syncFromStore();
        }).bounds(startBtnX, btnY, btnW, 20).build());

        addRenderableWidget(Button.builder(Component.literal("ブロック摩擦"), b -> {
            PhysicsConfigStore.save();
            if (minecraft != null) minecraft.setScreen(new BlockSurfaceScreen(this));
        }).bounds(startBtnX + (btnW + btnGap), btnY, btnW, 20)
                .tooltip(Tooltip.create(Component.literal("バニラやMODのブロックごとに摩擦係数と食いつく速さの上限を調整します")))
                .build());

        addRenderableWidget(Button.builder(Component.literal("JSONコピー"), b -> {
            PhysicsConfigStore.save();
            if (minecraft != null) minecraft.keyboardHandler.setClipboard(PhysicsConfigStore.toJson());
            copiedNotice = true;
        }).bounds(startBtnX + (btnW + btnGap) * 2, btnY, btnW, 20).build());

        addRenderableWidget(Button.builder(Component.literal("完了"), b -> onClose())
                .bounds(startBtnX + (btnW + btnGap) * 3, btnY, btnW, 20).build());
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
