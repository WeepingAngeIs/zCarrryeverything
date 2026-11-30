package dev.anya.carryeverything;

import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Server-only policy, grouped to keep the settings readable. */
public final class CarryConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue CAPACITY, DEPTH, MIN_PICKUP_TICKS, MAX_PICKUP_TICKS, MOB_INTERVAL, MOB_BUDGET, HOUSE_CAP, HOUSE_AXIS, HOUSE_PICKUP_TICKS, HOUSE_PREVIEW_TICKS;
    public static final ModConfigSpec.BooleanValue SHOULDERS, MODDED_ENTITIES, BLOCKS, MODDED_BLOCKS, MOBS, HOUSES;
    public static final ModConfigSpec.DoubleValue MAX_WIDTH, MAX_HEIGHT, POP_VOLUME, TOUGH_HARDNESS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> ENTITY_ALLOW, ENTITY_DENY, BLOCK_ALLOW, BLOCK_DENY, CLAIM_MODS;
    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("seating");
        CAPACITY = b.comment("Maximum carried nodes per tree; root is additional. Increase only after profiling the actual pack.").defineInRange("capacity", 16, 1, 100);
        DEPTH = b.defineInRange("maximumDepth", 16, 1, 100);
        SHOULDERS = b.comment("Players must also enable their own shoulder seats with /carry shoulders on.").define("shoulderSeats", true);
        POP_VOLUME = b.defineInRange("gentlePopVolume", 0.12, 0.0, 0.5);
        b.pop().push("carryableEntities");
        MODDED_ENTITIES = b.comment("Unknown modded living types require an allow tag/ID unless enabled; unsafe bosses/multipart types remain blocked.").define("allowModdedLiving", false);
        MAX_WIDTH = b.defineInRange("maximumWidth", 4.0, 0.1, 16.0);
        MAX_HEIGHT = b.defineInRange("maximumHeight", 8.0, 0.1, 32.0);
        ENTITY_ALLOW = b.defineListAllowEmpty("allow", List.of(), CarryConfig::rule);
        ENTITY_DENY = b.defineListAllowEmpty("deny", List.of("minecraft:ender_dragon", "minecraft:wither"), CarryConfig::rule);
        b.pop().push("protectedBlocks");
        BLOCKS = b.define("enableBlockCarry", true);
        MODDED_BLOCKS = b.comment("Only plain supported blocks; unknown block-entity implementations remain rejected.").define("allowModdedPlainBlocks", false);
        BLOCK_ALLOW = b.defineListAllowEmpty("allow", List.of(), CarryConfig::rule);
        BLOCK_DENY = b.comment("IDs or #tags. Bedrock, negative hardness, protected/mechanic types cannot be enabled by overrides.").defineListAllowEmpty("deny", List.of(), CarryConfig::rule);
        CLAIM_MODS = b.comment("Detected claim mods need a registered tested protection adapter. No bypass switch.").defineListAllowEmpty("claimModIds", List.of("ftbchunks", "openpartiesandclaims", "flan", "claimchunk", "griefdefender"), o -> o instanceof String);
        b.pop().push("toughBlocks");
        TOUGH_HARDNESS = b.comment("At and above this hardness a correct mining tool is mandatory; all pickup time follows actual survival breaking progress.").defineInRange("hardnessThreshold", 3.0, 0.0, 50.0);
        MIN_PICKUP_TICKS = b.defineInRange("minimumPickupTicks", 6, 1, 1200);
        MAX_PICKUP_TICKS = b.defineInRange("maximumPickupTicks", 12000, 20, 72000);
        b.pop().push("mobBehavior");
        MOBS = b.comment("Bounded optional nearby mob seating, disabled by default. Never picks up players automatically.").define("enabled", false);
        MOB_INTERVAL = b.defineInRange("scanIntervalTicks", 200, 20, 12000);
        MOB_BUDGET = b.defineInRange("maximumNewSeatsPerScan", 2, 1, 16);
        b.pop().push("housePrototype");
        HOUSES = b.comment("Experimental. Enable only in a disposable evaluation world after reviewing documented limits.").define("enabled", false);
        HOUSE_CAP = b.comment("Bounded first prototype: at most 64 blocks. A chunk-scale cap is future work, pending profiling.").defineInRange("maximumBlocks", 64, 1, 64);
        HOUSE_AXIS = b.comment("Maximum width, height or depth of the connected candidate; movement is translation only.").defineInRange("maximumAxis", 8, 1, 16);
        HOUSE_PICKUP_TICKS = b.comment("Maximum summed normal mining work for one confirmed candidate.").defineInRange("maximumPickupTicks", 12000, 20, 72000);
        HOUSE_PREVIEW_TICKS = b.defineInRange("previewLifetimeTicks", 600, 20, 12000);
        b.pop();
        SPEC = b.build();
    }
    private static boolean rule(Object o) { return o instanceof String s && !s.isBlank() && (s.startsWith("#") || s.contains(":")); }
    public static List<String> strings(ModConfigSpec.ConfigValue<List<? extends String>> value) { return List.copyOf(value.get()); }
    private CarryConfig() { }
}
