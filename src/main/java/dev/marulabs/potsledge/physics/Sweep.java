package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

final class Sweep {
    static final double SKIN = 1e-4;

    record Hit(double time, int nx, int ny, double friction) {
    }

    record Contact(int nx, int ny, double friction, double depth) {
    }

    static List<Contact> contacts(List<Box> terrain, double x, double y, double w, double h) {
        var list = new ArrayList<Contact>(4);
        for (Box b : terrain) {
            double ox = Math.min(x + w, b.right()) - Math.max(x - w, b.left());
            double oy = Math.min(y + h, b.top()) - Math.max(y - h, b.bottom());
            if (ox < -SKIN || oy < -SKIN) {
                continue;
            }
            if (ox <= 2 * SKIN && oy <= 2 * SKIN) {
                continue;
            }
            double dLeft = (x + w) - b.left();
            double dRight = b.right() - (x - w);
            double dBottom = (y + h) - b.bottom();
            double dTop = b.top() - (y - h);
            if (oy <= ox) {
                int ny = dTop <= dBottom ? 1 : -1;
                addUnique(list, 0, ny, b.friction(), Math.max(0, oy));
            } else {
                int nx = dLeft <= dRight ? -1 : 1;
                addUnique(list, nx, 0, b.friction(), Math.max(0, ox));
            }
        }
        return list;
    }

    private static void addUnique(List<Contact> list, int nx, int ny, double friction, double depth) {
        for (int i = 0; i < list.size(); i++) {
            Contact c = list.get(i);
            if (c.nx == nx && c.ny == ny) {
                if (friction > c.friction || depth > c.depth) {
                    list.set(i, new Contact(nx, ny, Math.max(friction, c.friction), Math.max(depth, c.depth)));
                }
                return;
            }
        }
        list.add(new Contact(nx, ny, friction, depth));
    }

    static @Nullable Hit first(List<Box> terrain, double x, double y, double dx, double dy, double w, double h) {
        Hit hit = null;
        for (Box b : terrain) {
            double left = b.left() - w - x, right = b.right() + w - x;
            double bottom = b.bottom() - h - y, top = b.top() + h - y;
            if (left < -1e-9 && right > 1e-9 && bottom < -1e-9 && top > 1e-9) {
                double dLeft = -left, dRight = right, dBottom = -bottom, dTop = top;
                double minX = Math.min(dLeft, dRight), minY = Math.min(dBottom, dTop);
                int nx = minY <= minX ? 0 : (dLeft <= dRight ? -1 : 1);
                int ny = minY <= minX ? (dTop <= dBottom ? 1 : -1) : 0;
                if (dx * nx + dy * ny < -1e-12) {
                    return new Hit(0, nx, ny, b.friction());
                }
                continue;
            }
            if (left > Math.max(0, dx) || right < Math.min(0, dx) || bottom > Math.max(0, dy)
                    || top < Math.min(0, dy)) {
                continue;
            }
            boolean zx = Math.abs(dx) < 1e-9, zy = Math.abs(dy) < 1e-9;
            if ((zx && (left >= -1e-7 || right <= 1e-7)) || (zy && (bottom >= -1e-7 || top <= 1e-7))) {
                continue;
            }
            double tx = zx ? Double.NEGATIVE_INFINITY : (dx > 0 ? left : right) / dx;
            double ty = zy ? Double.NEGATIVE_INFINITY : (dy > 0 ? bottom : top) / dy;
            double time = Math.max(tx, ty);
            if (time == Double.NEGATIVE_INFINITY || time < -SKIN || time > 1 || (hit != null && time >= hit.time)) {
                continue;
            }
            if ((!zx && time >= (dx > 0 ? right : left) / dx) || (!zy && time >= (dy > 0 ? top : bottom) / dy)) {
                continue;
            }
            hit = new Hit(Math.max(0, time),
                          tx > ty ? (dx > 0 ? -1 : 1) : 0,
                          tx > ty ? 0 : (dy > 0 ? -1 : 1),
                          b.friction());
        }
        return hit;
    }
}
