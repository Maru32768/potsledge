package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.PotFinish;
import dev.marulabs.potsledge.PotFinish.Surface;
import net.minecraft.util.FastColor.ARGB32;
import org.joml.Vector3f;

final class PotShading {
    private final Vector3f view, highlight;
    private final float coverage;
    private final Surface surface;
    private final int pigment;

    PotShading(PotFinish finish, Vector3f eye, float yaw, float tilt) {
        coverage = finish.coverage();
        surface = finish.material().surface;
        pigment = finish.material().rgb;
        float turn = (float) Math.toRadians(yaw);
        view = new Vector3f(eye).rotateY(turn).rotateZ(tilt);
        highlight = new Vector3f(-.62f, .72f, .31f).add(eye).normalize().rotateY(turn).rotateZ(tilt);
    }

    int color(float nx, float ny, float nz, int sector, int band) {
        float facing = Math.max(0, view.dot(nx, ny, nz));
        float reflection = Math.max(0, highlight.dot(nx, ny, nz));
        float rim = (1 - facing) * (1 - facing);
        float gloss = reflection * reflection;
        gloss *= gloss;
        gloss *= gloss;
        float base = .72f + .27f * ny + .14f * facing;
        float shine = .045f * gloss;
        if (surface != Surface.DYE) {
            float specular = gloss * gloss * gloss;
            float horizon = Math.max(0, 1 - Math.abs(ny + .08f) * 4);
            base += .4f * gloss + .38f * rim - .26f * horizon - .08f;
            shine = specular * 1.25f + .21f * rim;
            if (surface == Surface.GEM) {
                float facet = ((sector * 7 + band * 13) % 11) / 10f;
                base *= .65f + .55f * facet;
                shine *= .4f + 1.2f * facet;
            }
        }
        if (band >= 12) {
            base *= .38f;
            shine *= .24f;
        }
        int color = ARGB32.color(255, channel(ARGB32.red(pigment), base, shine),
                channel(ARGB32.green(pigment), base, shine), channel(ARGB32.blue(pigment), base, shine));
        int iron = ARGB32.lerp(Math.min(1, .35f + .35f * ny + .3f * gloss), 0xff101118, 0xff454958);
        return ARGB32.lerp(coverage, iron, color);
    }

    private static int channel(int value, float diffuse, float highlight) {
        return Math.min(255, Math.round(value * diffuse + 255 * highlight));
    }
}
