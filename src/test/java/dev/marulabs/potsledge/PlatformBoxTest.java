package dev.marulabs.potsledge;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlatformBoxTest {
    @Test
    void allSixValuesAreBoundedEvenForUntrustedSavedData() {
        int[] values = {375, 375, 375, 25, 25, 25};
        var pixel = PlatformBox.from(values);
        assertTrue(pixel.valid());
        assertEquals(1.0 / 16,
                     pixel.shape()
                          .bounds()
                          .getXsize());
        assertTrue(new PlatformBox(396, 396, 396, 4, 4, 4).valid());
        for (int i = 0; i < 6; i++) {
            for (int invalid : new int[]{Integer.MIN_VALUE, -1, i < 3 ? 376 : 26, Integer.MAX_VALUE}) {
                var changed = values.clone();
                changed[i] = invalid;
                assertFalse(PlatformBox.from(changed)
                                       .valid());
            }
            if (i >= 3) {
                var tooSmall = values.clone();
                tooSmall[i] = 3;
                assertFalse(PlatformBox.from(tooSmall)
                                       .valid());
            }
        }
    }

    @Test
    void editorUsesAFixedLengthMessage() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        WireCompatibilityTest.verify("platform_edit",
                                     PlatformEdit.CODEC,
                                     new PlatformEdit(BlockPos.ZERO, new PlatformBox(0, 240, 375, 400, 40, 25)),
                                     "0000000000000000 0000 00f0 0177 0190 0028 0019");
    }
}
