package dev.marulabs.potsledge.physics;

import dev.marulabs.potsledge.physics.CollisionWorld.Box;
import org.jetbrains.annotations.Nullable;

import java.util.List;

import static java.lang.Math.*;

// The Minkowski sum of a trapezoid and an upright rectangle has the four axis normals and
// at most two more. A zero-thickness plate still has an entry and an exit in this expanded shape.
final class TerrainClip {
    static final double TOUCH = 1e-7;
    private static final double TIE = 1e-12;
    double nx, ny, gap, time;
    private double dx, dy, inside, exit;
    private boolean moving;
    private double seconds;
    private @Nullable Box changing;

    double separation(Box box, double left, double bottom, double right, double top) {
        moving = false;
        gap = Double.NEGATIVE_INFINITY;
        clip(box, left, bottom, right, top);
        return gap;
    }

    boolean hit(Box box, double left, double bottom, double right, double top, double du, double dv) {
        return hit(box, left, bottom, right, top, du, dv, 0);
    }

    private boolean hit(Box box,
                        double left,
                        double bottom,
                        double right,
                        double top,
                        double du,
                        double dv,
                        double duration) {
        moving = true;
        changing = duration == 0 ? null : box;
        seconds = duration;
        dx = du;
        dy = dv;
        inside = time = Double.NEGATIVE_INFINITY;
        exit = 1;
        return clip(box, left, bottom, right, top) && time >= 0 && inside < exit;
    }

    @Nullable
    Box firstHit(List<Box> terrain, double[][] shapes, double u, double v, double du, double dv) {
        return firstHit(terrain, shapes, u, v, du, dv, 0, 0);
    }

    @Nullable
    Box firstHit(List<Box> terrain,
                 double[][] shapes,
                 double u,
                 double v,
                 double du,
                 double dv,
                 double elapsed,
                 double remaining) {
        Box first = null;
        double earliest = 1, firstX = 0, firstY = 0, firstTravel = 0;
        for (double[] shape : shapes) {
            double left = u + shape[0], bottom = v + shape[1], right = u + shape[2], top = v + shape[3];
            for (Box box : terrain) {
                // After an earlier hit the terrain has already spent the same fraction of its motion.
                double travel;
                if (box.sweep() != null && remaining > 0) {
                    // A clipped face can stop, appear or vanish partway through a step. Test only
                    // its active interval and compare all hits on the original clock.
                    double start = max(elapsed,
                                       box.sweep()
                                          .from());
                    double span = min(elapsed + remaining,
                                      box.sweep()
                                         .until())
                            - start;
                    if (span <= TIE) {
                        continue;
                    }
                    double offset = (start - elapsed) / remaining;
                    double x = offset * du, y = offset * dv, fraction = span / remaining;
                    if (!hit(box.at(start),
                             left + x,
                             bottom + y,
                             right + x,
                             top + y,
                             du * fraction,
                             dv * fraction,
                             span)) {
                        continue;
                    }
                    time = offset + time * fraction;
                    travel = du * nx + dv * ny - remaining * box.normalSpeed(nx, ny);
                } else {
                    var atStart = box.at(elapsed);
                    double relativeU = du - remaining * box.velocityU(), relativeV = dv - remaining * box.velocityV();
                    if (left + min(0, relativeU) >= atStart.right() || right + max(0, relativeU) <= atStart.left()
                            || bottom + min(0, relativeV) >= atStart.top()
                            || top + max(0, relativeV) <= atStart.bottom()
                            || !hit(atStart, left, bottom, right, top, relativeU, relativeV)) {
                        continue;
                    }
                    travel = relativeU * nx + relativeV * ny;
                }
                if (first == null || time < earliest - TIE
                        || (abs(time - earliest) <= TIE && (travel < firstTravel
                                || (travel == firstTravel && precedes(box.at(elapsed + remaining * time),
                                                                      first.at(elapsed + remaining * time),
                                                                      firstX,
                                                                      firstY,
                                                                      u + du * time,
                                                                      v + dv * time))))) {
                    first = box;
                    earliest = time;
                    firstX = nx;
                    firstY = ny;
                    firstTravel = travel;
                }
            }
        }
        time = earliest;
        nx = firstX;
        ny = firstY;
        return first;
    }

    private boolean precedes(Box a, Box b, double bx, double by, double u, double v) {
        if (nx != bx || ny != by) {
            return ny > by || (ny == by && nx > bx);
        }
        return a.nearerThan(b, ny == 0, ny == 0 ? v : u);
    }

    private boolean clip(Box box, double left, double bottom, double right, double top) {
        if (!plane(left - box.sideRight(), 1, 0) || !plane(box.sideLeft() - right, -1, 0)
                || !plane(bottom - box.top(), 0, 1) || !plane(box.bottom() - top, 0, -1)) {
            return false;
        }
        double upper = box.upperGrade();
        if (upper != 0) {
            double scale = 1 / hypot(upper, 1);
            if (!plane((bottom - box.topAt(upper > 0 ? right : left)) * scale, -upper * scale, scale)) {
                return false;
            }
        }
        double lower = box.lowerGrade();
        if (lower != 0) {
            double scale = 1 / hypot(lower, 1);
            return plane((box.bottomAt(lower > 0 ? left : right) - top) * scale, lower * scale, -scale);
        }
        return true;
    }

    private boolean plane(double distance, double x, double y) {
        // At a subdivision both the incline and the new end cap meet the advancing corner.
        // Choosing the incline lets a sliding mass continue over the join.
        if (!moving) {
            if (distance >= gap - TIE) {
                gap = distance;
                nx = x;
                ny = y;
            }
            return true;
        }
        double travel = x * dx + y * dy;
        if (changing != null) {
            travel -= seconds * changing.normalSpeed(x, y);
        }
        if (distance >= -TOUCH) {
            if (distance + travel >= -TOUCH) {
                return false;
            }
            // An oblique belt can graze an end cap for a tiny fraction of a step. Require
            // overlap beyond TOUCH on every axis at once, but stop at the true entry time.
            inside = max(inside, (distance + TOUCH) / -travel);
            double entry = max(0, distance) / -travel;
            if (entry >= time - TIE) {
                time = max(time, entry);
                nx = x;
                ny = y;
            }
        } else if (travel > 0) {
            exit = min(exit, (-distance - TOUCH) / travel);
        }
        return inside < exit;
    }
}
