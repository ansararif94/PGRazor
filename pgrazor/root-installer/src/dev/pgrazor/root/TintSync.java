package dev.pgrazor.root;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

/**
 * Bridges the installer's liquid-background colour with the in-game PGRazor settings file, so one
 * colour can be picked in either place and both follow. The game-side settings (the module's
 * {@code pgrazor-settings-v1.properties} for the default account profile) are the shared file:
 * the module writes it on every settings save, and this reads/edits it through root.
 *
 * <p>Best effort by design: every call runs on a private executor (RootShell must never block the
 * main thread) and silently does nothing when root is unavailable or the game has no settings file
 * yet -- the installer then simply keeps its own last pick, exactly as before. Last write wins:
 * picking a colour in the game overwrites the installer's mirror on the game's next settings
 * save, and picking here overwrites the game's value immediately.</p>
 */
final class TintSync {
    private static final Executor SERVICE = Executors.newSingleThreadExecutor();

    private TintSync() {}

    /** The module's default-profile settings file inside the game's private directory. */
    private static String settingsFile() {
        return "/data/data/" + InstallerConfig.GAME_PACKAGE + "/files/pgrazor-settings-v1.properties";
    }

    /** Mirrors a pick into the game's settings file: updates the key, or appends it when absent. */
    static void write(int argb) {
        SERVICE.execute(() -> {
            String file = settingsFile();
            String value = String.valueOf(argb);
            RootShell.run("F='" + file + "'; [ -f \"$F\" ] || exit 0; "
                + "if grep -q '^liquidTint=' \"$F\"; then "
                + "sed -i 's/^liquidTint=.*/liquidTint=" + value + "/' \"$F\"; "
                + "else printf 'liquidTint=%s\\n' '" + value + "' >> \"$F\"; fi", 8_000L);
        });
    }

    /**
     * Reads the game's current pick. The callback runs on the executor thread, never the main
     * thread; it is not invoked when the file or the key is missing or unrooted (nothing to sync).
     */
    static void read(IntConsumer callback) {
        SERVICE.execute(() -> {
            String file = settingsFile();
            RootShell.Result r = RootShell.run(
                "grep '^liquidTint=' '" + file + "' 2>/dev/null | tail -1 | cut -d= -f2 | tr -d '\\r ' ", 8_000L);
            if (!r.ok()) return;
            try {
                int tint = Integer.parseInt(r.output.trim());
                if (tint != 0) tint |= 0xff000000;   // a real pick is always opaque
                callback.accept(tint);
            } catch (NumberFormatException invalid) { /* keep the local pick */ }
        });
    }
}
