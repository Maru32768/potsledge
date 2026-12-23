package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.Surface;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.TreeSet;
import java.util.function.Function;

final class BlockSurfaceCatalog {
    static final int ROW_HEIGHT = 26;

    record Entry(String id, String namespace, String modName, String displayName, boolean vanillaSlippery,
            boolean nearby, boolean missing) {
        boolean isModded() {
            return !"minecraft".equals(namespace);
        }
    }

    enum Filter {
        ALL,
        CONFIGURED,
        MODDED,
        NEARBY;

        String key() {
            return "block_surfaces.filter." + name().toLowerCase(Locale.ROOT);
        }

        Filter next() {
            return switch (this) {
                case ALL -> CONFIGURED;
                case CONFIGURED -> MODDED;
                case MODDED -> NEARBY;
                case NEARBY -> ALL;
            };
        }
    }

    enum SurfaceField {
        FRICTION("stoneFriction", 0.005),
        GRIP_SPEED("gripSpeed", 0.5);

        private final String param;
        private final double step;

        SurfaceField(String param, double step) {
            this.param = param;
            this.step = step;
        }

        String key() {
            return switch (this) {
                case FRICTION -> "block_surfaces.friction";
                case GRIP_SPEED -> "block_surfaces.grip_speed";
            };
        }

        double min() {
            return PhysicsParams.min(param);
        }

        double max() {
            return PhysicsParams.max(param);
        }

        double get(Surface surface) {
            return switch (this) {
                case FRICTION -> surface.friction();
                case GRIP_SPEED -> surface.gripSpeed();
            };
        }

        Surface with(Surface surface, double value) {
            return switch (this) {
                case FRICTION -> new Surface(value, surface.gripSpeed());
                case GRIP_SPEED -> new Surface(surface.friction(), value);
            };
        }

        double snap(double raw) {
            double clamped = Math.clamp(raw, min(), max());
            double snapped = Math.round(clamped / step) * step;
            return Math.clamp(snapped, min(), max());
        }

        double step(double current, int direction) {
            return snap(current + Integer.signum(direction) * step);
        }

        String format(double value) {
            return switch (this) {
                case FRICTION -> {
                    double rounded = Math.round(value * 1000.0) / 1000.0;
                    boolean thirdDecimal = Math.abs(rounded * 100.0 - Math.rint(rounded * 100.0)) > 1e-4;
                    yield String.format(Locale.ROOT, thirdDecimal ? "%.3f" : "%.2f", rounded);
                }
                case GRIP_SPEED -> String.format(Locale.ROOT, "%.1f", Math.round(value * 10.0) / 10.0);
            };
        }
    }

    record Preset(String key, double friction, double gripSpeed) {
    }

    static final List<Preset> PRESETS = List.of(tablePreset("block_surfaces.preset.blue_ice", "minecraft:blue_ice"),
                                                tablePreset("block_surfaces.preset.ice", "minecraft:ice"),
                                                new Preset("block_surfaces.preset.stone", 0.15, 6.0),
                                                new Preset("block_surfaces.preset.high_friction", 1.5, 8.0));

    record Rect(int x, int y, int width, int height) {
        int right() {
            return x + width;
        }

        int bottom() {
            return y + height;
        }

        boolean contains(double px, double py) {
            return px >= x && px < right() && py >= y && py < bottom();
        }
    }

    record Layout(Rect searchBox, Rect filterButton, Rect listPanel, Rect listViewport, Rect scrollbar,
            Rect detailPanel, Rect detailIcon, Rect frictionSlider, Rect frictionInput, List<Rect> presetButtons,
            Rect gripSlider, Rect gripInput, Rect resetBlockButton, Rect resetAllButton, Rect copyJsonButton,
            Rect doneButton) {
    }

    private BlockSurfaceCatalog() {
    }

    private static Preset tablePreset(String key, String blockId) {
        Surface surface = Objects.requireNonNull(Surface.DEFAULTS.get(blockId), blockId);
        return new Preset(key, surface.friction(), surface.gripSpeed());
    }

