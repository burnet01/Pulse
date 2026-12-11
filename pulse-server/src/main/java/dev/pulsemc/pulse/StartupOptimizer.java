package dev.pulsemc.pulse;

import java.io.File;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import joptsimple.OptionSet;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Tunes server.properties, bukkit.yml and spigot.yml for performance before the server reads them.
 * A setting is only changed while it still holds its vanilla default, and each setting is handled once
 * (recorded in pulse-optimized.txt), so anything an owner changes afterwards is never overwritten.
 * Disable with {@code startup-optimizer.enabled: false} in pulse.yml.
 */
public final class StartupOptimizer {

    private record Tweak(String key, String vanilla, Object tuned) {}

    private static final File MARKER = new File("pulse-optimized.txt");

    private static final List<Tweak> SERVER_PROPERTIES = List.of(
        new Tweak("view-distance", "10", "8"),
        new Tweak("simulation-distance", "10", "6"),
        new Tweak("sync-chunk-writes", "true", "false")
    );

    private static final List<Tweak> BUKKIT = List.of(
        // Caps scaled to a 6-chunk simulation distance (paper-chan's cheat sheet starts at 35).
        new Tweak("spawn-limits.monsters", "70", 35),
        new Tweak("spawn-limits.water-ambient", "20", 5),
        new Tweak("spawn-limits.ambient", "15", 0),
        new Tweak("chunk-gc.period-in-ticks", "600", 400)
    );

    private static final String W = "world-settings.default.";
    private static final List<Tweak> SPIGOT = List.of(
        new Tweak("settings.save-user-cache-on-stop-only", "false", true),
        new Tweak(W + "entity-activation-range.animals", "32", 16),
        new Tweak(W + "entity-activation-range.monsters", "32", 24),
        new Tweak(W + "entity-activation-range.raiders", "64", 48),
        new Tweak(W + "entity-activation-range.misc", "16", 8),
        new Tweak(W + "entity-activation-range.water", "16", 8),
        new Tweak(W + "entity-activation-range.villagers", "32", 16),
        new Tweak(W + "entity-activation-range.flying-monsters", "32", 24),
        new Tweak(W + "entity-activation-range.tick-inactive-villagers", "true", false),
        new Tweak(W + "entity-tracking-range.players", "128", 64),
        new Tweak(W + "entity-tracking-range.animals", "96", 48),
        new Tweak(W + "entity-tracking-range.monsters", "96", 48),
        new Tweak(W + "entity-tracking-range.misc", "96", 32),
        new Tweak(W + "entity-tracking-range.display", "128", 64),
        new Tweak(W + "entity-tracking-range.other", "64", 48),
        new Tweak(W + "merge-radius.item", "0.5", 2.5),
        new Tweak(W + "merge-radius.exp", "-1", 3.0),
        new Tweak(W + "nerf-spawner-mobs", "false", true),
        new Tweak(W + "arrow-despawn-rate", "1200", 300),
        new Tweak(W + "trident-despawn-rate", "1200", 300),
        new Tweak(W + "ticks-per.hopper-check", "1", 8),
        new Tweak(W + "mob-spawn-range", "8", 5)
    );

