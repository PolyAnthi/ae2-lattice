package dev.ae2lattice;

import net.minecraftforge.common.ForgeConfigSpec;

public final class LatticeConfig {
    public enum DefaultView { REMEMBER, GRID, TREE }
    public enum Theme {
        CLASSIC("Classic"), DRACULA("Dracula"), NORD("Nord");

        private final String label;

        Theme(String label) { this.label = label; }
        public String label() { return label; }
        public Theme next() { return values()[(ordinal() + 1) % values().length]; }
    }

    public static final ForgeConfigSpec CLIENT_SPEC;
    public static final ForgeConfigSpec.EnumValue<DefaultView> DEFAULT_VIEW;
    public static final ForgeConfigSpec.EnumValue<Theme> THEME;
    public static final ForgeConfigSpec.BooleanValue LAST_VIEW_TREE;
    public static final ForgeConfigSpec.BooleanValue ANIMATIONS;
    public static final ForgeConfigSpec.BooleanValue SIMPLIFY_ZOOMED_OUT;
    public static final ForgeConfigSpec.BooleanValue CELEBRATE;
    public static final ForgeConfigSpec.BooleanValue CELEBRATE_SOUND;
    public static final ForgeConfigSpec.IntValue HIGHLIGHT_SECONDS;
    public static final ForgeConfigSpec.IntValue BEACON_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue CLOSE_ON_HIGHLIGHT;
    public static final ForgeConfigSpec.BooleanValue UPDATE_NOTICE;
    public static final ForgeConfigSpec.IntValue WEB_PORT;

    public static final ForgeConfigSpec SERVER_SPEC;
    public static final ForgeConfigSpec.IntValue UPDATE_INTERVAL_TICKS;

    static {
        var c = new ForgeConfigSpec.Builder();
        c.push("view");
        THEME = c.comment("Crafting tree colours: CLASSIC (light), DRACULA (purple/dark), NORD (blue/dark).",
                        "Change in the tree toolbar or press T. Saved locally; no server update needed.")
                .defineEnum("theme", Theme.CLASSIC);
        DEFAULT_VIEW = c.comment("Which view the Crafting Status screen opens in.",
                        "REMEMBER = whatever you used last, GRID = always AE2's grid, TREE = always the Lattice tree.")
                .defineEnum("defaultView", DefaultView.REMEMBER);
        LAST_VIEW_TREE = c.comment("Last used view (managed automatically).")
                .define("lastViewWasTree", true);
        ANIMATIONS = c.comment("Show items travelling between steps.")
                .define("animations", true);
        SIMPLIFY_ZOOMED_OUT = c.comment("Hide tiny graph labels and dense background dots when zoomed far out.",
                        "Text uses actual screen pixels including GUI scale. Full hover details remain available.")
                .define("simplifyZoomedOut", true);
        CELEBRATE = c.comment("Short celebration (spinning item + confetti) when a job finishes while you watch.")
                .define("celebrate", true);
        CELEBRATE_SOUND = c.comment("Play a sound with the celebration.")
                .define("celebrateSound", true);
        c.pop();
        c.push("highlight");
        HIGHLIGHT_SECONDS = c.comment("How long machines and pattern providers stay highlighted in the world.")
                .defineInRange("seconds", 15, 1, 300);
        BEACON_DISTANCE = c.comment("Show a beacon beyond this many blocks from a highlighted machine or pattern provider.",
                        "Set to 0 to keep only the normal outlines.")
                .defineInRange("beaconDistance", 48, 0, Integer.MAX_VALUE);
        CLOSE_ON_HIGHLIGHT = c.comment("Close the screen when highlighting machines or pattern providers.",
                        "Shift-click always keeps the screen open.")
                .define("closeScreen", true);
        c.pop();
        c.push("updates");
        UPDATE_NOTICE = c.comment("Check this fork's published GitHub releases when joining a multiplayer server.",
                        "Show client updates once per newer version and server updates once per server/version per game launch.",
                        "Server versions come from Forge login metadata, including older Lattice servers. Checks are cached for 2 hours.",
                        "Only fetches release metadata; does not enable automatic installation or require a server update.")
                .define("notifyOnJoin", true);
        c.pop();
        c.push("web");
        WEB_PORT = c.comment("Local browser port. Use 0 to choose a free port automatically.",
                        "Only starts on this computer when you click Web in Crafting Status. Shift-click Web to stop.")
                .defineInRange("port", 8765, 0, 65535);
        c.pop();
        CLIENT_SPEC = c.build();

        var s = new ForgeConfigSpec.Builder();
        UPDATE_INTERVAL_TICKS = s.comment("How often (in ticks) open tree views are updated.")
                .defineInRange("updateIntervalTicks", 4, 1, 40);
        SERVER_SPEC = s.build();
    }

    public static boolean shouldOpenTree() {
        return switch (DEFAULT_VIEW.get()) {
            case GRID -> false;
            case TREE -> true;
            case REMEMBER -> LAST_VIEW_TREE.get();
        };
    }

    public static void rememberView(boolean tree) {
        if (LAST_VIEW_TREE.get() != tree) {
            LAST_VIEW_TREE.set(tree);
            LAST_VIEW_TREE.save();
        }
    }

    public static void cycleTheme() {
        THEME.set(THEME.get().next());
        THEME.save();
    }

    private LatticeConfig() {}
}