    static List<Entry> reconcileEntries(List<Entry> registryEntries,
                                        Map<String, Surface> surfaces,
                                        Function<String, String> modNameResolver) {
        var registered = new HashSet<String>();
        for (Entry entry : registryEntries) {
            registered.add(entry.id());
        }
        var result = new ArrayList<>(registryEntries);
        // Preserve entries saved for blocks from mods that are not currently loaded. Sorted, since the table's
        // own order can change from one revision of the rules to the next.
        for (String id : new TreeSet<>(surfaces.keySet())) {
            if (!registered.contains(id)) {
                String namespace = namespaceOf(id);
                result.add(new Entry(id, namespace, modNameResolver.apply(namespace), id, false, false, true));
            }
        }
        return result;
    }

    static List<Entry> filter(List<Entry> all, Filter filter, String query, Map<String, Surface> surfaces) {
        List<String> tokens = tokenize(query);
        var result = new ArrayList<Entry>();
        for (Entry entry : all) {
            if (!matchesFilter(entry, filter, surfaces)) {
                continue;
            }
            if (!matchesTokens(entry, tokens)) {
                continue;
            }
            result.add(entry);
        }
        return result;
    }

    static boolean matchesFilter(Entry entry, Filter filter, Map<String, Surface> surfaces) {
        return switch (filter) {
            case ALL -> true;
            case CONFIGURED -> surfaces.containsKey(entry.id()) || !Surface.isDefaultEntry(entry.id(), surfaces);
            case MODDED -> entry.isModded();
            case NEARBY -> entry.nearby();
        };
    }

