package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.CourseMotion;
import dev.marulabs.potsledge.CourseMotion.Cleats;
import dev.marulabs.potsledge.CourseMotion.Travel;
import dev.marulabs.potsledge.MotionEdit;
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
import java.util.function.IntSupplier;
import java.util.function.Supplier;

public final class MotionScreen extends Screen {
    private final MotionEdit edit;
    private final boolean travel;
    private final List<EditBox> fields = new ArrayList<>();
    private Button done;

    public MotionScreen(MotionEdit edit) {
        this(edit, edit.motion() instanceof Travel);
    }

    private MotionScreen(MotionEdit edit, boolean travel) {
        super(travel ? Component.translatable("block.potsledge.moving_platform")
                : Component.translatable("screen.potsledge.motion.cleats"));
        this.edit = edit;
        this.travel = travel;
    }

    @Override
    protected void init() {
        var previous = fields.stream()
                             .map(EditBox::getValue)
                             .toList();
        fields.clear();
        Supplier<CourseMotion> read = switch (edit.motion()) {
            case Cleats c -> {
                var spacing = field(Component.translatable("screen.potsledge.motion.spacing"), c.spacing(), 2);
                yield () -> new Cleats(spacing.getAsInt());
            }
            case Travel t -> {
                var amplitude = field(Component.translatable("screen.potsledge.motion.amplitude"), t.amplitude(), 2);
                var period = field(Component.translatable("screen.potsledge.motion.period"), t.period(), 0);
                yield () -> new Travel(amplitude.getAsInt(), period.getAsInt());
            }
        };
        int y = height / 2 + 47;
        done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> {
            var motion = read.get();
            if (motion.valid() && ClientPlayNetworking.canSend(MotionEdit.TYPE)) {
                ClientPlayNetworking.send(new MotionEdit(edit.pos(), motion));
                onClose();
            }
        })
                                         .bounds(width / 2 - 122, y, 119, 20)
                                         .build());
        addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose())
                                  .bounds(width / 2 + 3, y, 119, 20)
                                  .build());
        for (int i = 0; i < fields.size(); i++) {
            var field = fields.get(i);
            if (!previous.isEmpty()) {
                field.setValue(previous.get(i));
            }
            field.setResponder(text -> done.active = read.get()
                                                         .valid());
        }
        done.active = read.get()
                          .valid();
        setInitialFocus(fields.getFirst());
    }

    private IntSupplier field(Component label, int initial, int scale) {
        boolean fractional = scale != 0;
        int y = height / 2 - (travel ? 43 : 24) + fields.size() * 25;
        var field = addRenderableWidget(new EditBox(font, width / 2 + 44, y, 78, 18, label));
        field.setMaxLength(fractional ? 5 : 4);
        field.setFilter(text -> text.matches(fractional ? "[0-9]{0,2}(\\.[0-9]{0,2})?" : "[0-9]{0,4}"));
        field.setValue(BigDecimal.valueOf(initial, scale)
                                 .stripTrailingZeros()
                                 .toPlainString());
        fields.add(field);
        return () -> value(field, scale);
    }

    private static int value(EditBox field, int scale) {
        try {
            return new BigDecimal(field.getValue()).movePointRight(scale)
                                                   .intValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            return -1;
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, height / 2 - 70, 0xffffff);
        for (var field : fields) {
            graphics.drawString(font, field.getMessage(), width / 2 - 122, field.getY() + 5, 0xffffff);
        }
        var range = travel ? Component.translatable("screen.potsledge.motion.travel_range")
                : Component.translatable("screen.potsledge.motion.cleat_range");
        graphics.drawCenteredString(font, range, width / 2, height / 2 + 10, done.active ? 0xeeeeee : 0xff8585);
        if (travel) {
            graphics.drawCenteredString(font,
                                        Component.translatable("screen.potsledge.motion.restart"),
                                        width / 2,
                                        height / 2 + 25,
                                        0xcccccc);
        }
    }
}
