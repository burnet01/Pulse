package dev.pulsemc.pulse;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import org.bukkit.Bukkit;

/**
 * Start Of The World (SOTW) / grace period: while active, players cannot hurt each other. Players can give up their
 * own protection early with /sotw enable. The end time and opt-outs survive restarts (pulse-sotw.txt).
 */
public final class Sotw {

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final File FILE = new File("pulse-sotw.txt");
    private static final Pattern DURATION = Pattern.compile("(\\d+)\\s*([dhms])", Pattern.CASE_INSENSITIVE);

    private static volatile long endMillis;
    private static final Set<UUID> OPTED_OUT = ConcurrentHashMap.newKeySet();
    private static BossBar bar;
    private static boolean loaded;

    private Sotw() {}

    public static boolean isActive() {
        return endMillis != 0L && System.currentTimeMillis() < endMillis;
    }

    public static long remainingMillis() {
        return isActive() ? endMillis - System.currentTimeMillis() : 0L;
    }

    /** True if this damage must be cancelled: SOTW is active and a player (directly or via projectile) hurts a player. */
    public static boolean blocksDamage(final ServerPlayer victim, final DamageSource source) {
        if (endMillis == 0L || !isActive()) {
            return false;
        }
        final Player attacker = attacker(source);
        if (attacker == null || attacker == victim) {
            return false;
        }
        // Both sides must have given up protection for PvP to happen.
        return !OPTED_OUT.contains(victim.getUUID()) || !OPTED_OUT.contains(attacker.getUUID());
    }

    private static Player attacker(final DamageSource source) {
        Entity entity = source.getEntity();
        if (entity instanceof Player player) {
            return player;
        }
        entity = source.getDirectEntity();
        if (entity instanceof Projectile projectile && projectile.getOwner() instanceof Player player) {
            return player;
        }
        return null;
    }

    public static void start(final long durationMillis) {
        endMillis = System.currentTimeMillis() + durationMillis;
        OPTED_OUT.clear();
        save();
        broadcast("<green><bold>SOTW</bold> has started! PvP is disabled for <white>" + format(durationMillis) + "</white>.");
    }

    public static void extend(final long durationMillis) {
        endMillis = (isActive() ? endMillis : System.currentTimeMillis()) + durationMillis;
        save();
        broadcast("<green><bold>SOTW</bold> extended. Time left: <white>" + format(remainingMillis()) + "</white>.");
    }

    public static void stop() {
        final boolean wasActive = isActive();
        endMillis = 0L;
        OPTED_OUT.clear();
        save();
        hideBar();
        if (wasActive) {
            broadcast("<red><bold>SOTW</bold> has ended! PvP is now enabled.");
        }
    }

    /** Gives up the player's own SOTW protection. Returns false if SOTW is not active. */
    public static boolean optOut(final UUID player) {
        if (!isActive()) {
            return false;
        }
        OPTED_OUT.add(player);
        save();
        return true;
    }

    public static boolean isOptedOut(final UUID player) {
        return OPTED_OUT.contains(player);
    }

    /** Called once per second from the server tick: ends SOTW on time and keeps the bossbar up to date. */
    public static void tick() {
        if (!loaded) {
            loaded = true;
            load();
        }
        if (endMillis == 0L) {
            return;
        }
        if (!isActive()) {
            stop();
            return;
        }
        if (!ConfigManager.sotwBossbar) {
            hideBar();
            return;
        }
        final long remaining = remainingMillis();
        final net.kyori.adventure.text.Component title = MM.deserialize("<green><bold>SOTW</bold></green> <gray>ends in</gray> <white>" + format(remaining) + "</white>");
        if (bar == null) {
            bar = BossBar.bossBar(title, 1.0f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        } else {
            bar.name(title);
        }
        for (final org.bukkit.entity.Player player : Bukkit.getOnlinePlayers()) {
            player.showBossBar(bar); // no-op for players already viewing it
        }
    }

    private static void hideBar() {
        if (bar != null) {
            for (final org.bukkit.entity.Player player : Bukkit.getOnlinePlayers()) {
                player.hideBossBar(bar);
            }
            bar = null;
        }
    }

    private static void broadcast(final String message) {
        Bukkit.getServer().sendMessage(MM.deserialize(message));
    }

    /** Parses durations like 30m, 2h, 1h30m, 90s, 1d. Returns -1 if invalid. */
    public static long parseDuration(final String input) {
        final Matcher matcher = DURATION.matcher(input.trim());
        long total = 0L;
        int consumed = 0;
        while (matcher.find()) {
            final long value = Long.parseLong(matcher.group(1));
            total += switch (Character.toLowerCase(matcher.group(2).charAt(0))) {
                case 'd' -> value * 86_400_000L;
                case 'h' -> value * 3_600_000L;
                case 'm' -> value * 60_000L;
                default -> value * 1_000L;
            };
            consumed += matcher.group().replace(" ", "").length();
        }
        return consumed == input.replace(" ", "").length() && total > 0L ? total : -1L;
    }

    public static String format(final long millis) {
        long seconds = Math.max(0L, millis / 1000L);
        final long hours = seconds / 3600L;
        final long minutes = (seconds % 3600L) / 60L;
        seconds %= 60L;
        return hours > 0L ? String.format("%dh %02dm %02ds", hours, minutes, seconds)
            : minutes > 0L ? String.format("%dm %02ds", minutes, seconds) : seconds + "s";
    }

    private static void save() {
        try {
            if (endMillis == 0L) {
                Files.deleteIfExists(FILE.toPath());
                return;
            }
            final List<String> lines = new ArrayList<>();
            lines.add(Long.toString(endMillis));
            for (final UUID uuid : OPTED_OUT) {
                lines.add(uuid.toString());
            }
            Files.write(FILE.toPath(), lines, StandardCharsets.UTF_8);
        } catch (final Exception exception) {
            System.err.println("[Pulse] Could not save SOTW state: " + exception);
        }
    }

    private static void load() {
        try {
            if (!FILE.exists()) {
                return;
            }
            final List<String> lines = Files.readAllLines(FILE.toPath(), StandardCharsets.UTF_8);
            if (lines.isEmpty()) {
                return;
            }
            endMillis = Long.parseLong(lines.get(0).trim());
            for (int i = 1; i < lines.size(); ++i) {
                if (!lines.get(i).isBlank()) {
                    OPTED_OUT.add(UUID.fromString(lines.get(i).trim()));
                }
            }
        } catch (final Exception exception) {
            System.err.println("[Pulse] Could not load SOTW state: " + exception);
        }
    }
}