    private static List<String> tokenize(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String normalized = query.replace('\u3000', ' ')
                                 .trim()
                                 .toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return List.of();
        }
        String[] parts = normalized.split("\\s+", -1);
        var tokens = new ArrayList<String>(parts.length);
        for (String part : parts) {
            if (!part.isEmpty()) {
                tokens.add(part);
            }
        }
        return tokens;
    }

    private static boolean matchesTokens(Entry entry, List<String> tokens) {
        if (tokens.isEmpty()) {
            return true;
        }
        String idLower = entry.id()
                              .toLowerCase(Locale.ROOT);
        String nameLower = entry.displayName()
                                .toLowerCase(Locale.ROOT);
        String modLower = entry.modName() == null ? "" : entry.modName()
                                                              .toLowerCase(Locale.ROOT);
        for (String token : tokens) {
            if (!idLower.contains(token) && !nameLower.contains(token) && !modLower.contains(token)) {
                return false;
            }
        }
        return true;
    }

    static OptionalDouble parseNumber(String raw) {
        if (raw == null) {
            return OptionalDouble.empty();
        }
        String trimmed = toAsciiDigits(raw.trim());
        if (trimmed.isEmpty()) {
            return OptionalDouble.empty();
        }
        try {
            double value = Double.parseDouble(trimmed);
            return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
        } catch (NumberFormatException ignored) {
            return OptionalDouble.empty();
        }
    }

    private static String toAsciiDigits(String text) {
        var sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '０' && c <= '９') {
                sb.append((char) ('0' + (c - '０')));
            } else if (c == '．') {
                sb.append('.');
            } else if (c == '－') {
                sb.append('-');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    static String namespaceOf(String blockId) {
        int colon = blockId.indexOf(':');
        return colon > 0 ? blockId.substring(0, colon) : "minecraft";
    }

    static Layout computeLayout(int screenWidth, int screenHeight) {
        int marginX = Math.max(8, Math.min(20, screenWidth / 32));
        int contentWidth = Math.max(240, Math.min(720, screenWidth - marginX * 2));
        int left = (screenWidth - contentWidth) / 2;

        int topBarY = 22;
        int topBarH = 20;
        int paneTop = topBarY + topBarH + 6;
        int footerH = 30;
        int paneBottom = Math.max(paneTop + 136, screenHeight - footerH);
        int paneH = paneBottom - paneTop;

        int paneGap = 8;
        int detailW = Math.clamp(Math.round(contentWidth * 0.45), 160, 290);
        int listW = Math.max(120, contentWidth - detailW - paneGap);
        detailW = contentWidth - listW - paneGap;

        int filterW = Math.min(144, Math.max(108, detailW));
        int searchW = Math.max(80, contentWidth - filterW - 6);
        var searchBox = new Rect(left, topBarY + 1, searchW, 18);
        var filterButton = new Rect(left + searchW + 6, topBarY, filterW, topBarH);

        var listPanel = new Rect(left, paneTop, listW, paneH);
        int scrollbarW = 6;
        int listPad = 4;
        var listViewport = new Rect(listPanel.x() + listPad,
                                    listPanel.y() + listPad,
                                    Math.max(40, listPanel.width() - listPad * 2 - scrollbarW - 3),
                                    Math.max(20, listPanel.height() - listPad * 2));
        var scrollbar = new Rect(listViewport.right() + 3, listViewport.y(), scrollbarW, listViewport.height());

        var detailPanel = new Rect(listPanel.right() + paneGap, paneTop, detailW, paneH);
        int pad = 6;
        int innerX = detailPanel.x() + pad;
        int innerW = Math.max(120, detailPanel.width() - pad * 2);

        boolean compact = paneH < 156;
        int rowGap = compact ? 4 : 6;
        int iconSize = compact ? 28 : 34;
        int headerH = Math.max(iconSize, 32);

        int cursorY = detailPanel.y() + pad;
        var detailIcon = new Rect(innerX, cursorY, iconSize, iconSize);
        cursorY += headerH + rowGap;

        int inputW = Math.min(48, Math.max(38, innerW / 4));
        int sliderW = Math.max(60, innerW - inputW - 4);
        int controlH = compact ? 18 : 20;

        var frictionSlider = new Rect(innerX, cursorY, sliderW, controlH);
        var frictionInput = new Rect(innerX + sliderW + 4, cursorY, inputW, controlH);
        cursorY += controlH + (compact ? 3 : 5);

        int presetCount = PRESETS.size();
        int presetGap = 3;
        int presetW = Math.max(20, (innerW - presetGap * (presetCount - 1)) / presetCount);
        int presetH = compact ? 16 : 18;
        var presetButtons = new ArrayList<Rect>(presetCount);
        int px = innerX;
        for (int i = 0; i < presetCount; i++) {
            int w = (i == presetCount - 1) ? (innerX + innerW - px) : presetW;
            presetButtons.add(new Rect(px, cursorY, w, presetH));
            px += w + presetGap;
        }
        cursorY += presetH + rowGap;

        var gripSlider = new Rect(innerX, cursorY, sliderW, controlH);
        var gripInput = new Rect(innerX + sliderW + 4, cursorY, inputW, controlH);
        cursorY += controlH + rowGap;

        int resetBtnH = Math.min(controlH, Math.max(16, detailPanel.bottom() - pad - cursorY));
        var resetBlockButton = new Rect(innerX, cursorY, innerW, resetBtnH);

        int footerY = Math.min(screenHeight - 24, paneBottom + 5);
        int btnGap = 6;
        int btnW = Math.min(128, (contentWidth - btnGap * 2) / 3);
        int totalFooterW = btnW * 3 + btnGap * 2;
        int footerStartX = (screenWidth - totalFooterW) / 2;

        var resetAllButton = new Rect(footerStartX, footerY, btnW, 20);
        var copyJsonButton = new Rect(footerStartX + btnW + btnGap, footerY, btnW, 20);
        var doneButton = new Rect(footerStartX + (btnW + btnGap) * 2, footerY, btnW, 20);

        return new Layout(searchBox,
                          filterButton,
                          listPanel,
                          listViewport,
                          scrollbar,
                          detailPanel,
                          detailIcon,
                          frictionSlider,
                          frictionInput,
                          List.copyOf(presetButtons),
                          gripSlider,
                          gripInput,
                          resetBlockButton,
                          resetAllButton,
                          copyJsonButton,
                          doneButton);
    }
}
