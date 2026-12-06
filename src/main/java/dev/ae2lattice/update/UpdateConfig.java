package dev.ae2lattice.update;

import net.minecraftforge.common.ForgeConfigSpec;

/** Local installation setting: never synchronized from a server to its clients. */
public final class UpdateConfig {
    public static final int CHECK_INTERVAL_HOURS = 2;
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;

    static {
        var builder = new ForgeConfigSpec.Builder();
        builder.push("updates");
        ENABLED = builder.comment("Automatically download stable Forge 1.20.1 releases from PolyAnthi/ae2-lattice.",
                        "Checks at startup, every 2 hours, and at shutdown (up to 20 seconds).",
                        "Linux: atomically installs verified updates while running; the new version activates on next launch.",
                        "Other platforms: a helper installs after this process exits to allow loaded-JAR locks to clear.",
                        "Applies independently to this client or dedicated server; keeps a backup of the old JAR.",
                        "Off by default. Enabling takes effect on next launch.",
                        "Client join notices have a separate updates.notifyOnJoin setting in ae2lattice-client.toml.")
                .define("enabled", false);
        builder.pop();
        SPEC = builder.build();
    }

    static boolean enabled() {
        try { return ENABLED.get(); }
        catch (IllegalStateException unloaded) { return false; }
    }

    private UpdateConfig() {}
}