    // Paper world defaults (config/paper-world-defaults.yml). Values both guides agree on, or the conservative one.
    private static final List<Tweak> PAPER_WORLD = List.of(
        new Tweak("chunks.prevent-moving-into-unloaded-chunks", "false", true),
        new Tweak("entities.behavior.disable-chest-cat-detection", "false", true),
        new Tweak("tick-rates.container-update", "1", 2),
        new Tweak("entities.spawning.non-player-arrow-despawn-rate", "default", 60),
        new Tweak("entities.spawning.creative-arrow-despawn-rate", "default", 60),
        new Tweak("chunks.entity-per-chunk-save-limit.arrow", "-1", 16),
        new Tweak("chunks.entity-per-chunk-save-limit.ender_pearl", "-1", 8),
        new Tweak("chunks.entity-per-chunk-save-limit.experience_orb", "-1", 16),
        new Tweak("chunks.entity-per-chunk-save-limit.fireball", "-1", 8),
        new Tweak("chunks.entity-per-chunk-save-limit.small_fireball", "-1", 8),
        new Tweak("chunks.entity-per-chunk-save-limit.snowball", "-1", 8),
        new Tweak("collisions.max-entity-collisions", "8", 3),
        new Tweak("collisions.fix-climbing-bypassing-cramming-rule", "false", true),
        new Tweak("entities.armor-stands.do-collision-entity-lookups", "true", false),
        new Tweak("entities.armor-stands.tick", "true", false),
        new Tweak("entities.spawning.despawn-ranges.monster.hard", "default", 80),
        new Tweak("entities.spawning.alt-item-despawn-rate.enabled", "false", true),
        new Tweak("entities.spawning.alt-item-despawn-rate.items.netherrack", "-", 300),
        new Tweak("entities.spawning.alt-item-despawn-rate.items.dirt", "-", 300),
        new Tweak("entities.spawning.alt-item-despawn-rate.items.gravel", "-", 300),
        new Tweak("entities.spawning.alt-item-despawn-rate.items.sand", "-", 300),
        new Tweak("entities.spawning.alt-item-despawn-rate.items.rotten_flesh", "-", 300),
        new Tweak("entities.spawning.alt-item-despawn-rate.items.short_grass", "-", 300),
        new Tweak("entities.spawning.alt-item-despawn-rate.items.kelp", "-", 300),
        new Tweak("environment.optimize-explosions", "false", true),
        new Tweak("environment.treasure-maps.find-already-discovered.loot-tables", "default", true),
        new Tweak("environment.treasure-maps.find-already-discovered.villager-trade", "false", true),
        new Tweak("hopper.ignore-occluding-blocks", "false", true),
        new Tweak("misc.redstone-implementation", "VANILLA", "ALTERNATE_CURRENT"),
        new Tweak("misc.update-pathfinding-on-block-update", "true", false),
        new Tweak("tick-rates.grass-spread", "1", 4),
        new Tweak("tick-rates.mob-spawner", "1", 4),
        new Tweak("tick-rates.behavior.villager.validatenearbypoi", "-1", 60),
        new Tweak("tick-rates.sensor.villager.secondarypoisensor", "40", 80)
    );

    private static final String PW = "world-settings.default.mobs.";
    private static final List<Tweak> PURPUR = List.of(
        new Tweak(PW + "villager.lobotomize.enabled", "false", true),
        new Tweak(PW + "villager.search-radius.acquire-poi", "48", 16),
        new Tweak(PW + "villager.search-radius.nearest-bed-sensor", "48", 16),
        new Tweak(PW + "zombie.aggressive-towards-villager-when-lagging", "true", false),
        new Tweak(PW + "dolphin.disable-treasure-searching", "false", true)
    );

    private StartupOptimizer() {}

    public static void run(final OptionSet options) {
        try {
            final File pulseFile = new File("pulse.yml");
            if (pulseFile.exists() && !YamlConfiguration.loadConfiguration(pulseFile).getBoolean("startup-optimizer.enabled", true)) {
                return;
            }
            final Set<String> done = new LinkedHashSet<>();
            if (MARKER.exists()) {
                done.addAll(Files.readAllLines(MARKER.toPath(), StandardCharsets.UTF_8));
            }
            final int before = done.size();
            final List<String> changed = new ArrayList<>();

            properties(fileOption(options, "config", "server.properties"), done, changed);
            yaml(fileOption(options, "bukkit-settings", "bukkit.yml"), "bukkit.yml", BUKKIT, done, changed);
            yaml(fileOption(options, "spigot-settings", "spigot.yml"), "spigot.yml", SPIGOT, done, changed);
            // Paper and Purpur write their files with their own layout/version headers; only tune existing files
            // (they appear after the first start, so these apply from the second start).
            final File paperWorld = new File(fileOption(options, "paper-settings-directory", "config"), "paper-world-defaults.yml");
            if (paperWorld.exists()) {
                yaml(paperWorld, "paper-world-defaults.yml", PAPER_WORLD, done, changed);
            }
            final File purpur = fileOption(options, "purpur-settings", "purpur.yml");
            if (purpur.exists()) {
                yaml(purpur, "purpur.yml", PURPUR, done, changed);
            }

            if (done.size() != before) {
                Files.write(MARKER.toPath(), done, StandardCharsets.UTF_8);
            }
            if (!changed.isEmpty()) {
                System.out.println("[Pulse] Startup optimizer tuned " + changed.size() + " settings: " + String.join(", ", changed));
                System.out.println("[Pulse] Changes are only made to untouched defaults, once. Disable with startup-optimizer.enabled: false in pulse.yml.");
            }
        } catch (final Throwable throwable) {
            System.err.println("[Pulse] Startup optimizer failed, continuing with existing configs: " + throwable);
        }
    }

