package dev.marulabs.potsledge;

import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public record PlatformBox(int x, int y, int z, int width, int height, int depth) {
    // One hundredth of a block and one texture pixel (1/16) must both be exact.
    public static final int UNITS = 400;
    public static final PlatformBox DEFAULT = new PlatformBox(0, 300, 0, UNITS, 100, UNITS);

    public boolean valid() {
        return fits(x, width) && fits(y, height) && fits(z, depth);
    }

    private static boolean fits(int offset, int size) {
        return offset >= 0 && size >= 4 && size <= UNITS && offset <= UNITS - size;
    }

    VoxelShape shape() {
        double scale = UNITS;
        return Shapes.box(x / scale,
                          y / scale,
                          z / scale,
                          (x + width) / scale,
                          (y + height) / scale,
                          (z + depth) / scale);
    }

    public int[] values() {
        return new int[]{x, y, z, width, height, depth};
    }

    public static PlatformBox from(int[] values) {
        return new PlatformBox(values[0], values[1], values[2], values[3], values[4], values[5]);
    }
}
