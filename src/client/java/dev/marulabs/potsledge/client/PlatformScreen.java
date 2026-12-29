package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.PlatformBox;
import dev.marulabs.potsledge.PlatformEdit;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class PlatformScreen extends Screen {
    private static final List<Component> AXES = List.of(Component.translatable("screen.potsledge.platform.x"),
                                                        Component.translatable("screen.potsledge.platform.y"),
                                                        Component.translatable("screen.potsledge.platform.z"));
    private static final List<Component> ROWS = List.of(Component.translatable("screen.potsledge.platform.offset"),
                                                        Component.translatable("screen.potsledge.platform.size"));

    private final PlatformEdit edit;
    private final List<EditBox> fields = new ArrayList<>();
    private Button done;

    public PlatformScreen(PlatformEdit edit) {
        super(Component.translatable("block.potsledge.adjustable_platform"));
        this.edit = edit;
    }

    @Override
    protected void init() {
        int left = width / 2 - 136, top = height / 2 - 76;
        var previous = fields.stream()
                             .map(EditBox::getValue)
                             .toList();
        fields.clear();
        int[] values = edit.box()
                           .values();
        for (int i = 0; i < values.length; i++) {
            var label = Component.translatable("screen.potsledge.platform.field", ROWS.get(i / 3), AXES.get(i % 3));
            var field = addRenderableWidget(new EditBox(font,
                                                        left + 62 + i % 3 * 72,
                                                        top + 43 + i / 3 * 25,
                                                        64,
                                                        18,
                                                        label));
            field.setMaxLength(6);
            field.setFilter(text -> text.matches("[01]?(\\.[0-9]{0,4})?"));
            field.setValue(previous.isEmpty() ? BigDecimal.valueOf(values[i])
                                                          .divide(BigDecimal.valueOf(PlatformBox.UNITS))
                                                          .stripTrailingZeros()
                                                          .toPlainString()
                    : previous.get(i));
            fields.add(field);
        }
        done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            var box = readBox();
            if (box.valid() && ClientPlayNetworking.canSend(PlatformEdit.TYPE)) {
                ClientPlayNetworking.send(new PlatformEdit(edit.pos(), box));
                onClose();
            }
        })
                                         .bounds(left, top + 130, 133, 20)
                                         .build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                                  .bounds(left + 139, top + 130, 133, 20)
                                  .build());
        for (var field : fields) {
            field.setResponder(text -> done.active = readBox().valid());
        }
        done.active = readBox().valid();
        setInitialFocus(fields.getFirst());
    }

    private PlatformBox readBox() {
        int[] values = new int[6];
        for (int i = 0; i < values.length; i++) {
            try {
                values[i] = new BigDecimal(fields.get(i)
                                                 .getValue()).multiply(BigDecimal.valueOf(PlatformBox.UNITS))
                                                             .intValueExact();
            } catch (NumberFormatException | ArithmeticException e) {
                values[i] = -1;
            }
        }
        return PlatformBox.from(values);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        int left = width / 2 - 136, top = height / 2 - 76;
        graphics.drawCenteredString(font, title, width / 2, top, 0xffffff);
        for (int i = 0; i < AXES.size(); i++) {
            graphics.drawCenteredString(font, AXES.get(i), left + 94 + i * 72, top + 28, 0xffffff);
        }
        for (int i = 0; i < ROWS.size(); i++) {
            graphics.drawString(font, ROWS.get(i), left, top + 48 + i * 25, 0xffffff);
        }
        graphics.drawCenteredString(font,
                                    Component.translatable("screen.potsledge.platform.units"),
                                    width / 2,
                                    top + 96,
                                    0xcccccc);
        if (!done.active) {
            graphics.drawCenteredString(font,
                                        Component.translatable("screen.potsledge.platform.invalid"),
                                        width / 2,
                                        top + 110,
                                        0xff8585);
        }
    }
}
