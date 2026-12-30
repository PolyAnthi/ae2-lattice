package dev.ae2lattice.client;

import static dev.ae2lattice.client.ThemePalette.Role.*;
import static dev.ae2lattice.client.ThemePalette.Surface.*;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import org.jetbrains.annotations.Nullable;

import appeng.api.client.AEKeyRendering;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AmountFormat;
import appeng.api.stacks.GenericStack;
import appeng.client.gui.me.crafting.CraftingCPUScreen;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import dev.ae2lattice.LatticeConfig;
import dev.ae2lattice.client.ThemePalette.Role;
import dev.ae2lattice.client.ThemePalette.Surface;
import dev.ae2lattice.client.TreeModel.Edge;
import dev.ae2lattice.client.TreeModel.Node;
import dev.ae2lattice.client.TreeModel.Status;
import dev.ae2lattice.net.ProviderNetwork;
import dev.ae2lattice.net.SnapshotData;
import dev.ae2lattice.net.SnapshotData.MachineInfo;
import dev.ae2lattice.net.SnapshotData.MachineState;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.datafixers.util.Either;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * Draws the Lattice tree on top of AE2's crafting status screen. AE2's screen stays open underneath,
 * so its menu keeps syncing and all of its own behaviour is untouched.
 */
public final class TreeOverlay {
    private static ThemePalette theme = ThemePalette.of(LatticeConfig.Theme.CLASSIC);

    private static int ink(Role role, Surface surface) { return theme.ink(role, surface); }
    private static int tip(Role role) { return ink(role, TOOLTIP); }

    private static Component cardLine(String text, Role role, Surface surface) {
        return Component.literal(text).withStyle(style -> style.withColor(ink(role, surface) & 0xFFFFFF));
    }

    @SubscribeEvent
    public static void onTooltipColor(net.minecraftforge.client.event.RenderTooltipEvent.Color e) {
        if (!active(Minecraft.getInstance().screen)) return;
        e.setBackgroundStart(theme.fill(TOOLTIP));
        e.setBackgroundEnd(theme.fill(TOOLTIP));
        e.setBorderStart(tip(ACCENT));
        e.setBorderEnd(theme.border());
    }

    private static boolean treeMode;
    private static WeakReference<Screen> bound = new WeakReference<>(null);
    private static Button gridWebButton;
    private static String webHint;
    private static List<Component> webTooltip = List.of();

    // camera (world units = GUI pixels at zoom 1)
    private static final TreeCamera camera = new TreeCamera();
    private static boolean needFit = true;
    private static final TreeInteraction interaction = new TreeInteraction();

    // layout rects, recomputed each frame
    private static int px0, py0, px1, py1, gx0, gy0, gx1, gy1, sideX1;
    private static int headerLeft, headerRow;
    private static final List<Hit> hits = new ArrayList<>();
    private static final List<Hit> popupHits = new ArrayList<>();
    private static final List<ChipHit> chipHits = new ArrayList<>();
    private record ChipHit(int pattern, MachineInfo machine, double x0, double y0, double x1, double y1, double moreX) {
        boolean contains(double x, double y) { return x >= x0 && x < x1 && y >= y0 && y < y1; }
    }
    private enum Popup { NONE, MACHINES, RECIPE, RAW, PROVIDERS }
    private static Popup popup = Popup.NONE;
    private static boolean quickProviders, keepProvidersOpen;
    private static int popupPattern, popupX, popupY, popupScroll, popupMaxScroll;
    private static long popupJob;
    private static Node hoveredNode;
    private static AEKey hoveredKey;
    private static int mouseX, mouseY;
    private static String notice = "";
    private static long noticeUntil;


    private record Hit(int x0, int y0, int x1, int y1, Runnable click, @Nullable List<Component> tooltip,
            @Nullable List<com.mojang.datafixers.util.Either<net.minecraft.network.chat.FormattedText,
                    net.minecraft.world.inventory.tooltip.TooltipComponent>> rich) {
        Hit(int x0, int y0, int x1, int y1, Runnable click, @Nullable List<Component> tooltip) {
            this(x0, y0, x1, y1, click, tooltip, null);
        }

        boolean contains(double x, double y) {
            return x >= x0 && x < x1 && y >= y0 && y < y1;
        }
    }

    private static final class Flyer {
        final AEKey key;
        final Edge edge;
        final long start;
        final long dur;
        final boolean pop;
        final Node node;

        Flyer(AEKey key, @Nullable Edge edge, @Nullable Node node, long start, long dur, boolean pop) {
            this.key = key;
            this.edge = edge;
            this.node = node;
            this.start = start;
            this.dur = dur;
            this.pop = pop;
        }
    }

    private static final List<Flyer> flyers = new ArrayList<>();

