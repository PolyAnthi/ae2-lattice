package dev.ae2lattice.client;

import dev.ae2lattice.LatticeConfig.Theme;

/** Opaque Lattice surfaces and semantic text colours, independent of Minecraft's formatting codes. */
public final class ThemePalette {
    public enum Surface {
        PANEL, CANVAS, CRAFT, QUEUED, SCHEDULED, AVAILABLE, DONE, STALLED,
        BUTTON, BUTTON_HOVER, SELECTED, CHIP, CHIP_HOVER, CHIP_PROBLEM, TOOLTIP, SLOT
    }

    public enum Role { TEXT, MUTED, SUCCESS, WARNING, ERROR, ACCENT }

    // Dracula: https://draculatheme.com/contribute
    // Nord: https://www.nordtheme.com/docs/colors-and-palettes/
    // Status surfaces are tinted variants; foregrounds are adjusted for readable small GUI text.
    private static final ThemePalette CLASSIC = new ThemePalette(
            new int[] { 0xC6C6C6, 0xDCDCDC, 0xA3C795, 0xD5DDB8, 0xE8E4C5, 0xDCDCDC, 0xC9C9C9, 0xE9A49C,
                    0xB8B8B8, 0xE0E0E0, 0x8CC7D5, 0x3A3F45, 0x4F5AA0, 0x7A2020, 0x19131F, 0x8B8B8B },
            new int[] { 0x303030, 0x555555, 0x245D29, 0x795000, 0x8B1818, 0x006579 },
            0x555555, 0xFFFFFF, 0xBFBFBF,
            0xECEFF4, 0xBEC6D0, 0x80DD91, 0xFFD078, 0xFF9A9A, 0x8BE9FD);
    private static final ThemePalette DRACULA = new ThemePalette(
            new int[] { 0x343746, 0x282A36, 0x304B3F, 0x454735, 0x4B4135, 0x373A4C, 0x30323E, 0x57363F,
                    0x44475A, 0x55506C, 0x554568, 0x21222C, 0x44475A, 0x572E3B, 0x21222C, 0x44475A },
            new int[] { 0xF8F8F2, 0xA8AEC9, 0x50FA7B, 0xFFB86C, 0xFF5555, 0xBD93F9 },
            0x6272A4, 0x6272A4, 0x3A3D50);
    private static final ThemePalette NORD = new ThemePalette(
            new int[] { 0x3B4252, 0x2E3440, 0x3C4B45, 0x4A4D41, 0x504B40, 0x3B4252, 0x343B49, 0x553D49,
                    0x434C5E, 0x4C566A, 0x425B6B, 0x292E39, 0x434C5E, 0x533641, 0x242933, 0x434C5E },
            new int[] { 0xECEFF4, 0xB5BFCE, 0xA3BE8C, 0xEBCB8B, 0xBF616A, 0x88C0D0 },
            0x67788F, 0x67788F, 0x414A5B);

    private final int[] surfaces;
    private final int[][] text;
    private final int border, bevel, dots;

    private ThemePalette(int[] surfaces, int[] roles, int border, int bevel, int dots, int... darkRoles) {
        if (surfaces.length != Surface.values().length || roles.length != Role.values().length
                || (darkRoles.length != 0 && darkRoles.length != roles.length)) {
            throw new IllegalArgumentException("Incomplete theme palette");
        }
        this.surfaces = surfaces.clone();
        for (int i = 0; i < surfaces.length; i++) this.surfaces[i] |= 0xFF000000;
        this.text = new int[roles.length][surfaces.length];
        for (var role : Role.values()) {
            for (var surface : Surface.values()) {
                // Classic's dark chips/tooltips need bright foregrounds too, even though its cards are light.
                int[] source = darkRoles.length != 0 && luminance(fill(surface)) < 0.179 ? darkRoles : roles;
                text[role.ordinal()][surface.ordinal()] = readable(source[role.ordinal()], fill(surface));
            }
        }
        this.border = border | 0xFF000000;
        this.bevel = bevel | 0xFF000000;
        this.dots = dots | 0xFF000000;
    }

    public static ThemePalette of(Theme theme) {
        return switch (theme) {
            case CLASSIC -> CLASSIC;
            case DRACULA -> DRACULA;
            case NORD -> NORD;
        };
    }

    public int fill(Surface surface) { return surfaces[surface.ordinal()]; }
    public int ink(Role role, Surface surface) { return text[role.ordinal()][surface.ordinal()]; }
    public int border() { return border; }
    public int bevel() { return bevel; }
    public int dots() { return dots; }

    /** Keep the palette hue when possible, adjusting towards black/white to exceed 4.5:1 contrast. */
    private static int readable(int rgb, int background) {
        int target = luminance(background) > 0.179 ? 0 : 255;
        for (int step = 0; step <= 255; step++) {
            int r = mix((rgb >> 16) & 255, target, step);
            int g = mix((rgb >> 8) & 255, target, step);
            int b = mix(rgb & 255, target, step);
            int candidate = 0xFF000000 | r << 16 | g << 8 | b;
            if (contrast(candidate, background) >= 4.6) return candidate;
        }
        return 0xFF000000 | target << 16 | target << 8 | target;
    }

    private static int mix(int from, int to, int step) { return (from * (255 - step) + to * step) / 255; }

    static double contrast(int a, int b) {
        double x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    private static double luminance(int rgb) {
        return 0.2126 * linear((rgb >> 16) & 255) + 0.7152 * linear((rgb >> 8) & 255) + 0.0722 * linear(rgb & 255);
    }

    private static double linear(int channel) {
        double v = channel / 255.0;
        return v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }
}