    private static boolean behindProxy() {
        try {
            final File spigot = new File("spigot.yml");
            if (spigot.exists() && YamlConfiguration.loadConfiguration(spigot).getBoolean("settings.bungeecord", false)) {
                return true;
            }
            final File paperGlobal = new File("config", "paper-global.yml");
            return paperGlobal.exists() && YamlConfiguration.loadConfiguration(paperGlobal).getBoolean("proxies.velocity.enabled", false);
        } catch (final Throwable ignored) {
            return false;
        }
    }

    private static File fileOption(final OptionSet options, final String name, final String fallback) {
        try {
            if (options != null) {
                final Object value = options.valueOf(name);
                if (value instanceof File file) {
                    return file;
                }
                if (value != null) {
                    return new File(value.toString());
                }
            }
        } catch (final Throwable ignored) {
            // option not registered under this name
        }
        return new File(fallback);
    }

    private static void properties(final File file, final Set<String> done, final List<String> changed) throws Exception {
        final Properties props = new Properties();
        if (file.exists()) {
            try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
                props.load(reader);
            }
        }
        boolean dirty = false;
        for (final Tweak tweak : SERVER_PROPERTIES) {
            final String id = "server.properties:" + tweak.key();
            if (!done.add(id)) {
                continue;
            }
            final String current = props.getProperty(tweak.key());
            if (current == null || current.trim().equals(tweak.vanilla())) {
                props.setProperty(tweak.key(), String.valueOf(tweak.tuned()));
                changed.add(tweak.key() + "=" + tweak.tuned());
                dirty = true;
            }
        }
        // Compression costs CPU per packet. Standalone: compress fewer small packets (512). Behind a proxy the proxy
        // compresses for the client, so the backend link should not compress at all (-1).
        if (done.add("server.properties:network-compression-threshold")) {
            final String current = props.getProperty("network-compression-threshold");
            if (current == null || current.trim().equals("256")) {
                final String tuned = behindProxy() ? "-1" : "512";
                props.setProperty("network-compression-threshold", tuned);
                changed.add("network-compression-threshold=" + tuned);
                dirty = true;
            }
        }
        if (dirty) {
            try (Writer writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
                props.store(writer, "Minecraft server properties");
            }
        }
    }

    private static void yaml(final File file, final String name, final List<Tweak> tweaks, final Set<String> done, final List<String> changed) throws Exception {
        final YamlConfiguration config = file.exists() ? YamlConfiguration.loadConfiguration(file) : new YamlConfiguration();
        boolean dirty = false;
        for (final Tweak tweak : tweaks) {
            final String id = name + ":" + tweak.key();
            if (!done.add(id)) {
                continue;
            }
            final Object current = config.get(tweak.key());
            if (current == null || matches(current, tweak.vanilla())) {
                config.set(tweak.key(), tweak.tuned());
                changed.add(tweak.key().replace(W, "").replace(PW, "") + "=" + tweak.tuned());
                dirty = true;
            }
        }
        if (dirty) {
            config.save(file);
        }
    }

    private static boolean matches(final Object current, final String vanilla) {
        if ("default".equalsIgnoreCase(String.valueOf(current).trim())) {
            return true; // Paper's "use the default" marker
        }
        if (current instanceof Number number) {
            try {
                return number.doubleValue() == Double.parseDouble(vanilla);
            } catch (final NumberFormatException ignored) {
                return false;
            }
        }
        return String.valueOf(current).trim().equalsIgnoreCase(vanilla);
    }
}