    // ============================================================================================
    // screen lifecycle

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post e) {
        if (!(e.getScreen() instanceof CraftingCPUScreen<?> screen)) return;
        if (bound.get() != screen) {
            bound = new WeakReference<>(screen);
            treeMode = LatticeConfig.shouldOpenTree();
            needFit = true;
            flyers.clear();
            interaction.cancel();
            popup = Popup.NONE;
        }
        ClientState.setSubscribed(treeMode);

        int bx = screen.getGuiLeft() + screen.getXSize() - 46;
        int by = screen.getGuiTop() - 16;
        if (by < 2) {
            bx = screen.width - 50;
            by = 2;
        }
        e.addListener(Button.builder(Component.literal("Tree"), b -> setTreeMode(true))
                .bounds(bx, by, 44, 14)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(
                        Component.literal("Show the Lattice crafting tree")))
                .build());
        webHint = "Open a read-only monitor on this computer.\n"
                + (WebDashboard.supported() ? "Keep watching after closing this screen."
                        : "Keep Crafting Status open on this server.")
                + "\nCtrl-click to copy the private link. Shift-click to stop.";
        webTooltip = webHint.lines().<Component>map(Component::literal).toList();
        gridWebButton = Button.builder(Component.literal(webLabel()), b -> openWeb())
                .bounds(bx - 46, by, 44, 14)
                .tooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(webHint)))
                .build();
        e.addListener(gridWebButton);
    }

    private static String webLabel() {
        return WebDashboard.running() ? "Web on" : "Web";
    }

    private static void openWeb() {
        notice = WebDashboard.click();
        noticeUntil = Util.getMillis() + 3500;
        gridWebButton.setMessage(Component.literal(webLabel()));
        gridWebButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                Component.literal(notice + "\n" + webHint)));
    }

    @SubscribeEvent
    public static void onClosing(ScreenEvent.Closing e) {
        if (e.getScreen() instanceof CraftingCPUScreen<?> && e.getScreen() == bound.get()) {
            WebDashboard.clear();
            gridWebButton = null;
            popup = Popup.NONE;
            ClientFeatures.reset();
            ClientState.setSubscribed(false);
            interaction.cancel();
        }
    }

    private static void setTreeMode(boolean on) {
        popup = Popup.NONE;
        treeMode = on;
        LatticeConfig.rememberView(on);
        ClientState.setSubscribed(on);
        if (on) needFit = true;
        flyers.clear();
        interaction.cancel();
    }

    private static boolean active(Screen s) {
        return treeMode && s instanceof CraftingCPUScreen<?> && s == bound.get();
    }

    /** True while the tree view is drawn over this screen (used by recipe-viewer integrations). */
    public static boolean isCovering(Screen s) {
        return active(s);
    }

    // ---- job-finished celebration (only when AE2 reports success while you're watching)
    private static final long CELEBRATE_MS = 1800;
    private static long celebratedId;
    private static long celebrateStart = Long.MIN_VALUE / 2;
    @Nullable
    private static SnapshotData.Finished celebrating;
    private static final List<float[]> confetti = new ArrayList<>(); // x, y, vx, vy, color, spin

    /** AE2 already synchronizes this CPU state, independently of the Lattice server version. */
    private static boolean cantStoreContents(@Nullable Screen screen) {
        return screen instanceof CraftingCPUScreen<?> cpuScreen && cpuScreen.getMenu().isCantStoreItems();
    }

    private static void maybeCelebrate(SnapshotData.Finished f) {
        if (f.id() == celebratedId) return;
        celebratedId = f.id();
        // only if it just happened (not when opening the screen on a job that finished minutes ago)
        if (!f.success() || f.ageTicks() > 60 || !LatticeConfig.CELEBRATE.get()
                || cantStoreContents(Minecraft.getInstance().screen)) return;
        celebrating = f;
        celebrateStart = Util.getMillis();
        confetti.clear();
        var rnd = ThreadLocalRandom.current();
        int[] colors = { 0xFF00B4D8, 0xFFFFD54F, 0xFF66BB6A, 0xFFEF5350, 0xFFAB47BC, 0xFFFFFFFF };
        for (int i = 0; i < 60; i++) {
            double a = rnd.nextDouble() * Math.PI * 2, sp = 60 + rnd.nextDouble() * 140;
            confetti.add(new float[] { 0, 0, (float) (Math.cos(a) * sp), (float) (Math.sin(a) * sp - 120),
                    colors[rnd.nextInt(colors.length)], rnd.nextFloat() * 6 });
        }
        if (LatticeConfig.CELEBRATE_SOUND.get()) {
            Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance
                    .forUI(net.minecraft.sounds.SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 0.5f));
        }
    }

    private static void drawCelebration(GuiGraphics g, Font font, SnapshotData.Finished f, long now) {
        float t = (now - celebrateStart) / (float) CELEBRATE_MS; // 0..1
        int cx = (gx0 + gx1) / 2, cy = (gy0 + gy1) / 2 - 10;
        float pop = t < 0.15f ? t / 0.15f : 1f;                 // grow in
        float fade = t > 0.8f ? 1 - (t - 0.8f) / 0.2f : 1f;     // fade out at the end
        float size = 64 * (0.6f + 0.4f * pop);
        float angle = (now - celebrateStart) * 0.25f;

        // confetti
        float secs = (now - celebrateStart) / 1000f;
        for (var p : confetti) {
            float x = cx + p[2] * secs, y = cy + p[3] * secs + 220 * secs * secs;
            int col = ((int) (fade * 255) << 24) | ((int) p[4] & 0xFFFFFF);
            int s = 2 + (int) (Math.abs(Math.sin(secs * 6 + p[5])) * 2);
            g.fill((int) x, (int) y, (int) x + s, (int) y + 2, col);
        }

        // the finished item, spinning in 3D
        var key = f.output().what();
        if (key instanceof appeng.api.stacks.AEItemKey ik) {
            renderSpinningItem(g, ik.toStack(), cx, cy, size, angle);
        } else {
            var pose = g.pose();
            pose.pushPose();
            pose.translate(cx - size / 2, cy - size / 2, 150);
            pose.scale(size / 16f, size / 16f, 1);
            AEKeyRendering.drawInGui(Minecraft.getInstance(), g, 0, 0, key);
            pose.popPose();
        }

        String line1 = "✔ Crafted " + fmt(key, f.output().amount()) + "× " + key.getDisplayName().getString();
        String line2 = "in " + fmtDuration(TimeUnit.NANOSECONDS.toMillis(f.elapsedNanos()));
        g.drawString(font, line1, cx - font.width(line1) / 2, cy + (int) size / 2 + 10, ink(SUCCESS, CANVAS), false);
        g.drawString(font, line2, cx - font.width(line2) / 2, cy + (int) size / 2 + 22, ink(MUTED, CANVAS), false);
    }

    private static void renderSpinningItem(GuiGraphics g, net.minecraft.world.item.ItemStack stack, int cx, int cy,
            float size, float angleDeg) {
        var mc = Minecraft.getInstance();
        var model = mc.getItemRenderer().getModel(stack, mc.level, mc.player, 0);
        var pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 150);
        pose.scale(size, -size, size);
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(angleDeg));
        boolean flat = !model.usesBlockLight();
        if (flat) com.mojang.blaze3d.platform.Lighting.setupForFlatItems();
        mc.getItemRenderer().render(stack, net.minecraft.world.item.ItemDisplayContext.GUI, false, pose,
                g.bufferSource(), 15728880, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, model);
        g.flush();
        if (flat) com.mojang.blaze3d.platform.Lighting.setupFor3DItems();
        pose.popPose();
    }

    /** Calm summary card after a job: slowly spinning item, time, steps, machines used (click = highlight). */
    @Nullable
    private static List<Component> drawSummary(GuiGraphics g, Font font, SnapshotData.Finished f, long now, int mx, int my) {
        var key = f.output().what();
        String name = key.getDisplayName().getString();
        long total = f.output().amount(), done = total - f.remaining();
        String title = f.success() ? "✔ Crafted " + fmt(key, total) + "× " + name
                : "✖ Cancelled: " + fmt(key, done) + " / " + fmt(key, total) + " " + name;
        String[][] rows = {
                { "Time", fmtDuration(TimeUnit.NANOSECONDS.toMillis(f.elapsedNanos())) },
                { "Steps", String.valueOf(f.steps()) },
                { "Machines used", String.valueOf(f.machines().size()) } };
        int labelW = 0, valueW = 0;
        for (var r : rows) { labelW = Math.max(labelW, font.width(r[0])); valueW = Math.max(valueW, font.width(r[1])); }
        int iconArea = 56;
        int machinesW = Math.min(12, f.machines().size()) * 20;
        int textW = Math.max(font.width(title), Math.max(labelW + 10 + valueW, machinesW));
        int w = iconArea + textW + 22, h = 14 + 12 + rows.length * 11 + (f.machines().isEmpty() ? 0 : 24) + 10;
        int x = (gx0 + gx1 - w) / 2, y = (gy0 + gy1 - h) / 2 - 6;
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF000000);
        bevel(g, x, y, x + w, y + h, theme.fill(PANEL), theme.bevel(), theme.border());

        var pose = g.pose();
        int ix = x + 8 + iconArea / 2, iy = y + h / 2;
        if (key instanceof appeng.api.stacks.AEItemKey ik) {
            float angle = f.success() ? now * 0.045f : 30f; // one turn every 8 s; cancelled stands still
            renderSpinningItem(g, ik.toStack(), ix, iy, 36, angle);
        } else {
            pose.pushPose();
            pose.translate(ix - 16, iy - 16, 150);
            pose.scale(2, 2, 1);
            AEKeyRendering.drawInGui(Minecraft.getInstance(), g, 0, 0, key);
            pose.popPose();
        }

        int tx = x + 12 + iconArea, ty = y + 10;
        g.drawString(font, title, tx, ty, ink(f.success() ? SUCCESS : ERROR, PANEL), false);
        ty += 14;
        for (var r : rows) {
            g.drawString(font, r[0], tx, ty, ink(MUTED, PANEL), false);
            g.drawString(font, r[1], tx + labelW + 10, ty, ink(TEXT, PANEL), false);
            ty += 11;
        }
        List<Component> tip = null;
        if (!f.machines().isEmpty()) {
            int sx = tx;
            ty += 3;
            for (int i = 0; i < Math.min(12, f.machines().size()); i++) {
                var m = f.machines().get(i);
                slot(g, sx, ty, false);
                g.renderItem(m.icon(), sx + 1, ty + 1);
                boolean hov = mx >= sx && mx < sx + 18 && my >= ty && my < ty + 18;
                if (hov) {
                    g.fill(sx + 1, ty + 1, sx + 17, ty + 17, 0x60FFFFFF);
                    tip = List.of(m.name().copy().withStyle(style -> style.withColor(tip(TEXT) & 0xFFFFFF)),
                            Component.literal(m.pos().getX() + " " + m.pos().getY() + " " + m.pos().getZ())
                                    .withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF)),
                            Component.literal("Click to highlight").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF)));
                }
                hits.add(new Hit(sx, ty, sx + 18, ty + 18,
                        () -> highlightAt(m.pos(), m.dimension(), m.name(), Screen.hasShiftDown()), null));
                sx += 20;
            }
        }
        String hint = "This CPU is free again · start a new craft or pick another CPU";
        g.drawString(font, hint, (gx0 + gx1 - font.width(hint)) / 2, y + h + 8, ink(MUTED, CANVAS), false);
        return tip;
    }

    private static String finishedSummary(SnapshotData.Finished f) {
        var key = f.output().what();
        String name = key.getDisplayName().getString();
        if (f.success()) {
            return "✔ Last job: crafted " + fmt(key, f.output().amount()) + "× " + name + " in "
                    + fmtDuration(TimeUnit.NANOSECONDS.toMillis(f.elapsedNanos()));
        }
        long done = f.output().amount() - f.remaining();
        return "✖ Last job cancelled: " + fmt(key, done) + " / " + fmt(key, f.output().amount()) + " " + name;
    }

    static void onSnapshot(SnapshotData d, boolean newJob) {
        if (!d.hasJob && d.finished != null && treeMode) maybeCelebrate(d.finished);
        if (newJob) {
            popup = Popup.NONE;
            ClientFeatures.jobChanged();
            needFit = true;
            flyers.clear();
            interaction.cancel();
        }
        var model = ClientState.MODEL;
        if (model.layoutChanged && needFit) model.layoutChanged = false;
        if (!LatticeConfig.ANIMATIONS.get() || !treeMode) return;
        long now = Util.getMillis();
        for (var ev : d.events) {
            Node n = model.byPattern.get(ev.patternId());
            if (n == null) continue;
            if (ev.push()) {
                // AE2 actually sent ingredients to this step's machine: each ingredient travels along its line.
                // This is the only thing that moves - one real transfer, one animation, no random delay.
                int perEdge = (int) Math.min(3, Math.max(1, ev.amount()));
                for (var edge : n.in) {
                    for (int i = 0; i < perEdge && flyers.size() < 120; i++) {
                        flyers.add(new Flyer(edge.key, edge, null, now + i * 70L, 300, false));
                    }
                }
            } else if (ev.key() != null) {
                // A machine handed its output back to AE2: just a short flash on that step.
                n.pulseUntil = now + 300;
            }
        }
    }

    // ============================================================================================
    // rendering

    /** LOWEST priority = draw after other mods' screen overlays (FTB sidebar, JEI list, ...), then cover them. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRender(ScreenEvent.Render.Post e) {
        if (!active(e.getScreen())) return;
        var g = e.getGuiGraphics();
        g.flush();
        // forget everything drawn so far depth-wise, so nothing underneath can poke through the tree view
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        render(e.getScreen(), g, e.getMouseX(), e.getMouseY());
    }

    private static void render(Screen screen, GuiGraphics g, int mx, int my) {
        theme = ThemePalette.of(LatticeConfig.THEME.get());
        var mc = Minecraft.getInstance();
        var font = mc.font;
        var model = ClientState.MODEL;
        boolean cantStore = cantStoreContents(screen);
        if (cantStore) {
            // A finished job does not make the CPU available while its remaining contents cannot be stored.
            celebrating = null;
            confetti.clear();
            popup = Popup.NONE;
        }
        long now = Util.getMillis();
        hits.clear();
        chipHits.clear();
        popupHits.clear();
        hoveredNode = null;
        hoveredKey = null;
        mouseX = mx;
        mouseY = my;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(0, 0, 400);

        int w = screen.width, h = screen.height;
        g.fill(0, 0, w, h, 0xC0101418);
        px0 = 6;
        py0 = 6;
        px1 = w - 6;
        py1 = h - 6;
        // Like AE2: a separate "Crafting CPUs" window on the left (terminal status only), main window on the right
        CraftingStatusMenu cpuMenu = screen instanceof CraftingCPUScreen<?> cs0
                && cs0.getMenu() instanceof CraftingStatusMenu sm0 ? sm0 : null;
        int mainX0 = px0;
        if (cpuMenu != null) {
            int lw = 100;
            g.fill(px0 - 1, py0 - 1, px0 + lw + 1, py1 + 1, 0xFF000000);
            bevel(g, px0, py0, px0 + lw, py1, theme.fill(PANEL), theme.bevel(), theme.border());
            mainX0 = px0 + lw + 4;
        }
        g.fill(mainX0 - 1, py0 - 1, px1 + 1, py1 + 1, 0xFF000000);
        bevel(g, mainX0, py0, px1, py1, theme.fill(PANEL), theme.bevel(), theme.border());

        // ---- header (main window)
        Component title = cantStore ? Component.literal("Crafting Status · Can't Store Contents!")
                .withStyle(style -> style.withColor(ink(ERROR, PANEL) & 0xFFFFFF)) : title(model);
        g.drawString(font, net.minecraft.locale.Language.getInstance().getVisualOrder(
                font.substrByWidth(title, px1 - mainX0 - 16)), mainX0 + 8, py0 + 6, ink(TEXT, PANEL), false);
        headerLeft = mainX0 + 8;
        headerRow = 0;
        int bx = px1 - 8;
        bx = headerButton(g, font, bx, "Grid", mx, my, () -> setTreeMode(false),
                List.of(Component.literal("Back to AE2's grid view")));
        bx = headerButton(g, font, bx, "Fit", mx, my, () -> needFit = true,
                List.of(Component.literal(model.focusedNode() == null
                        ? "Fit the whole tree in view (F)" : "Fit the selected branch in view (F)")));
        bx = headerButton(g, font, bx, webLabel(), mx, my, TreeOverlay::openWeb, webTooltip);
        bx = headerButton(g, font, bx, LatticeConfig.THEME.get().label(), mx, my, LatticeConfig::cycleTheme,
                List.of(Component.literal("Theme: " + LatticeConfig.THEME.get().label()),
                        Component.literal("Click or press T to cycle Classic / Dracula / Nord"),
                        Component.literal("Saved on this client").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF))));
        if (screen instanceof CraftingCPUScreen<?> cs && model.hasJob && !cantStore) {
            CraftingCPUMenu menu = (CraftingCPUMenu) cs.getMenu();
            bx = headerButton(g, font, bx - 6, "Cancel", mx, my, menu::cancelCrafting,
                    List.of(Component.literal("Cancel this crafting job (same as AE2's Cancel)")
                            .withStyle(style -> style.withColor(tip(ERROR) & 0xFFFFFF))));
            bx = headerButton(g, font, bx, "Raw", mx, my, () -> openRaw(-1),
                    List.of(Component.literal("Raw resources for the full requested amount, ignoring stored intermediates")));
            if (ClientFeatures.hasProviders()) {
                bx = headerButton(g, font, bx, "Providers", mx, my,
                        () -> openProviders(ProviderNetwork.WHOLE_JOB, false),
                        List.of(Component.literal("Locate pattern providers for the entire job"),
                                Component.literal("Press P over a recipe to highlight its providers")));
            }
            if (ClientFeatures.hasControl()) {
                String label = Boolean.TRUE.equals(ClientFeatures.suspended) ? "Resume" : "Suspend";
                headerButton(g, font, bx, label, mx, my, ClientFeatures::toggleSuspended,
                        List.of(Component.literal("Stop or resume new ingredient dispatches"),
                                Component.literal("Machines already running can finish and return their outputs")));
            }
        }

        // ---- CPU list (terminal crafting status only)
        if (cpuMenu != null) drawAeCpuList(g, font, cpuMenu, px0 + 7, py0 + 7, py1 - 7, mx, my);
        sideX1 = mainX0 + 6;

        // ---- graph viewport
        gx0 = sideX1;
        gy0 = py0 + 37 + headerRow * 18;
        gx1 = px1 - 6;
        gy1 = py1 - 18;
        bevel(g, gx0 - 1, gy0 - 1, gx1 + 1, gy1 + 1, theme.fill(CANVAS), theme.border(), theme.bevel());
        if (needFit && model.hasJob && !model.nodes.isEmpty()) fit(model);
        var view = TreeRenderView.of(camera, gx1 - gx0, gy1 - gy0,
                mc.getWindow().getGuiScale(), LatticeConfig.SIMPLIFY_ZOOMED_OUT.get());
        // Rendering optimisations adapted from aaronmahlke/ae2-lattice e078b0f (MIT).
        g.drawManaged(() -> drawDots(g, view));

        List<Component> tooltip = null;
        hoverPanel = null;
        hoverPattern = null;
        g.enableScissor(gx0, gy0, gx1, gy1);
        if (cantStore) {
            // This must override a stale job snapshot, the success animation, and the last-job summary.
            var message = Component.literal("Can't Store Contents!")
                    .withStyle(style -> style.withColor(ink(ERROR, CANVAS) & 0xFFFFFF))
                    .append(Component.literal("\n\nME storage is not accepting the CPU's remaining items or fluids.")
                            .withStyle(style -> style.withColor(ink(MUTED, CANVAS) & 0xFFFFFF)))
                    .append(Component.literal("\n\nOpen Grid to inspect them; check storage capacity and filters.")
                            .withStyle(style -> style.withColor(ink(TEXT, CANVAS) & 0xFFFFFF)));
            var lines = font.split(message, Math.max(20, gx1 - gx0 - 24));
            int lineY = Math.max(gy0 + 6, (gy0 + gy1 - lines.size() * (font.lineHeight + 2)) / 2);
            for (var line : lines) {
                g.drawString(font, line, (gx0 + gx1 - font.width(line)) / 2, lineY, ink(TEXT, CANVAS), false);
                lineY += font.lineHeight + 2;
            }
        } else if (!ClientState.serverHasLattice()) {
            centered(g, font, "Lattice isn't installed on this server.", ink(ERROR, CANVAS));
            centered2(g, font, "Grid and Web can still show AE2 item counts.");
        } else if (!model.hasJob && celebrating != null && now - celebrateStart < CELEBRATE_MS) {
            drawCelebration(g, font, celebrating, now);
        } else if (!model.hasJob && ClientState.lastFinished != null) {
            tooltip = drawSummary(g, font, ClientState.lastFinished, now, mx, my);
        } else if (!model.hasJob || model.nodes.isEmpty()) {
            if (!ClientState.receivedSinceSubscribe) {
                boolean slow = now - ClientState.subscribedAtMs > 3000;
                centered(g, font, "Waiting for the server…", ink(MUTED, CANVAS));
                if (slow) centered2(g, font, "No data received yet. (If this stays, please send logs/latest.log)");
            } else if (model.hasJob) {
                centered(g, font, "The job has no steps to show yet…", ink(MUTED, CANVAS));
            } else if (ClientState.lastEmptyReason == SnapshotData.EMPTY_NO_CPU) {
                centered(g, font, "No crafting CPU selected.", ink(MUTED, CANVAS));
            } else {
                centered(g, font, "This CPU isn't crafting anything right now.", ink(MUTED, CANVAS));
            }
        } else {
            var graphTooltip = new java.util.concurrent.atomic.AtomicReference<List<Component>>();
            g.drawManaged(() -> graphTooltip.set(drawGraph(g, font, model, view, mx, my, now)));
            tooltip = graphTooltip.get();
        }
        g.disableScissor();

        // ---- legend
        int lx = gx0;
        int ly = py1 - 13;
        lx = legend(g, font, lx, ly, theme.fill(CRAFT), "In machine");
        lx = legend(g, font, lx, ly, theme.fill(QUEUED), "Queued");
        lx = legend(g, font, lx, ly, theme.fill(SCHEDULED), "To do");
        lx = legend(g, font, lx, ly, theme.fill(AVAILABLE), "Ready in CPU");
        lx = legend(g, font, lx, ly, theme.fill(STALLED), "Machine problem");
        String hint = model.focusedNode() == null ? "Click recipe · Drag · Scroll" : "Click background to show all";
        if (px1 - 8 - font.width(hint) > lx) {
            g.drawString(font, hint, px1 - 8 - font.width(hint), ly, ink(MUTED, PANEL), false);
        }

        if (now < noticeUntil) {
            g.fill(gx0 + 4, gy1 - 18, gx0 + 12 + font.width(notice), gy1 - 3, theme.fill(TOOLTIP));
            g.drawString(font, notice, gx0 + 8, gy1 - 14, tip(TEXT), false);
        }
        if (popup != Popup.NONE) {
            drawPopup(g, font, mx, my, w, h);
            pose.popPose();
            return;
        }

        // ---- tooltips (header/sidebar hits first, then graph)
        List<com.mojang.datafixers.util.Either<net.minecraft.network.chat.FormattedText,
                net.minecraft.world.inventory.tooltip.TooltipComponent>> rich = null;
        for (var hit : hits) {
            if (hit.contains(mx, my) && (hit.tooltip != null || hit.rich != null)) {
                tooltip = hit.tooltip;
                rich = hit.rich;
                hoverPanel = null;
                hoverPattern = null;
                break;
            }
        }
        if (rich != null) {
            g.renderComponentTooltipFromElements(font, rich, mx, my, ItemStack.EMPTY);
        } else if (hoverPanel != null) {
            drawMachinePanel(g, font, hoverPanel, mx, my, w, h);
        } else if (hoverPattern != null) {
            g.renderComponentTooltipFromElements(font, hoverPattern, mx, my, ItemStack.EMPTY);
        } else if (tooltip != null) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            for (var c : tooltip) lines.add(c.getVisualOrderText());
            g.renderTooltip(font, lines, mx, my);
        }
        pose.popPose();
    }

    private static Component title(TreeModel model) {
        var t = Component.literal("Crafting Status");
        var d = model.last;
        if (model.hasJob && d != null) {
            long now = Util.getMillis();
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(d.elapsedNanos) + (now - model.lastUpdateMs);
            t.append((Boolean.TRUE.equals(ClientFeatures.suspended) ? " · suspended " : " · running ") + fmtDuration(elapsedMs));
            if (model.anyProblem()) {
                t.append(Component.literal("  ⚠ machine problem").withStyle(style -> style.withColor(ink(ERROR, PANEL) & 0xFFFFFF)));
            }
        }
        return t;
    }

    private static List<Component> drawGraph(GuiGraphics g, Font font, TreeModel model, TreeRenderView view,
            int mx, int my, long now) {
        var pose = g.pose();
        double wmx = (mx - gx0) / camera.zoom + camera.x;
        double wmy = (my - gy0) / camera.zoom + camera.y;
        boolean mouseInGraph = mx >= gx0 && mx < gx1 && my >= gy0 && my < gy1;
        List<Component> tooltip = null;

        pose.pushPose();
        pose.translate(gx0 - camera.x * camera.zoom, gy0 - camera.y * camera.zoom, 0);
        pose.scale(camera.zoom, camera.zoom, 1);

        // Cull using actual routed geometry, including byproduct ports and lanes outside the cards.
        // Reuse each path for drawing and hover detection instead of rebuilding it twice per frame.
        Edge nearest = null;
        int[][] nearestPath = null;
        double distance = 4.0 / camera.zoom;
        for (var edge : model.edges) {
            if (!model.visible(edge)) continue;
            var path = edgePath(edge);
            if (!view.pathVisible(path)) continue;
            drawEdge(g, font, model, edge, path, view);
            if (mouseInGraph && popup == Popup.NONE) {
                double d = TreeActions.distanceToPath(path, wmx, wmy);
                if (d < distance) { nearest = edge; nearestPath = path; distance = d; }
            }
        }
        if (nearest != null) {
            hoveredKey = nearest.key;
            tooltip = edgeTooltip(model, nearest);
            for (int i = 1; i < nearestPath.length; i++) {
                line(g, nearestPath[i - 1][0], nearestPath[i - 1][1], nearestPath[i][0], nearestPath[i][1], ink(ACCENT, CANVAS));
            }
        }

        // nodes
        for (var n : model.nodes) {
            if (!view.nodeVisible(model, n)) continue;
            var tt = drawNode(g, font, model, n, view, now, wmx, wmy, mouseInGraph);
            if (tt != null) tooltip = tt;
        }

        // flyers
        drawFlyers(g, model, view, now);
        pose.popPose();
        return tooltip;
    }

    /**
     * Elbow route from the source's right side to the target's left side. Every edge gets its own exit point on the
     * source and its own entry point on the target (spread over the box height), so no two lines share a segment.
     */
    private static int[][] edgePath(Edge e) {
        return TreeActions.edgePath(e);
    }

    private static void drawEdge(GuiGraphics g, Font font, TreeModel model, Edge e, int[][] p, TreeRenderView view) {
        long need = model.remainingNeed(e);
        int col = model.edgeLive(e) ? ink(MUTED, CANVAS) : theme.border();
        for (int i = 0; i < 3; i++) line(g, p[i][0], p[i][1], p[i + 1][0], p[i + 1][1], col);
        if (need > 0 && view.readable(0.55f)) {
            // label sits on this edge's own first segment, right after the source - never shared with another edge
            String s = e.key.formatAmount(need, AmountFormat.SLOT) + " needed";
            float scale = 0.55f;
            float room = p[1][0] - p[0][0] - 6;
            if (font.width(s) * scale > room) s = e.key.formatAmount(need, AmountFormat.SLOT) + "×";
            var pose = g.pose();
            pose.pushPose();
            pose.translate(p[0][0] + 3, p[0][1] - 6, 0);
            pose.scale(scale, scale, 1);
            g.fill(-1, -1, font.width(s) + 1, 8, theme.fill(CANVAS));
            g.drawString(font, s, 0, 0, ink(TEXT, CANVAS), false);
            pose.popPose();
        }
    }

    @Nullable
    private static List<Component> drawNode(GuiGraphics g, Font font, TreeModel model, Node n, TreeRenderView view, long now,
            double wmx, double wmy, boolean mouseInGraph) {
        var pose = g.pose();
        Status st = model.status(n);
        var s = model.state(n);
        var ks = model.keys.get(n.key);
        int x = Math.round(n.x), y = Math.round(n.y);
        if (st == Status.STALLED) x += (int) Math.round(Math.sin(now / 35.0));
        int W = TreeModel.NODE_W, H = n.height();

        Surface surface = switch (st) {
            case CRAFTING -> CRAFT;
            case QUEUED -> QUEUED;
            case SCHEDULED -> SCHEDULED;
            case STALLED -> STALLED;
            case AVAILABLE -> AVAILABLE;
            case DONE -> DONE;
        };
        int bg = theme.fill(surface);
        int border = st == Status.STALLED ? ink(ERROR, surface) : n == model.root ? ink(ACCENT, surface) : theme.border();
        // Pulse the outline only, so an output animation cannot wash out the card's text contrast.
        if (now < n.pulseUntil) border = ink(SUCCESS, surface);
        // A separate focus ring preserves the card's status colour and any problem/pulse border.
        if (n == model.focusedNode()) {
            g.fill(x - 4, y - 4, x + W + 4, y + H + 4, ink(ACCENT, CANVAS));
            g.fill(x - 2, y - 2, x + W + 2, y + H + 2, theme.fill(CANVAS));
        }
        g.fill(x - 1, y - 1, x + W + 1, y + H + 1, border);
        if (n == model.root) g.fill(x - 2, y - 2, x + W + 2, y + H + 2, border);
        g.fill(x, y, x + W, y + H, bg);

        drawGraphKey(g, x + 4, y + 7, n.key);

        if (view.readable(1f)) {
            String name = n.key.getDisplayName().getString();
            name = font.plainSubstrByWidth(name, W - 26);
            g.drawString(font, name, x + 23, y + 4, ink(st == Status.DONE ? MUTED : TEXT, surface), false);
        }

        long inMachines = model.inMachines(n);
        var problem = st == Status.STALLED && s != null ? s.problem() : null;
        if (view.readable(0.62f)) {
            List<Component> lines = new ArrayList<>(3);
            if (n == model.root && model.last != null && model.last.finalOutput != null
                    && n.key.equals(model.last.finalOutput.what())) {
                long total = model.last.finalOutput.amount();
                lines.add(cardLine("Done " + fmt(n.key, total - model.last.remainingAmount) + "/" + fmt(n.key, total), TEXT, surface));
            } else if (ks != null && ks.stored() > 0) {
                lines.add(cardLine(fmt(n.key, ks.stored()) + " ready", TEXT, surface));
            }
            if (problem != null) lines.add(cardLine(problemText(problem), ERROR, surface));
            else if (inMachines < 0) lines.add(cardLine("In machine: unknown", WARNING, surface));
            else if (inMachines > 0 && st == Status.QUEUED) lines.add(cardLine(fmt(n.key, inMachines) + " queued", WARNING, surface));
            else if (inMachines > 0) lines.add(cardLine(fmt(n.key, inMachines) + " in machine", SUCCESS, surface));
            // Measured fact for machines we can't read: how long since anything came back.
            if (problem == null && s != null && s.inMachines() > 0 && s.progressing() == null
                    && s.sinceOutputTicks() >= 600) {
                lines.add(cardLine("No output for " + fmtDuration(s.sinceOutputTicks() * 50L), WARNING, surface));
            }
            long pending = model.pendingOutput(n);
            if (pending > 0) lines.add(cardLine(fmt(n.key, pending) + " to do", WARNING, surface));
            if (lines.isEmpty()) {
                if (!n.isLeaf()) lines.add(cardLine("✔ Done", MUTED, surface));
                // Nothing of this item is in the CPU, in machines or scheduled. Say what that actually means:
                else if (model.consumersHaveRunsLeft(n)) lines.add(cardLine("Waiting for more", WARNING, surface));
                else if (model.consumersStillWorking(n)) lines.add(cardLine("✔ All handed to next step", MUTED, surface));
                else lines.add(cardLine("✔ All used", MUTED, surface));
            }
            pose.pushPose();
            pose.translate(x + 23, y + 14, 0);
            pose.scale(0.62f, 0.62f, 1);
            for (int i = 0; i < Math.min(2, lines.size()); i++) {
                g.drawString(font, lines.get(i), 0, i * 10, ink(TEXT, surface), false);
            }
            pose.popPose();
        }

        // Byproducts belong to this same recipe/machine. Show their encoded amounts, never duplicate
        // the primary output's in-machine count onto a different item or fluid.
        for (int i = 0; i < n.secondaryOutputs.size(); i++) {
            var output = n.secondaryOutputs.get(i);
            int rowY = y + TreeModel.NODE_H + i * TreeModel.OUTPUT_ROW_H;
            g.fill(x + 3, rowY, x + W - 3, rowY + 1, theme.border());
            drawGraphKey(g, x + 4, rowY + 4, output.what());
            if (view.readable(1f)) {
                String outputName = font.plainSubstrByWidth(output.what().getDisplayName().getString(), W - 26);
                g.drawString(font, outputName, x + 23, rowY + 3, ink(TEXT, surface), false);
            }
            if (view.readable(0.62f)) {
                String amount = fmt(output.what(), output.amount()) + " per craft";
                if (n == model.root && model.last != null && model.last.finalOutput != null
                        && output.what().equals(model.last.finalOutput.what())) {
                    long total = model.last.finalOutput.amount();
                    amount = "Done " + fmt(output.what(), total - model.last.remainingAmount) + "/" + fmt(output.what(), total);
                }
                pose.pushPose();
                pose.translate(x + 23, rowY + 14, 0);
                pose.scale(0.62f, 0.62f, 1);
                g.drawString(font, amount, 0, 0, ink(MUTED, surface), false);
                pose.popPose();
            }
        }

        List<Component> tooltip = null;
        boolean hoverNode = mouseInGraph && wmx >= x && wmx < x + W && wmy >= y && wmy < y + H;
        if (hoverNode) {
            hoveredNode = n;
            hoveredKey = n.outputAt(wmy - y);
            tooltip = nodeTooltip(model, n, st);
            hoverPattern = patternTooltip(model, n, tooltip);
            if (hoverPattern == null) tooltip.addAll(hoverHelp(model, n));
        }

        // machine chip
        if (s != null && !s.machines().isEmpty()) {
            var m = s.machines().get(0);
            int cx0 = x + 6, cy0 = y + H + 1, cx1 = x + W - 6, cy1 = cy0 + TreeModel.CHIP_H;
            boolean jam = problem != null;
            boolean hoverChip = mouseInGraph && wmx >= cx0 && wmx < cx1 && wmy >= cy0 && wmy < cy1;
            String more = s.machines().size() > 1 ? "+" + (s.machines().size() - 1) : "";
            int moreWidth = more.isEmpty() ? 0 : Math.max(17, (int) (font.width(more) * 0.6f) + 5);
            Surface chipSurface = hoverChip ? CHIP_HOVER : jam ? CHIP_PROBLEM : CHIP;
            g.fill(cx0, cy0, cx1, cy1, theme.fill(chipSurface));
            // A machine runs one recipe at a time. Only show its progress on the step it's actually working on
            // (decided by the machine's own current recipe / input; falls back to AE2's count if it can't tell).
            boolean forThisStep = m.workingOnThisStep(s.inMachines());
            if (forThisStep && m.state() == MachineState.WORKING && m.hasProgress()) {
                float frac = m.fraction();
                g.fill(cx0, cy1 - 1, cx0 + (int) ((cx1 - cx0 - moreWidth) * frac), cy1, ink(SUCCESS, chipSurface));
            }
            pose.pushPose();
            float hum = forThisStep && m.state() == MachineState.WORKING ? (float) Math.sin(now / 70.0) * 0.5f : 0;
            pose.translate(cx0 + 1, cy0 + 1 + hum, 0);
            pose.scale(0.625f, 0.625f, 1);
            g.renderItem(m.icon(), 0, 0);
            pose.popPose();

            double moreX = cx1 - moreWidth;
            chipHits.add(new ChipHit(n.patternId, m,
                    gx0 + (cx0 - camera.x) * camera.zoom, gy0 + (cy0 - camera.y) * camera.zoom,
                    gx0 + (cx1 - camera.x) * camera.zoom, gy0 + (cy1 - camera.y) * camera.zoom,
                    moreWidth == 0 ? Double.POSITIVE_INFINITY : gx0 + (moreX - camera.x) * camera.zoom));
            if (view.readable(0.6f)) {
                String status = TreeActions.otherWorkStatus(m, s.inMachines());
                Role statusRole = machineRole(m);
                if (status == null) status = chipStatus(m);
                else statusRole = s.inMachines() > 0 ? WARNING : MUTED;
                pose.pushPose();
                pose.translate(cx0 + 13, cy0 + 3, 0);
                pose.scale(0.6f, 0.6f, 1);
                // use all the space up to the status text; cut with "…" only if it really doesn't fit
                int total = (int) ((cx1 - cx0 - 14 - moreWidth) / 0.6f);
                int maxNameW = total - font.width(status) - 6;
                String mname = m.name().getString();
                if (font.width(mname) > maxNameW) {
                    mname = font.plainSubstrByWidth(mname, Math.max(10, maxNameW - font.width("…"))).stripTrailing() + "…";
                }
                g.drawString(font, mname, 0, 0, ink(TEXT, chipSurface), false);
                g.drawString(font, status, total - font.width(status) - 2, 0, ink(statusRole, chipSurface), false);
                pose.popPose();
            }

            if (moreWidth > 0) {
                Surface moreSurface = hoverChip && wmx >= moreX ? CHIP_HOVER : CHIP;
                g.fill((int) moreX, cy0, cx1, cy1, theme.fill(moreSurface));
                g.fill((int) moreX, cy0, (int) moreX + 1, cy1, theme.border());
                pose.pushPose();
                pose.translate(moreX + 3, cy0 + 3, 0);
                pose.scale(0.6f, 0.6f, 1);
                if (view.readable(0.6f)) g.drawString(font, more, 0, 0, ink(ACCENT, moreSurface), false);
                pose.popPose();
            }
            if (hoverChip) {
                hoveredNode = null;
                hoveredKey = null;
                hoverPattern = null;
                tooltip = null;
                hoverPanel = new PanelRequest(m, s, forThisStep);
            }
        } else if (s != null && s.remainingRuns() > 0 && s.inMachines() == 0) {
            // Ingredient readiness and destination discovery are separate. Never invent a machine
            // from an adjacent provider, or hide a reported busy machine because its inputs are missing.
            var missing = model.missingInputs(n);
            String label = missing != null && !missing.isEmpty() ? waitingLabel(missing.size()) : "Machine not reported";
            int cx0 = x + 6, cy0 = y + H + 1, cx1 = x + W - 6, cy1 = cy0 + TreeModel.CHIP_H;
            boolean over = mouseInGraph && wmx >= cx0 && wmx < cx1 && wmy >= cy0 && wmy < cy1;
            Surface chipSurface = over ? CHIP_HOVER : CHIP;
            g.fill(cx0, cy0, cx1, cy1, theme.fill(chipSurface));
            pose.pushPose();
            pose.translate(cx0 + 3, cy0 + 3, 0);
            pose.scale(0.6f, 0.6f, 1);
            if (view.readable(0.6f)) {
                g.drawString(font, label, 0, 0, ink(missing != null && !missing.isEmpty() ? WARNING : MUTED, chipSurface), false);
            }
            pose.popPose();
            if (over) {
                hoveredNode = n;
                hoveredKey = n.key;
                hoverPanel = null;
                tooltip = null;
                hoverPattern = waitingTooltip(model, n, missing);
            }
        }
        return tooltip;
    }

    private static String waitingLabel(int count) {
        return "Waiting on " + count + (count == 1 ? " ingredient" : " ingredients");
    }

    private static List<Either<FormattedText, TooltipComponent>> waitingTooltip(
            TreeModel model, Node node, @Nullable List<GenericStack> missing) {
        var out = new ArrayList<Either<FormattedText, TooltipComponent>>();
        appendInputWait(out, missing);
        out.add(Either.left(cardLine("Machine not reported", MUTED, TOOLTIP)));
        if (Screen.hasShiftDown()) {
            if (model.onlyProvidersReported(node)) {
                out.add(Either.left(cardLine("Only pattern providers were reported; they are hidden.", MUTED, TOOLTIP)));
            }
        } else {
            out.add(Either.left(cardLine("Hold Shift for details", ACCENT, TOOLTIP)));
        }
        return out;
    }

    private static void appendInputWait(List<Either<FormattedText, TooltipComponent>> out,
            @Nullable List<GenericStack> missing) {
        if (missing == null) {
            out.add(Either.left(cardLine("Input availability unknown", MUTED, TOOLTIP)));
        } else if (missing.isEmpty()) {
            out.add(Either.left(cardLine("Inputs ready in CPU", SUCCESS, TOOLTIP)));
        } else {
            appendPatternStacks(out, "Missing for next craft", missing);
            if (Screen.hasShiftDown()) {
                out.add(Either.left(cardLine(waitingLabel(missing.size()) + " (distinct types)", WARNING, TOOLTIP)));
                out.add(Either.left(cardLine("Amounts still needed in this CPU, using encoded inputs.", MUTED, TOOLTIP)));
                out.add(Either.left(cardLine("Items in machines or elsewhere are not ready here.", MUTED, TOOLTIP)));
            }
        }
    }

    private record PanelRequest(MachineInfo machine, SnapshotData.PatternState step, boolean forThisStep) {}

    @Nullable
    private static PanelRequest hoverPanel;

    @Nullable
    private static List<Either<FormattedText, TooltipComponent>> hoverPattern;

    private static final int SLOT = 18;

    /** Show current work first; Shift adds the machine's location and live inventory. */
    private static void drawMachinePanel(GuiGraphics g, Font font, PanelRequest req, int mx, int my, int sw, int sh) {
        beginUiLayer(g);
        var m = req.machine();
        var pose = g.pose();
        // ---- measure
        boolean details = Screen.hasShiftDown();
        var groups = details ? m.inventory() : List.<SnapshotData.InvGroup>of();
        boolean running = m.state() == MachineState.WORKING || m.state() == MachineState.WAITING
                || (m.hasProgress() && m.progress() > 0 && m.state() != MachineState.IDLE
                        && m.state() != MachineState.UNLOADED);
        // Prefer EMI's own recipe box for the recipe the machine is running; fall back to our compact row.
        var emiBox = running ? dev.ae2lattice.client.compat.EmiRecipeView.get(m.recipeId()) : null;
        var recipe = running && emiBox == null ? m.recipe() : List.<SnapshotData.InvGroup>of();
        int emiW = emiBox != null ? emiBox.getWidth(font) : 0, emiH = emiBox != null ? emiBox.getHeight() : 0;
        int rowW = Math.max(Math.max(rowWidth(groups), rowWidth(recipe) + 52), emiW);
        String location = machineLocation(m);
        String pos = m.pos().getX() + " " + m.pos().getY() + " " + m.pos().getZ();
        int headW = details
                ? Math.max(font.width(location), font.width(m.name()) + 6 + (int) (font.width(pos) * 0.75f))
                : font.width(m.name());
        String statusLine = chipStatus(m);
        int statusColor = tip(machineRole(m));
        var problem = m.state().problem ? m : null;
        if (problem != null) statusLine = "⚠ " + problemText(problem);
        else if (req.step().servedBy() != null) {
            statusLine = "outputs go to " + req.step().servedBy().getString() + " first";
            statusColor = tip(WARNING);
        } else if (m.target() == SnapshotData.Target.OTHER && m.state() == MachineState.WORKING) {
            statusLine = "making " + (m.busyWith().isEmpty() ? "another recipe" : m.busyWith().getHoverName().getString());
            if (m.hasProgress()) statusLine += " · " + chipStatus(m);
            statusColor = tip(WARNING);
        }
        boolean bar = req.forThisStep() && m.state() == MachineState.WORKING && m.hasProgress();
        String help = details ? "Click: highlight · Shift-click: keep open" : "Shift: inventory & location";
        int w = Math.max(Math.max(headW, font.width(help)), Math.max(rowW, font.width(statusLine))) + 12;
        int h = 5 + 23 + (details ? 12 : 0) + (emiBox != null ? emiH + 4 : 0)
                + (recipe.isEmpty() ? 0 : SLOT + 4) + (groups.isEmpty() ? 0 : 7 + SLOT + 2)
                + (bar ? 6 : 0) + 11 + 4;
        int x = mx + 12, y = my + 10;
        if (x + w > sw - 4) x = mx - 12 - w;
        if (y + h > sh - 4) y = sh - 4 - h;
        x = Math.max(4, x);
        y = Math.max(4, y);

        pose.pushPose();
        pose.translate(0, 0, 300);
        bevel(g, x, y, x + w, y + h, theme.fill(TOOLTIP), tip(ACCENT), theme.border());

        int cx = x + 6, cy = y + 5;
        g.drawString(font, m.name().getString(), cx, cy, tip(TEXT), false);
        if (details) {
            pose.pushPose();
            pose.translate(cx + font.width(m.name()) + 6, cy + 2, 0);
            pose.scale(0.75f, 0.75f, 1);
            g.drawString(font, pos, 0, 0, tip(MUTED), false);
            pose.popPose();
        }
        cy += 11;
        g.drawString(font, statusLine, cx, cy, statusColor, false);
        cy += 12;
        if (details) {
            g.drawString(font, location, cx, cy, tip(MUTED), false);
            cy += 12;
        }

        if (emiBox != null) {
            // Keep EMI's recipe layout, but use this machine's reported progress for its animations.
            dev.ae2lattice.client.compat.EmiRecipeView.render(emiBox, m, font, cx, cy, g);
            cy += emiH + 4;
        }
        if (!recipe.isEmpty()) {
            // the running recipe: GregTech already took these inputs out of the slots
            pose.pushPose();
            pose.translate(cx, cy + 6, 0);
            pose.scale(0.6f, 0.6f, 1);
            g.drawString(font, "processing", 0, 0, tip(SUCCESS), false);
            pose.popPose();
            drawRow(g, font, recipe, cx + 52, cy, false);
            cy += SLOT + 4;
        }
        if (!groups.isEmpty()) {
            drawRow(g, font, groups, cx, cy, true);
            cy += 7 + SLOT + 2;
        }
        if (bar) {
            float frac = m.fraction();
            g.fill(cx, cy + 1, x + w - 6, cy + 3, theme.fill(BUTTON));
            g.fill(cx, cy + 1, cx + (int) ((x + w - 6 - cx) * frac), cy + 3, ink(SUCCESS, BUTTON));
            cy += 6;
        }
        g.drawString(font, help, cx, cy + 1, tip(MUTED), false);
        pose.popPose();
    }

    private static int rowWidth(List<SnapshotData.InvGroup> groups) {
        int w = 0;
        for (var gr : groups) w += groupWidth(gr) + 6;
        if (groups.stream().anyMatch(gr -> gr.kind().equals("out"))) w += 10;
        return w;
    }

    /** One row of groups: [in] [fuel] → [out]. Labels above the slots only for the real-slots row. */
    private static void drawRow(GuiGraphics g, Font font, List<SnapshotData.InvGroup> groups, int x, int y,
            boolean labels) {
        var pose = g.pose();
        int gx = x;
        int sy = labels ? y + 7 : y;
        boolean arrowDone = false;
        for (var gr : groups) {
            if (gr.kind().equals("out") && !arrowDone) {
                g.drawString(font, "→", gx, sy + 5, tip(MUTED), false);
                gx += 10;
                arrowDone = true;
            }
            if (labels) {
                pose.pushPose();
                pose.translate(gx, y, 0);
                pose.scale(0.6f, 0.6f, 1);
                g.drawString(font, gr.kind(), 0, 0, tip(MUTED), false);
                pose.popPose();
            }
            int sx = gx;
            for (var st : gr.items()) {
                boolean full = labels && gr.kind().equals("out") && st.getCount() >= st.getMaxStackSize();
                slot(g, sx, sy, full);
                g.renderItem(st, sx + 1, sy + 1);
                g.renderItemDecorations(font, st, sx + 1, sy + 1);
                sx += SLOT;
            }
            if (gr.emptySlots() > 0 && gr.items().size() < 9) {
                slot(g, sx, sy, false);
                sx += SLOT;
            }
            for (int i = 0; i < gr.fluids().size(); i++) {
                tank(g, font, sx, sy, gr.fluids().get(i), gr.fluidCapacity().get(i));
                sx += SLOT;
            }
            gx += groupWidth(gr) + 6;
        }
    }

    private static int groupWidth(SnapshotData.InvGroup gr) {
        int n = gr.items().size() + (gr.emptySlots() > 0 && gr.items().size() < 9 ? 1 : 0) + gr.fluids().size();
        return Math.max(1, n) * SLOT;
    }

    private static void slot(GuiGraphics g, int x, int y, boolean warn) {
        bevel(g, x, y, x + SLOT, y + SLOT, theme.fill(Surface.SLOT),
                warn ? tip(ERROR) : theme.border(), warn ? tip(ERROR) : theme.bevel());
    }

    private static void tank(GuiGraphics g, Font font, int x, int y, net.minecraftforge.fluids.FluidStack fluid, int cap) {
        g.fill(x, y, x + SLOT, y + SLOT, theme.border());
        g.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, theme.fill(TOOLTIP));
        int color = net.minecraftforge.client.extensions.common.IClientFluidTypeExtensions.of(fluid.getFluid())
                .getTintColor(fluid) | 0xFF000000;
        float frac = cap > 0 ? Math.min(1f, fluid.getAmount() / (float) cap) : 1f;
        int fh = Math.max(1, (int) ((SLOT - 2) * frac));
        g.fill(x + 1, y + SLOT - 1 - fh, x + SLOT - 1, y + SLOT - 1, color);
        int mb = fluid.getAmount();
        String amt = mb >= 1000 ? (mb % 1000 == 0 ? (mb / 1000) + "B" : String.format("%.1fB", mb / 1000.0)) : mb + "";
        var pose = g.pose();
        pose.pushPose();
        pose.translate(x + SLOT - 1 - font.width(amt) * 0.5f, y + SLOT - 5, 200);
        pose.scale(0.5f, 0.5f, 1);
        g.fill(-1, -1, font.width(amt) + 1, 8, theme.fill(TOOLTIP));
        g.drawString(font, amt, 0, 0, tip(TEXT), false);
        pose.popPose();
    }

    private static List<Component> nodeTooltip(TreeModel model, Node n, Status st) {
        var out = new ArrayList<Component>();
        out.add(n.key.getDisplayName().copy().withStyle(style -> style.withColor(tip(TEXT) & 0xFFFFFF)));
        boolean details = Screen.hasShiftDown();
        var counts = new ArrayList<Component>();
        var ks = model.keys.get(n.key);
        if (ks != null && ks.stored() > 0) {
            counts.add(cardLine(fmt(n.key, ks.stored()) + " ready", MUTED, TOOLTIP));
        }
        long inMachines = model.inMachines(n);
        if (inMachines > 0) {
            boolean queued = st == Status.QUEUED;
            counts.add(cardLine(fmt(n.key, inMachines) + (queued ? " queued" : " in machine"),
                    queued ? WARNING : SUCCESS, TOOLTIP));
        } else if (inMachines < 0) {
            counts.add(cardLine("In machine: unknown", WARNING, TOOLTIP));
        }
        long pending = model.pendingOutput(n);
        if (pending > 0) counts.add(cardLine(fmt(n.key, pending) + " to do", WARNING, TOOLTIP));
        if (!counts.isEmpty()) {
            var line = Component.empty();
            for (int i = 0; i < counts.size(); i++) {
                if (i > 0) line.append(cardLine(" · ", MUTED, TOOLTIP));
                line.append(counts.get(i));
            }
            out.add(line);
        }
        if (details && inMachines < 0) out.add(cardLine("Recipe history unavailable", MUTED, TOOLTIP));
        var s = model.state(n);
        if (s != null) {
            if (s.servedBy() != null) {
                out.add(Component.literal("Outputs go to ").append(s.servedBy())
                        .append(" first").withStyle(style -> style.withColor(tip(WARNING) & 0xFFFFFF)));
            }
            if (s.inMachines() > 0 && s.sinceOutputTicks() >= 20
                    && (details || (s.progressing() == null && s.sinceOutputTicks() >= 600))) {
                out.add(cardLine("Last output: " + fmtDuration(s.sinceOutputTicks() * 50L) + " ago", MUTED, TOOLTIP));
            }
            for (var m : s.machines()) {
                if (model.hasProblem(s) && m.state().problem) {
                    out.add(Component.literal("⚠ ").append(m.name()).append(": " + problemText(m)).withStyle(style -> style.withColor(tip(ERROR) & 0xFFFFFF)));
                }
            }
        } else if (details && n.isLeaf() && inMachines > 0) {
            out.add(cardLine("CPU item total; no recorded recipe", MUTED, TOOLTIP));
        } else if (details && n.isLeaf() && n != model.root) {
            out.add(cardLine("From ME storage; may have an encoded pattern", MUTED, TOOLTIP));
        }
        return out;
    }

    /** Keep controls discoverable without repeating the full shortcut legend on every hover. */
    private static List<Component> hoverHelp(TreeModel model, Node node) {
        if (!Screen.hasShiftDown()) {
            return List.of(cardLine(node == model.focusedNode()
                    ? "Focused · Shift: details" : "Click: focus · Shift: details", ACCENT, TOOLTIP));
        }
        var out = new ArrayList<Component>();
        out.add(cardLine("R: recipes · U: uses", MUTED, TOOLTIP));
        if (!node.isLeaf()) out.add(cardLine("Ctrl+C: copy · Right-click: actions", MUTED, TOOLTIP));
        if (!node.isLeaf() && ClientFeatures.hasProviders())
            out.add(cardLine("P: highlight pattern providers", MUTED, TOOLTIP));
        out.add(cardLine(node == model.focusedNode()
                ? "Focused · Click background to clear" : "Click to focus this branch", ACCENT, TOOLTIP));
        return out;
    }

    /** Show the exact pattern attached to this step, even if its machine is busy with a different recipe. */
    @Nullable
    private static List<Either<FormattedText, TooltipComponent>> patternTooltip(
            TreeModel model, Node node, List<Component> status) {
        var pattern = model.patterns.get(node.patternId);
        if (node.isLeaf() || pattern == null) return null;
        var out = new ArrayList<Either<FormattedText, TooltipComponent>>();
        // Keep progress above the pattern and help below it, including for an unknown/finished count.
        for (var line : status) out.add(Either.left(line));
        var step = model.state(node);
        if (step != null && step.remainingRuns() > 0 && step.inMachines() == 0) {
            var missing = model.missingInputs(node);
            if (missing != null && !missing.isEmpty()) {
                out.add(Either.left(cardLine(waitingLabel(missing.size()), WARNING, TOOLTIP)));
            }
        }
        appendPatternStacks(out, "Inputs / craft", pattern.inputs());
        appendPatternStacks(out, "Outputs / craft", pattern.outputs());
        for (var line : hoverHelp(model, node)) out.add(Either.left(line));
        return out;
    }

    private static void appendPatternStacks(List<Either<FormattedText, TooltipComponent>> out,
            String heading, List<GenericStack> stacks) {
        out.add(Either.left(Component.literal(heading).withStyle(style -> style.withColor(tip(ACCENT) & 0xFFFFFF))));
        if (stacks.isEmpty()) {
            out.add(Either.left(Component.literal("None").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF))));
        }
        for (var stack : stacks) {
            // FULL preserves exact long quantities and the key's fluid units; these are per-pattern amounts.
            var text = Component.literal(stack.what().formatAmount(stack.amount(), AmountFormat.FULL) + " ")
                    .append(stack.what().getDisplayName())
                    .withStyle(style -> style.withColor(tip(TEXT) & 0xFFFFFF));
            out.add(Either.right(new IconLine(stack.what(), text)));
        }
    }

    private static List<Component> chipTooltip(List<MachineInfo> ms) {
        var out = new ArrayList<Component>();
        for (int i = 0; i < Math.min(5, ms.size()); i++) {
            var m = ms.get(i);
            out.add(m.name().copy().withStyle(net.minecraft.network.chat.Style.EMPTY.withColor(tip(i == 0 ? TEXT : MUTED) & 0xFFFFFF)));
            out.add(Component.literal("  " + chipStatus(m)).withStyle(style -> style.withColor(tip(machineRole(m)) & 0xFFFFFF)));
            if (m.target() == SnapshotData.Target.OTHER && m.state() == MachineState.WORKING) {
                var what = m.busyWith().isEmpty() ? Component.literal("other recipe") : m.busyWith().getHoverName();
                out.add(Component.literal("  making ").append(what).withStyle(style -> style.withColor(tip(WARNING) & 0xFFFFFF)));
            }
            if (m.reason() != null) out.add(Component.literal("  ").append(m.reason()).withStyle(style -> style.withColor(tip(ERROR) & 0xFFFFFF)));
            out.add(Component.literal("  " + m.pos().getX() + ", " + m.pos().getY() + ", " + m.pos().getZ()
                    + "  (" + m.dimension().getPath() + ")").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF)));
        }
        if (ms.size() > 5) out.add(Component.literal("…and " + (ms.size() - 5) + " more").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF)));
        out.add(Component.literal("Click to highlight").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF)));
        return out;
    }

    /** Short status text, straight from what the machine reports. */
    private static String chipStatus(MachineInfo m) {
        return switch (m.state()) {
            case WORKING -> m.isPercent() ? "" + m.progress() + "%" : m.maxProgress() > 0
                    ? "" + secs(m.progress()) + " / " + secs(m.maxProgress()) + "s"
                    : "working";
            case IDLE -> "idle";
            case WAITING -> "" + problemText(m);
            case SUSPENDED -> "switched off";
            case NO_FUEL -> "no fuel";
            case OUTPUT_FULL -> "output full";
            case INPUT_FULL -> "input full";
            case UNLOADED -> "not loaded";
            case UNKNOWN -> "(no status)";
        };
    }

    private static Role machineRole(MachineInfo m) {
        return switch (m.state()) {
            case WORKING -> SUCCESS;
            case INPUT_FULL -> WARNING;
            case WAITING, SUSPENDED, NO_FUEL, OUTPUT_FULL -> ERROR;
            case IDLE, UNLOADED, UNKNOWN -> MUTED;
        };
    }

    private static String problemText(MachineInfo m) {
        return switch (m.state()) {
            case WAITING -> m.reason() != null ? m.reason().getString() : "waiting";
            case SUSPENDED -> "switched off";
            case NO_FUEL -> "no fuel";
            case OUTPUT_FULL -> "output full";
            default -> m.state().name().toLowerCase();
        };
    }

    private static String secs(int ticks) {
        return String.format("%.1f", ticks / 20.0);
    }

    private static void drawGraphKey(GuiGraphics g, int x, int y, AEKey key) {
        // AE2's FluidBlitter draws immediately, outside GuiGraphics' buffers. Finish pending card
        // backgrounds first so the managed batch cannot cover fluid/custom-key icons afterwards.
        if (!(key instanceof AEItemKey)) g.flush();
        AEKeyRendering.drawInGui(Minecraft.getInstance(), g, x, y, key);
    }

    private static void drawFlyers(GuiGraphics g, TreeModel model, TreeRenderView view, long now) {
        var pose = g.pose();
        var it = flyers.iterator();
        while (it.hasNext()) {
            var f = it.next();
            float t = (now - f.start) / (float) f.dur;
            if (t < 0) continue;
            if (t >= 1) {
                it.remove();
                continue;
            }
            if (f.pop ? !model.visible(f.node) : !model.visible(f.edge)) continue;
            float px, py, scale;
            if (f.pop) {
                px = f.node.x + TreeModel.NODE_W - 8 + t * 14;
                py = f.node.y + 4 - t * 14;
                scale = 0.55f + 0.25f * (float) Math.sin(t * Math.PI);
            } else {
                // straight along the drawn line, no hop
                float te = t < 0.5f ? 2 * t * t : 1 - (float) Math.pow(-2 * t + 2, 2) / 2;
                float[] pt = along(edgePath(f.edge), te);
                px = pt[0];
                py = pt[1];
                scale = 0.7f;
            }
            float halfSize = 8 * scale;
            if (!view.intersects(px - halfSize, py - halfSize, px + halfSize, py + halfSize)) continue;
            pose.pushPose();
            pose.translate(px, py, 60);
            pose.scale(scale, scale, 1);
            drawGraphKey(g, -8, -8, f.key);
            pose.popPose();
        }
    }

    private static float[] along(int[][] p, float t) {
        float total = 0;
        float[] seg = new float[p.length - 1];
        for (int i = 0; i < seg.length; i++) {
            seg[i] = Math.abs(p[i + 1][0] - p[i][0]) + Math.abs(p[i + 1][1] - p[i][1]);
            total += seg[i];
        }
        float d = t * total;
        for (int i = 0; i < seg.length; i++) {
            if (d <= seg[i] || i == seg.length - 1) {
                float k = seg[i] == 0 ? 0 : Math.min(1, d / seg[i]);
                return new float[] { p[i][0] + (p[i + 1][0] - p[i][0]) * k, p[i][1] + (p[i + 1][1] - p[i][1]) * k };
            }
            d -= seg[i];
        }
        return new float[] { p[p.length - 1][0], p[p.length - 1][1] };
    }

    /** Same info as AE2's own CPU tooltip: name, storage, co-processors, current job, progress + time. */
    private static List<com.mojang.datafixers.util.Either<net.minecraft.network.chat.FormattedText,
            net.minecraft.world.inventory.tooltip.TooltipComponent>> cpuTooltipRich(
            CraftingStatusMenu.CraftingCpuListEntry cpu, String name) {
        var out = new ArrayList<com.mojang.datafixers.util.Either<net.minecraft.network.chat.FormattedText,
                net.minecraft.world.inventory.tooltip.TooltipComponent>>();
        var lines = cpuTooltip(cpu, name);
        var job = cpu.currentJob();
        for (int i = 0; i < lines.size(); i++) {
            // the "Crafting N <item>" line gets the item's icon in front of it
            if (job != null && i == lines.size() - 2) out.add(com.mojang.datafixers.util.Either.right(new IconLine(job.what(), lines.get(i))));
            else out.add(com.mojang.datafixers.util.Either.left(lines.get(i)));
        }
        return out;
    }

    private static List<Component> cpuTooltip(CraftingStatusMenu.CraftingCpuListEntry cpu, String name) {
        final int num = tip(ACCENT), progress = tip(SUCCESS);
        var out = new ArrayList<Component>();
        out.add(Component.literal(name).withStyle(style -> style.withColor(tip(TEXT) & 0xFFFFFF)));
        long kb = cpu.storage() / 1024;
        String storage = cpu.storage() % 1024 == 0 && kb > 0
                ? (kb >= 1024 && kb % 1024 == 0 ? (kb / 1024) + "M" : kb + "k") : String.valueOf(cpu.storage());
        out.add(Component.literal(storage).withStyle(s -> s.withColor(num & 0xFFFFFF))
                .append(Component.literal(" Storage").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF))));
        if (cpu.coProcessors() > 0) {
            out.add(Component.literal(String.valueOf(cpu.coProcessors())).withStyle(s -> s.withColor(num & 0xFFFFFF))
                    .append(Component.literal(" Co-Processors").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF))));
        }
        var job = cpu.currentJob();
        if (job != null) {
            out.add(Component.literal("Crafting ").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF))
                    .append(Component.literal(fmt(job.what(), job.amount())).withStyle(s -> s.withColor(num & 0xFFFFFF)))
                    .append(Component.literal(" ").append(job.what().getDisplayName()).withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF))));
            out.add(Component.literal("Crafted ").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF))
                    .append(Component.literal(String.format("%.2f%%", cpu.progress() * 100)).withStyle(s -> s.withColor(progress & 0xFFFFFF)))
                    .append(Component.literal(" in ").withStyle(style -> style.withColor(tip(MUTED) & 0xFFFFFF)))
                    .append(Component.literal(shortDuration(TimeUnit.NANOSECONDS.toMillis(cpu.elapsedTimeNanos())))
                            .withStyle(s -> s.withColor(num & 0xFFFFFF))));
        }
        return out;
    }

    private static String shortDuration(long ms) {
        long s = ms / 1000, h = s / 3600, m = (s / 60) % 60;
        if (h > 0) return h + "h" + m + "m";
        if (m > 0) return m + "m" + (s % 60) + "s";
        return (s % 60) + "s";
    }

    // ---- AE2-style CPU list, with Lattice theme colours
    private static final net.minecraft.resources.ResourceLocation AE_STATES =
            new net.minecraft.resources.ResourceLocation("ae2", "textures/guis/states.png");
    private static int cpuScroll;
    private static int cpuListX, cpuListY, cpuListW, cpuListH;

    /** AE2-style CPU list (no extra window frame), filling the side column from top to bottom. */
    private static void drawAeCpuList(GuiGraphics g, Font font, CraftingStatusMenu sm, int px, int py, int bottom,
            int mx, int my) {
        var mc = Minecraft.getInstance();
        var pose = g.pose();
        g.drawString(font, Component.translatable("gui.ae2.CraftingCPUs"), px + 1, py + 1, ink(TEXT, PANEL), false);

        // sunken list box: rows (67 wide buttons) + scrollbar track, same look as AE2's texture
        int bx0 = px, by0 = py + 12, rowsW = 69, trackW = 14, bx1 = bx0 + 2 + rowsW + trackW, by1 = bottom;
        cpuListX = bx0; cpuListY = by0; cpuListW = bx1 - bx0; cpuListH = by1 - by0;
        g.fill(bx0, by0, bx1, by1, theme.border());
        g.fill(bx0 + 1, by0 + 1, bx1, by1, theme.bevel());
        int rx0 = bx0 + 1, ry0 = by0 + 1, rx1 = rx0 + rowsW, ry1 = by1 - 1;
        g.fill(rx0, ry0, rx1, ry1, theme.fill(CANVAS));
        int rows = Math.max(1, (ry1 - ry0) / 23);
        for (int r = 1; r <= rows; r++) {
            int sy = ry0 + r * 23 - 1;
            if (sy < ry1) g.fill(rx0, sy, rx1, sy + 1, theme.border());
        }
        int tx0 = rx1 + 1, tx1 = bx1 - 1;
        g.fill(tx0, ry0, tx1, ry1, theme.fill(Surface.SLOT));

        var all = sm.cpuList.cpus();
        int hidden = Math.max(0, all.size() - rows);
        cpuScroll = Math.max(0, Math.min(cpuScroll, hidden));
        int trackH = ry1 - ry0;
        int handleY = ry0 + (hidden == 0 ? 0 : (int) ((trackH - 15) * (cpuScroll / (float) hidden)));
        bevel(g, tx0, handleY, tx1, handleY + 15, theme.fill(BUTTON), theme.bevel(), theme.border());

        int x = rx0 + 1, y = ry0;
        int selected = sm.getSelectedCpuSerial();
        for (int i = cpuScroll; i < Math.min(all.size(), cpuScroll + rows); i++) {
            var cpu = all.get(i);
            boolean sel = cpu.serial() == selected;
            boolean hover = mx >= x && mx < x + 67 && my >= y && my < y + 22;
            Surface row = sel ? SELECTED : hover ? BUTTON_HOVER : BUTTON;
            bevel(g, x, y, x + 67, y + 22, theme.fill(row), sel ? ink(ACCENT, row) : theme.bevel(), theme.border());

            String name = cpu.name() != null ? cpu.name().getString() : "CPU #" + cpu.serial();
            pose.pushPose();
            pose.translate(x + 3, y + 3, 0);
            pose.scale(0.8f, 0.8f, 1);
            g.drawString(font, font.plainSubstrByWidth(name, 76), 0, 0, ink(TEXT, row), false);
            pose.popPose();

            // info bar at 60% scale, like AE2
            pose.pushPose();
            pose.translate(x + 2, y + 22 - 12, 0);
            pose.scale(0.6f, 0.6f, 1);
            int ix = 0;
            var job = cpu.currentJob();
            if (job != null) {
                g.blit(AE_STATES, ix, 0, 48, 144, 16, 16, 256, 256);          // craft hammer
                ix += 16 + 2;
                String amt = job.what().formatAmount(job.amount(), AmountFormat.SLOT);
                g.drawString(font, amt, ix, 4, ink(TEXT, row), false);
                ix += font.width(amt) + 1;
                AEKeyRendering.drawInGui(mc, g, ix, 0, job.what());
            } else {
                g.blit(AE_STATES, ix, 0, 64, 64, 16, 16, 256, 256);           // storage level icon
                ix += 16 + 1;
                String st = TreeActions.formatStorage(cpu.storage());
                g.drawString(font, st, ix, 4, ink(TEXT, row), false);
                ix += font.width(st) + 1;
                if (cpu.coProcessors() > 0) {
                    g.blit(AE_STATES, ix, 0, 64, 16, 16, 16, 256, 256);       // co-processor icon
                    ix += 16;
                    g.drawString(font, String.valueOf(cpu.coProcessors()), ix, 4, ink(TEXT, row), false);
                }
            }
            pose.popPose();
            if (job != null) {
                int progress = (int) (cpu.progress() * (67 - 1));
                g.fill(x + 1, y + 22 - 2, x + progress, y + 22 - 1, ink(ACCENT, row));
            }

            int serial = cpu.serial();
            hits.add(new Hit(x, y, x + 67, y + 22, () -> selectCpu(sm, serial), null, cpuTooltipRich(cpu, name)));
            y += 22 + 1;
        }
    }

    static void selectCpu(CraftingStatusMenu menu, int serial) {
        if (serial == menu.getSelectedCpuSerial()) return;
        popup = Popup.NONE;
        ClientFeatures.reset();
        menu.selectCpu(serial);
        ClientState.MODEL.clear();
        ClientState.resubscribe();
        needFit = true;
        flyers.clear();
    }

    private static boolean overCpuList(double mx, double my) {
        return mx >= cpuListX && mx < cpuListX + cpuListW && my >= cpuListY && my < cpuListY + cpuListH;
    }

    private static int popupLeft, popupTop, popupRight, popupBottom;

    private static String machineLocation(MachineInfo machine) {
        var mc = Minecraft.getInstance();
        return TreeActions.location(machine, mc.level == null ? null : mc.level.dimension().location(),
                mc.player == null ? null : mc.player.blockPosition());
    }

    private static List<Component> edgeTooltip(TreeModel model, Edge edge) {
        var step = model.state(edge.to);
        var lines = new ArrayList<Component>();
        lines.add(edge.key.getDisplayName().copy());
        lines.add(Component.literal(edge.key.formatAmount(edge.perRun, AmountFormat.FULL) + " per craft"));
        if (step != null) lines.add(Component.literal(edge.key.formatAmount(model.remainingNeed(edge), AmountFormat.FULL)
                + " for " + step.remainingRuns() + " remaining dispatches"));
        lines.add(Component.literal("Used by: ").append(edge.to.key.getDisplayName()));
        lines.add(Component.literal("R: recipes · U: uses").withStyle(s -> s.withColor(tip(MUTED) & 0xFFFFFF)));
        return lines;
    }

    private static void openPopup(Popup type, int pattern, int x, int y) {
        popup = type;
        popupHits.clear();
        popupPattern = pattern;
        popupJob = ClientState.MODEL.jobUid;
        popupScroll = popupMaxScroll = 0;
        popupX = x;
        popupY = y;
        interaction.cancel();
    }

    private static void openRaw(int pattern) {
        if (!ClientState.MODEL.hasJob) return;
        openPopup(Popup.RAW, pattern, mouseX, mouseY);
        ClientFeatures.requestRaw(pattern);
    }

    private static void openProviders(int pattern, boolean quick) {
        if (!ClientState.MODEL.hasJob) return;
        openPopup(Popup.PROVIDERS, pattern, mouseX, mouseY);
        quickProviders = quick;
        keepProvidersOpen = Screen.hasShiftDown();
        ClientFeatures.requestProviders(pattern);
    }

    static void onProviders(ProviderNetwork.Result result) {
        if (popup != Popup.PROVIDERS || !active(Minecraft.getInstance().screen)
                || result.request().job() != popupJob || result.request().pattern() != popupPattern) return;
        if (quickProviders && !result.entries().isEmpty() && result.message().isEmpty()) {
            popup = Popup.NONE;
            highlightProviders(result.entries(), keepProvidersOpen);
        }
    }

    private static void copyPattern(int pattern) {
        var info = ClientState.MODEL.patterns.get(pattern);
        if (info == null) return;
        Minecraft.getInstance().keyboardHandler.setClipboard(TreeActions.patternText(info));
        notice = "Pattern copied to clipboard";
        noticeUntil = Util.getMillis() + 2200;
        popup = Popup.NONE;
    }

    private static void popupButton(GuiGraphics g, Font font, int x, int y, int width, String label,
            int mx, int my, Runnable action) {
        Surface surface = mx >= x && mx < x + width && my >= y && my < y + 16 ? BUTTON_HOVER : BUTTON;
        bevel(g, x, y, x + width, y + 16, theme.fill(surface), theme.bevel(), theme.border());
        g.drawString(font, font.plainSubstrByWidth(label, width - 8), x + 4, y + 4, ink(TEXT, surface), false);
        popupHits.add(new Hit(x, y, x + width, y + 16, action, null));
    }

    private static void drawPopup(GuiGraphics g, Font font, int mx, int my, int sw, int sh) {
        var model = ClientState.MODEL;
        if (!model.hasJob || model.jobUid != popupJob) { popup = Popup.NONE; return; }
        beginUiLayer(g);
        hoverPanel = null;
        hoverPattern = null;
        hoveredNode = null;
        hoveredKey = null;
        var step = model.states.get(popupPattern);
        int width = Math.min(popup == Popup.RECIPE ? 220 : 440, sw - 20);
        boolean providerAction = popup == Popup.RECIPE && ClientFeatures.hasProviders();
        int height = popup == Popup.RECIPE ? (providerAction ? 95 : 74) : popup == Popup.MACHINES
                ? Math.min(sh - 24, 46 + (step == null ? 1 : step.machines().size()) * 36) : Math.min(390, sh - 24);
        if (popup == Popup.PROVIDERS) {
            var result = ClientFeatures.providers;
            int rows = result == null ? 1 : Math.max(1, result.entries().size());
            int extra = result == null || result.message().isEmpty() ? 0
                    : 5 + font.split(Component.literal(result.message()), width - 16).size() * 10;
            height = Math.min(height, 54 + rows * 36 + extra);
        }
        boolean centered = popup == Popup.RAW || popup == Popup.PROVIDERS;
        int x = centered ? (sw - width) / 2 : Math.max(10, Math.min(sw - width - 10, popupX));
        int y = centered ? (sh - height) / 2 : Math.max(10, Math.min(sh - height - 10, popupY));
        popupLeft = x; popupTop = y; popupRight = x + width; popupBottom = y + height;
        var pose = g.pose();
        pose.pushPose();
        pose.translate(0, 0, 100);
        bevel(g, x, y, x + width, y + height, theme.fill(TOOLTIP), tip(ACCENT), theme.border());
        String title = switch (popup) {
            case MACHINES -> "Associated machines";
            case RAW -> "Raw resources";
            case PROVIDERS -> popupPattern == ProviderNetwork.WHOLE_JOB ? "Pattern providers · whole job" : "Pattern providers · this recipe";
            default -> "Recipe actions";
        };
        g.drawString(font, title, x + 7, y + 7, tip(TEXT), false);
        popupButton(g, font, x + width - 24, y + 3, 19, "x", mx, my, () -> popup = Popup.NONE);
        if (popup == Popup.RECIPE) {
            popupButton(g, font, x + 7, y + 27, width - 14, "Copy pattern", mx, my, () -> copyPattern(popupPattern));
            popupButton(g, font, x + 7, y + 48, width - 14, "Raw resources · per craft", mx, my, () -> openRaw(popupPattern));
            if (providerAction) popupButton(g, font, x + 7, y + 69, width - 14, "Pattern providers (P)", mx, my,
                    () -> openProviders(popupPattern, false));
        } else if (popup == Popup.PROVIDERS) {
            drawProviders(g, font, x, y, width, height, mx, my);
        } else if (popup == Popup.MACHINES) {
            int top = y + 25, bottom = y + height - 17;
            var machines = step == null ? List.<MachineInfo>of() : step.machines();
            popupMaxScroll = Math.max(0, machines.size() * 36 - (bottom - top));
            popupScroll = Math.min(popupScroll, popupMaxScroll);
            PanelRequest hovered = null;
            g.enableScissor(x + 2, top, x + width - 2, bottom);
            for (int i = 0; i < machines.size(); i++) {
                var machine = machines.get(i);
                int ry = top + i * 36 - popupScroll;
                if (ry + 36 <= top || ry >= bottom) continue;
                boolean over = mx >= x + 4 && mx < x + width - 4 && my >= Math.max(top, ry) && my < Math.min(bottom, ry + 35);
                Surface surface = over ? CHIP_HOVER : CHIP;
                g.fill(x + 4, ry, x + width - 4, ry + 35, theme.fill(surface));
                g.renderItem(machine.icon(), x + 8, ry + 7);
                g.drawString(font, font.plainSubstrByWidth(machine.name().getString(), width - 40), x + 30, ry + 3, ink(TEXT, surface), false);
                String pos = machine.pos().getX() + ", " + machine.pos().getY() + ", " + machine.pos().getZ();
                g.drawString(font, font.plainSubstrByWidth(chipStatus(machine) + " · " + pos, width - 40), x + 30, ry + 13, ink(machineRole(machine), surface), false);
                g.drawString(font, font.plainSubstrByWidth(machineLocation(machine), width - 40), x + 30, ry + 23, ink(MUTED, surface), false);
                popupHits.add(new Hit(x + 4, Math.max(top, ry), x + width - 4, Math.min(bottom, ry + 35), () -> {
                    var current = ClientState.MODEL.states.get(popupPattern);
                    if (current == null) return;
                    for (var candidate : current.machines()) {
                        if (candidate.pos().equals(machine.pos()) && candidate.dimension().equals(machine.dimension())) {
                            highlight(candidate, Screen.hasShiftDown());
                            return;
                        }
                    }
                }, null));
                if (over) hovered = new PanelRequest(machine, step, machine.workingOnThisStep(step.inMachines()));
            }
            g.disableScissor();
            g.drawString(font, "Click to highlight · Shift-click keeps open", x + 7, y + height - 12, tip(MUTED), false);
            if (hovered != null) drawMachinePanel(g, font, hovered, mx, my, sw, sh);
        } else {
            ClientFeatures.checkTimeout();
            var data = ClientFeatures.raw;
            int top = y + 26, bottom = y + height - 29;
            int cy = top - popupScroll;
            g.enableScissor(x + 2, top, x + width - 2, bottom);
            if (data == null) cy = popupText(g, font, "Checking the network's encoded patterns…", x + 8, cy, width - 16);
            else if (!data.error().isEmpty()) cy = popupText(g, font, data.error(), x + 8, cy, width - 16);
            else {
                if (data.target() != null) cy = popupText(g, font, data.target().what().formatAmount(data.target().amount(), AmountFormat.FULL)
                        + " " + data.target().what().getDisplayName().getString(), x + 8, cy, width - 16);
                cy = popupText(g, font, "From scratch · encoded batches, ignoring stored intermediates.", x + 8, cy, width - 16);
                cy = popupText(g, font, "Raw = no producing encoded pattern in this network.", x + 8, cy, width - 16);
                if (data.choices()) cy = popupText(g, font, "Alternative patterns or ingredients exist. Totals follow one encoded route and may differ for another route.", x + 8, cy, width - 16);
                cy = popupStacks(g, font, "Raw inputs", data.raw(), x + 8, cy + 3, width - 16, mx, my, top, bottom);
                if (!data.surplus().isEmpty()) cy = popupStacks(g, font, "Surplus / returned tools", data.surplus(), x + 8, cy + 6, width - 16, mx, my, top, bottom);
            }
            popupMaxScroll = Math.max(0, cy + popupScroll - top - (bottom - top));
            popupScroll = Math.min(popupScroll, popupMaxScroll);
            g.disableScissor();
            popupButton(g, font, x + 7, y + height - 22, 82, "Copy totals", mx, my, TreeOverlay::copyRaw);
            popupButton(g, font, x + 94, y + height - 22, 58, "Refresh", mx, my, () -> { popupScroll = 0; ClientFeatures.requestRaw(popupPattern); });
            if (popupMaxScroll > 0) g.drawString(font, "Scroll for more", x + width - 91, y + height - 17, tip(MUTED), false);
        }
        pose.popPose();
    }

    private static void drawProviders(GuiGraphics g, Font font, int x, int y, int width, int height, int mx, int my) {
        ClientFeatures.checkTimeout();
        var data = ClientFeatures.providers;
        int top = y + 25, bottom = y + height - 29;
        if (data == null) {
            popupText(g, font, "Locating pattern providers…", x + 8, top, width - 16);
            return;
        }
        if (!data.message().isEmpty()) top = popupText(g, font, data.message(), x + 8, top, width - 16);
        var entries = data.entries();
        var mc = Minecraft.getInstance();
        var dim = mc.level == null ? null : mc.level.dimension().location();
        var player = mc.player == null ? null : mc.player.blockPosition();
        int rowHeight = 36;
        popupMaxScroll = Math.max(0, entries.size() * rowHeight - (bottom - top));
        popupScroll = Math.min(popupMaxScroll, popupScroll);
        g.enableScissor(x + 2, top, x + width - 2, bottom);
        for (int i = popupScroll / rowHeight; i < entries.size(); i++) {
            int ry = top + i * rowHeight - popupScroll;
            if (ry >= bottom) break;
            var entry = entries.get(i);
            var loc = entry.location();
            var row = new Hit(x + 4, Math.max(top, ry), x + width - 4, Math.min(bottom, ry + rowHeight - 1),
                    () -> highlightProviders(List.of(entry), Screen.hasShiftDown()), null);
            popupHits.add(row);
            Surface surface = row.contains(mx, my) ? CHIP_HOVER : CHIP;
            g.fill(x + 4, ry, x + width - 4, ry + rowHeight - 1, theme.fill(surface));
            var pattern = ClientState.MODEL.patterns.get(entry.firstPattern());
            String recipe = "";
            if (pattern != null && pattern.primaryOutput() != null) {
                var key = pattern.primaryOutput().what();
                drawGraphKey(g, x + 9, ry + 9, key);
                recipe = key.getDisplayName().getString();
                if (entry.patterns() > 1) recipe = entry.patterns() + " recipes · " + recipe + "…";
            }
            String side = loc.side() == null ? "" : " · " + loc.side().getName() + " face";
            String where = TreeActions.location(loc.pos(), loc.dimension(), dim, player);
            int available = width - 40;
            g.drawString(font, font.plainSubstrByWidth(entry.name() + side, available), x + 30, ry + 3, ink(TEXT, surface), false);
            g.drawString(font, font.plainSubstrByWidth(recipe, available), x + 30, ry + 13, ink(ACCENT, surface), false);
            g.drawString(font, font.plainSubstrByWidth(loc.pos().toShortString() + " · " + where, available),
                    x + 30, ry + 23, ink(MUTED, surface), false);
        }
        g.disableScissor();
        if (popupMaxScroll > 0) {
            int track = bottom - top;
            int thumb = Math.max(8, track * track / (entries.size() * rowHeight));
            int offset = popupScroll * (track - thumb) / popupMaxScroll;
            g.fill(x + width - 4, top + offset, x + width - 2, top + offset + thumb, tip(ACCENT));
        }
        if (!entries.isEmpty()) {
            String all = "Highlight all (" + entries.size() + ")";
            int buttonWidth = font.width(all) + 12;
            popupButton(g, font, x + 7, y + height - 22, buttonWidth, all, mx, my,
                    () -> highlightProviders(entries, Screen.hasShiftDown()));
            String hint = "Click one · Shift keeps open";
            if (width > buttonWidth + font.width(hint) + 86)
                g.drawString(font, hint, x + buttonWidth + 15, y + height - 17, tip(MUTED), false);
        }
        popupButton(g, font, x + width - 61, y + height - 22, 54, "Refresh", mx, my,
                () -> openProviders(popupPattern, false));
    }

    private static int popupText(GuiGraphics g, Font font, String text, int x, int y, int width) {
        for (var line : font.split(Component.literal(text), width)) { g.drawString(font, line, x, y, tip(TEXT), false); y += 10; }
        return y + 5;
    }

    private static int popupStacks(GuiGraphics g, Font font, String heading, List<GenericStack> stacks,
            int x, int y, int width, int mx, int my, int top, int bottom) {
        g.drawString(font, heading, x, y, tip(ACCENT), false);
        y += 14;
        if (stacks.isEmpty()) return popupText(g, font, "None", x, y, width);
        var sorted = new ArrayList<>(stacks);
        sorted.sort(java.util.Comparator.comparing(stack -> stack.what().getDisplayName().getString()));
        for (var stack : sorted) {
            int start = y;
            AEKeyRendering.drawInGui(Minecraft.getInstance(), g, x, y, stack.what());
            y = Math.max(start + 21, popupText(g, font, stack.what().formatAmount(stack.amount(), AmountFormat.FULL)
                    + " " + stack.what().getDisplayName().getString(), x + 21, y + 3, width - 21));
            if (mx >= x && mx < x + width && my >= Math.max(top, start) && my < Math.min(bottom, y)) hoveredKey = stack.what();
        }
        return y;
    }

    private static void copyRaw() {
        var data = ClientFeatures.raw;
        if (data == null || !data.error().isEmpty()) return;
        var text = new StringBuilder("Lattice raw resources (from scratch; stored stock ignored)\n");
        if (data.target() != null) text.append("For ").append(data.target().what().formatAmount(data.target().amount(), AmountFormat.FULL))
                .append(' ').append(data.target().what().getDisplayName().getString()).append('\n');
        text.append("Raw means no producing encoded network pattern.\n");
        if (data.choices()) text.append("Alternative patterns/ingredients exist; totals follow one encoded route.\n");
        for (int i = 0; i < 2; i++) {
            var group = i == 0 ? data.raw() : data.surplus();
            text.append(i == 0 ? "Raw inputs:\n" : "Surplus / returned tools:\n");
            for (var stack : group) text.append("  ").append(stack.what().formatAmount(stack.amount(), AmountFormat.FULL))
                    .append(' ').append(stack.what().getDisplayName().getString()).append('\n');
        }
        Minecraft.getInstance().keyboardHandler.setClipboard(TreeActions.plainText(text.toString()));
        notice = "Raw resource totals copied";
        noticeUntil = Util.getMillis() + 2200;
    }

    // ============================================================================================
    // input

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre e) {
        if (!active(e.getScreen())) return;
        e.setCanceled(true);
        interaction.cancel();
        double mx = e.getMouseX(), my = e.getMouseY();
        if (popup != Popup.NONE) {
            if (e.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                for (var hit : popupHits) if (hit.contains(mx, my)) { playClick(); hit.click.run(); return; }
            }
            if (mx < popupLeft || mx >= popupRight || my < popupTop || my >= popupBottom) popup = Popup.NONE;
            return;
        }
        if (inGraph(mx, my)) {
            for (var hit : chipHits) if (hit.contains(mx, my)) {
                if (e.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT || e.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT && mx >= hit.moreX) {
                    openPopup(Popup.MACHINES, hit.pattern, (int) mx, (int) my);
                    return;
                }
                if (e.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) { highlight(hit.machine, Screen.hasShiftDown()); return; }
            }
            if (e.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                var node = ClientState.MODEL.nodeAt((mx - gx0) / camera.zoom + camera.x, (my - gy0) / camera.zoom + camera.y);
                if (node != null && !node.isLeaf()) { openPopup(Popup.RECIPE, node.patternId, (int) mx, (int) my); return; }
            }
        }
        if (e.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            for (var hit : hits) {
                if (hit.contains(mx, my) && hit.click != null) {
                    playClick();
                    hit.click.run();
                    return;
                }
            }
        }
        if (inGraph(mx, my)) {
            interaction.press(ClientState.MODEL, camera, e.getButton(), mx - gx0, my - gy0);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre e) {
        if (!active(e.getScreen())) return;
        e.setCanceled(true);
        if (popup != Popup.NONE) return;
        double mx = e.getMouseX(), my = e.getMouseY();
        if (interaction.release(ClientState.MODEL, camera, e.getButton(), mx - gx0, my - gy0, inGraph(mx, my))) {
            playClick();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseDragged(ScreenEvent.MouseDragged.Pre e) {
        if (!active(e.getScreen())) return;
        e.setCanceled(true);
        if (popup != Popup.NONE) return;
        interaction.drag(camera, e.getMouseX() - gx0, e.getMouseY() - gy0);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre e) {
        if (!active(e.getScreen())) return;
        e.setCanceled(true);
        if (popup != Popup.NONE) {
            popupScroll = Math.max(0, Math.min(popupMaxScroll, popupScroll + (e.getScrollDelta() > 0 ? -24 : 24)));
            return;
        }
        double mx = e.getMouseX(), my = e.getMouseY();
        if (overCpuList(mx, my)) {
            cpuScroll += e.getScrollDelta() > 0 ? -1 : 1;
            return;
        }
        if (!inGraph(mx, my)) return;
        camera.zoomAt(mx - gx0, my - gy0, e.getScrollDelta() > 0 ? 1.12f : 1 / 1.12f);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onKeyPressed(ScreenEvent.KeyPressed.Pre e) {
        if (!active(e.getScreen())) return;
        int key = e.getKeyCode();
        var mc = Minecraft.getInstance();
        if ((key == GLFW.GLFW_KEY_R || key == GLFW.GLFW_KEY_U) && hoveredKey != null) {
            e.setCanceled(true);
            if (!dev.ae2lattice.client.compat.EmiRecipeView.browse(hoveredKey, key == GLFW.GLFW_KEY_U)) {
                notice = "EMI is unavailable for this ingredient";
                noticeUntil = Util.getMillis() + 2200;
            }
            return;
        }
        if (popup != Popup.NONE) {
            e.setCanceled(true);
            if (key == GLFW.GLFW_KEY_ESCAPE) popup = Popup.NONE;
            return;
        }
        if (key == GLFW.GLFW_KEY_C && Screen.hasControlDown()) {
            var node = hoveredNode != null ? hoveredNode : ClientState.MODEL.focusedNode();
            if (node != null) copyPattern(node.patternId);
            e.setCanceled(true);
            return;
        }
        if (key == GLFW.GLFW_KEY_P && !Screen.hasControlDown() && !Screen.hasAltDown()) {
            var node = hoverPanel != null ? ClientState.MODEL.byPattern.get(hoverPanel.step().id())
                    : hoveredNode != null ? hoveredNode : ClientState.MODEL.focusedNode();
            if (node != null && !node.isLeaf()) {
                e.setCanceled(true);
                openProviders(node.patternId, true);
                return;
            }
        }
        if (key == GLFW.GLFW_KEY_ESCAPE || mc.options.keyInventory.matches(key, e.getScanCode())) return; // let it close
        e.setCanceled(true);
        if (key == GLFW.GLFW_KEY_F) needFit = true;
        if (key == GLFW.GLFW_KEY_G) setTreeMode(false);
        if (key == GLFW.GLFW_KEY_T) LatticeConfig.cycleTheme();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onCharTyped(ScreenEvent.CharacterTyped.Pre e) {
        if (active(e.getScreen())) e.setCanceled(true);
    }

    private static boolean inGraph(double x, double y) {
        return x >= gx0 && x < gx1 && y >= gy0 && y < gy1;
    }

    private static void highlight(MachineInfo m, boolean keepOpen) {
        highlightAt(m.pos(), m.dimension(), m.name(), keepOpen);
    }

    private static void highlightAt(net.minecraft.core.BlockPos pos, net.minecraft.resources.ResourceLocation dim,
            Component name, boolean keepOpen) {
        playClick();
        Highlighter.highlight(pos, dim, LatticeConfig.HIGHLIGHT_SECONDS.get());
        announceHighlight(pos, dim, name, keepOpen);
    }

    private static void highlightProviders(List<ProviderNetwork.Entry> providers, boolean keepOpen) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || providers.isEmpty()) return;
        int here = 0;
        for (var provider : providers) {
            Highlighter.highlightProvider(provider.location(), LatticeConfig.HIGHLIGHT_SECONDS.get());
            if (provider.location().dimension().equals(mc.level.dimension().location())) here++;
        }
        if (providers.size() == 1) {
            var provider = providers.get(0);
            var loc = provider.location();
            String side = loc.side() == null ? "" : " (" + loc.side().getName() + " face)";
            announceHighlight(loc.pos(), loc.dimension(), Component.literal(provider.name() + side), keepOpen);
        } else {
            String message = "Highlighted " + providers.size() + " pattern providers";
            if (here != providers.size()) message += " (" + here + " in this dimension)";
            mc.player.displayClientMessage(Component.literal("[Lattice] " + message).withStyle(ChatFormatting.AQUA), false);
            if (!keepOpen && LatticeConfig.CLOSE_ON_HIGHLIGHT.get()) mc.player.closeContainer();
        }
    }

    private static void announceHighlight(net.minecraft.core.BlockPos pos, net.minecraft.resources.ResourceLocation dim,
            Component name, boolean keepOpen) {
        var mc = Minecraft.getInstance();
        if (mc.player != null) {
            var here = mc.level != null && mc.level.dimension().location().equals(dim);
            var msg = Component.literal("[Lattice] ").withStyle(ChatFormatting.AQUA)
                    .append(name.copy().withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(" at " + pos.toShortString())
                            .withStyle(ChatFormatting.GRAY));
            if (here) {
                double dist = Math.sqrt(mc.player.blockPosition().distSqr(pos));
                msg.append(Component.literal(" (" + (int) dist + " blocks)").withStyle(ChatFormatting.DARK_GRAY));
            } else {
                msg.append(Component.literal(" in " + dim).withStyle(ChatFormatting.YELLOW));
            }
            mc.player.displayClientMessage(msg, false);
            if (!keepOpen && LatticeConfig.CLOSE_ON_HIGHLIGHT.get()) mc.player.closeContainer();
        }
    }

    // ============================================================================================
    // helpers

    private static void fit(TreeModel m) {
        if (camera.fit(m, gx1 - gx0, gy1 - gy0)) needFit = false;
    }

    private static int headerButton(GuiGraphics g, Font font, int right, String label, int mx, int my,
            Runnable click, List<Component> tooltip) {
        int w = font.width(label) + 12;
        if (right - w < headerLeft) { right = px1 - 8; headerRow++; }
        int x0 = right - w, y0 = py0 + 18 + headerRow * 18, x1 = right, y1 = y0 + 15;
        boolean hov = mx >= x0 && mx < x1 && my >= y0 && my < y1;
        Surface surface = hov ? BUTTON_HOVER : BUTTON;
        bevel(g, x0, y0, x1, y1, theme.fill(surface), theme.bevel(), theme.border());
        g.drawString(font, label, x0 + (w - font.width(label)) / 2, y0 + (y1 - y0 - 8) / 2, ink(TEXT, surface), false);
        hits.add(new Hit(x0, y0, x1, y1, click, tooltip));
        return x0 - 3;
    }

    private static int legend(GuiGraphics g, Font font, int x, int y, int color, String label) {
        g.fill(x, y, x + 10, y + 8, theme.border());
        g.fill(x + 1, y + 1, x + 9, y + 7, color);
        g.drawString(font, label, x + 13, y, ink(TEXT, PANEL), false);
        return x + 13 + font.width(label) + 10;
    }

    private static void drawDots(GuiGraphics g, TreeRenderView view) {
        int step = view.dotStep();
        if (step == 0) return;
        int ox = Math.floorMod(Math.round(-camera.x * camera.zoom), step);
        int oy = Math.floorMod(Math.round(-camera.y * camera.zoom), step);
        for (int x = gx0 + ox; x < gx1; x += step)
            for (int y = gy0 + oy; y < gy1; y += step) g.fill(x, y, x + 1, y + 1, theme.dots());
    }

    private static void centered(GuiGraphics g, Font font, String s, int color) {
        g.drawString(font, s, (gx0 + gx1 - font.width(s)) / 2, (gy0 + gy1) / 2 - 8, color, false);
    }

    private static void centered2(GuiGraphics g, Font font, String s) {
        g.drawString(font, s, (gx0 + gx1 - font.width(s)) / 2, (gy0 + gy1) / 2 + 4, ink(MUTED, CANVAS), false);
    }

    private static void bevel(GuiGraphics g, int x0, int y0, int x1, int y1, int fill, int tl, int br) {
        g.fill(x0, y0, x1, y1, br);
        g.fill(x0, y0, x1 - 1, y1 - 1, tl);
        g.fill(x0 + 1, y0 + 1, x1 - 1, y1 - 1, fill);
    }

    /** Item renderers add their own Z offsets. Finish the previous layer and discard its depth,
     * rather than escalating popup Z until nested icons exceed Minecraft's GUI projection. */
    private static void beginUiLayer(GuiGraphics g) {
        g.flush();
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    private static void line(GuiGraphics g, int x1, int y1, int x2, int y2, int col) {
        if (y1 == y2) g.fill(Math.min(x1, x2), y1, Math.max(x1, x2) + 1, y1 + 1, col);
        else g.fill(x1, Math.min(y1, y2), x1 + 1, Math.max(y1, y2) + 1, col);
    }

    private static void dashed(GuiGraphics g, int x1, int y1, int x2, int y2, int off, int col) {
        boolean horiz = y1 == y2;
        int a = horiz ? x1 : y1, b = horiz ? x2 : y2;
        int dir = b >= a ? 1 : -1;
        int len = Math.abs(b - a);
        for (int d = -off; d < len; d += 8) {
            int s0 = Math.max(0, d), s1 = Math.min(len, d + 5);
            if (s1 <= s0) continue;
            int p0 = a + dir * s0, p1 = a + dir * s1;
            if (horiz) g.fill(Math.min(p0, p1), y1 - 1, Math.max(p0, p1), y1 + 2, col);
            else g.fill(x1 - 1, Math.min(p0, p1), x1 + 2, Math.max(p0, p1), col);
        }
    }

    private static String fmt(AEKey key, long amount) {
        return key.formatAmount(amount, AmountFormat.SLOT);
    }

    private static String fmtDuration(long ms) {
        long s = ms / 1000;
        if (s < 60) return s + "s";
        if (s < 3600) return String.format("%d:%02d", s / 60, s % 60);
        return String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
    }

    private static String fmtDurationPrecise(long ms) {
        if (ms < 10_000) return String.format("%.1fs", ms / 1000.0);
        return fmtDuration(ms);
    }

    private static void playClick() {
        Minecraft.getInstance().getSoundManager().play(
                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                        net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0f));
    }

    private TreeOverlay() {}
}
