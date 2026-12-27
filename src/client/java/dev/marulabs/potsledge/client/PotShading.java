package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.PotDecoration;
import dev.marulabs.potsledge.PotDecoration.Surface;
import net.minecraft.util.FastColor.ARGB32;
import org.joml.Vector3f;

final class PotShading {
    private static final int FIRST_INNER_BAND = 12;
    private final Vector3f view, highlight;
    private final float coverage;
    private final Surface surface;
    private final int pigment;

    PotShading(PotDecoration decoration, Vector3f eye, float yaw, float tilt) {
        coverage = decoration.coverage();
        surface = decoration.material().surface;
        pigment = decoration.material().rgb;
        float turn = (float) Math.toRadians(yaw);
        view = new Vector3f(eye).rotateY(turn)
                                .rotateZ(tilt);
        highlight = new Vector3f(-.62f, .72f, .31f).add(eye)
                                                   .normalize()
                                                   .rotateY(turn)
                                                   .rotateZ(tilt);
    }

    int color(float nx, float ny, float nz, int band) {
        float facing = Math.max(0, view.dot(nx, ny, nz));
        float reflection = Math.max(0, highlight.dot(nx, ny, nz));
        float rim = (1 - facing) * (1 - facing);
        float gloss = reflection * reflection;
        gloss *= gloss;
        gloss *= gloss;
        boolean inside = band >= FIRST_INNER_BAND;
        if (coverage == 0) {
            // At inventory scale the dark iron texture loses the edge of the opening.
            if (inside) {
                return 0xff101118;
            }
            float up = Math.max(0, ny);
            float light = .14f + .2f * ny + .36f * up * up + .1f * rim + .52f * gloss * gloss;
            return ARGB32.lerp(Math.clamp(light, 0, 1), 0xff0d0e14, 0xffb5c1d8);
        }
        float base = .72f + .27f * ny + .14f * facing;
        float shine = .045f * gloss;
        if (surface != Surface.DYE) {
            float specular = gloss * gloss * gloss;
            float horizon = Math.max(0, 1 - Math.abs(ny + .08f) * 4);
            base += .4f * gloss + .38f * rim - .26f * horizon - .08f;
            shine = specular * 1.25f + .21f * rim;
        }
        if (inside) {
            base *= .38f;
            shine *= .24f;
        }
        int color = ARGB32.color(255,
                                 channel(ARGB32.red(pigment), base, shine),
                                 channel(ARGB32.green(pigment), base, shine),
                                 channel(ARGB32.blue(pigment), base, shine));
        int iron = ARGB32.lerp(Math.min(1, .35f + .35f * ny + .3f * gloss), 0xff101118, 0xff454958);
        return ARGB32.lerp(coverage, iron, color);
    }

    private static int channel(int value, float diffuse, float highlight) {
        return Math.min(255, Math.round(value * diffuse + 255 * highlight));
    }
}
