package dev.ae2lattice.client;

import dev.ae2lattice.LatticeConfig.Theme;
import dev.ae2lattice.client.ThemePalette.Role;
import dev.ae2lattice.client.ThemePalette.Surface;
import org.junit.Test;

import static org.junit.Assert.*;

public class ThemePaletteTest {
    @Test
    public void textMeetsMinimumContrastOnEverySurfaceIncludingHoveredAndSelectedStates() {
        for (var name : Theme.values()) {
            var palette = ThemePalette.of(name);
            for (var surface : Surface.values()) {
                for (var role : Role.values()) {
                    int foreground = palette.ink(role, surface), background = palette.fill(surface);
                    String pair = name + " " + surface + " " + role;
                    assertEquals(pair + " opaque background", 255, background >>> 24);
                    assertEquals(pair + " opaque text", 255, foreground >>> 24);
                    assertTrue(pair, contrast(foreground, background) >= 4.5);
                }
            }
        }
    }

    @Test
    public void classicTodoTextFixesTheMinecraftGoldRegression() {
        var palette = ThemePalette.of(Theme.CLASSIC);
        for (var surface : new Surface[] { Surface.CRAFT, Surface.QUEUED, Surface.SCHEDULED, Surface.AVAILABLE }) {
            int bg = palette.fill(surface);
            assertTrue("Old gold is unreadable on " + surface, contrast(0xFFAA00, bg) < 4.5);
            int amber = palette.ink(Role.WARNING, surface);
            assertTrue(contrast(amber, bg) >= 4.5);
            assertTrue("Keep the amber hue", ((amber >> 16) & 255) > ((amber >> 8) & 255));
            assertTrue("Keep the amber hue", ((amber >> 8) & 255) > (amber & 255));
        }
    }

    @Test
    public void darkThemesPreserveTheirRecognisablePaletteColours() {
        var dracula = ThemePalette.of(Theme.DRACULA);
        assertEquals(0xFF282A36, dracula.fill(Surface.CANVAS));
        assertEquals(0xFFF8F8F2, dracula.ink(Role.TEXT, Surface.CANVAS));
        assertEquals(0xFFBD93F9, dracula.ink(Role.ACCENT, Surface.CANVAS));
        var nord = ThemePalette.of(Theme.NORD);
        assertEquals(0xFF2E3440, nord.fill(Surface.CANVAS));
        assertEquals(0xFFECEFF4, nord.ink(Role.TEXT, Surface.CANVAS));
    }

    // Independent WCAG reference calculation: tests the final opaque colours used by the renderer.
    private static double contrast(int foreground, int background) {
        double a = luminance(foreground), b = luminance(background);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }

    private static double luminance(int rgb) {
        double[] weight = { 0.2126, 0.7152, 0.0722 };
        double result = 0;
        for (int channel = 0; channel < 3; channel++) {
            double value = ((rgb >> (16 - 8 * channel)) & 255) / 255.0;
            result += weight[channel] * (value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4));
        }
        return result;
    }
}
