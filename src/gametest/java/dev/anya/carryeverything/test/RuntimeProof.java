package dev.anya.carryeverything.test;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.anya.carryeverything.CarryEverything;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.carry.CarryManager;
import dev.anya.carryeverything.house.HouseBodyEntity;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import net.minecraft.SharedConstants;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

/** Read-only, Actions-only proof of the archive actually loaded by this JVM. */
@EventBusSubscriber(modid = CarryTestMod.MOD_ID)
public final class RuntimeProof {
    private static final Gson JSON = new Gson();
    private static JsonObject cached;

    private RuntimeProof() {}

    /** One capture per process; repeated fixture snapshots never rehash JARs. */
    public static synchronized JsonObject snapshot() {
        if (cached == null) cached = capture();
        return cached.deepCopy();
    }

    @SubscribeEvent
    public static void serverStarting(ServerAboutToStartEvent event) {
        if (!Boolean.getBoolean("carryeverything.ci")
                || !"true".equals(System.getenv("GITHUB_ACTIONS"))) return;
        JsonObject proof = snapshot();
        System.out.println("CARRY_RUNTIME_PROOF " + JSON.toJson(proof));
        try {
            Path directory = workspace().resolve("build/runtime-proofs");
            Files.createDirectories(directory);
            Files.writeString(directory.resolve("server-" + ProcessHandle.current().pid() + ".json"),
                    JSON.toJson(proof), StandardCharsets.UTF_8);
            Files.writeString(Path.of("runtime-proof.json"), JSON.toJson(proof), StandardCharsets.UTF_8);
        } catch (IOException error) {
            throw new IllegalStateException("Cannot preserve actual server runtime proof", error);
        }
        if (!proof.get("valid").getAsBoolean()) {
            throw new IllegalStateException("Packaged runtime verification failed: " + proof.get("errors"));
        }
    }

    private static JsonObject capture() {
        JsonObject result = new JsonObject();
        JsonArray errors = new JsonArray();
        result.addProperty("schema", 1);
        result.addProperty("launchMode", "packaged-jar");
        String profile = System.getProperty("carryeverything.runtimeProfile", "standalone");
        result.addProperty("profile", profile);
        result.addProperty("side", FMLEnvironment.dist.name());
        result.addProperty("commit", System.getenv("GITHUB_SHA"));
        result.addProperty("runId", System.getenv("GITHUB_RUN_ID"));
        JsonObject process = new JsonObject();
        process.addProperty("pid", ProcessHandle.current().pid());
        process.addProperty("startTime", ManagementFactory.getRuntimeMXBean().getStartTime());
        result.add("process", process);
        JsonObject java = new JsonObject();
        java.addProperty("feature", Runtime.version().feature());
        java.addProperty("version", System.getProperty("java.version"));
        java.addProperty("runtimeVersion", System.getProperty("java.runtime.version"));
        java.addProperty("vmVersion", System.getProperty("java.vm.version"));
        java.addProperty("vendor", System.getProperty("java.vendor"));
        java.addProperty("home", System.getProperty("java.home"));
        result.add("java", java);
        result.addProperty("minecraftVersion", SharedConstants.getCurrentVersion().getName());
        try {
            Path root = workspace();
            Path baselinePath = Path.of(System.getProperty("carryeverything.baseline",
                    root.resolve("ci/target-baseline.json").toString()));
            JsonObject baseline = JsonParser.parseString(Files.readString(baselinePath))
                    .getAsJsonObject();
            equal(errors, "Minecraft", result.get("minecraftVersion").getAsString(), text(baseline, "minecraft"));
            JsonObject expectedJava = baseline.getAsJsonObject("java");
            for (String field : List.of("feature", "version", "runtimeVersion", "vmVersion")) {
                equal(errors, "JVM " + field, java.get(field).getAsString(), expectedJava.get(field).getAsString());
            }
            List<Path> candidates;
            try (var files = Files.list(root.resolve("build/libs"))) {
                candidates = files.filter(path -> path.getFileName().toString().startsWith("carryeverything-"))
                        .filter(path -> path.toString().endsWith(".jar") && !path.toString().endsWith("-sources.jar"))
                        .toList();
            }
            if (candidates.size() != 1) throw new IllegalStateException("Expected exactly one deliverable JAR, found " + candidates);
            Path expectedJar = Path.of(System.getProperty("carryeverything.expectedJar", candidates.getFirst().toString())).toRealPath();
            if (!Files.isSameFile(expectedJar, candidates.getFirst())) {
                throw new IllegalStateException("Configured expected JAR is not the sole deliverable in build/libs");
            }
            JsonObject expected = jarObservation(expectedJar);
            result.add("expectedJar", expected);
            String expectedDigest = System.getenv("CARRY_EXPECTED_JAR_SHA256");
            if (expectedDigest != null) equal(errors, "launcher JAR digest", text(expected, "sha256"), expectedDigest);

            JsonObject mods = new JsonObject();
            for (String id : List.of("minecraft", "neoforge", "carryeverything", "carryeverything_test", "carryon", "openpartiesandclaims")) {
                var container = ModList.get().getModContainerById(id);
                if (container.isEmpty()) continue;
                var info = container.get().getModInfo();
                JsonObject mod = new JsonObject();
                mod.addProperty("version", info.getVersion().toString());
                var file = info.getOwningFile().getFile();
                Path path = file.getFilePath().toAbsolutePath().normalize();
                mod.addProperty("file", path.getFileName().toString());
                mod.addProperty("path", path.toString());
                mod.addProperty("moduleUri", file.getSecureJar().moduleDataProvider().uri().toString());
                boolean regular = Files.isRegularFile(path) && path.toString().endsWith(".jar");
                mod.addProperty("regularJar", regular);
                if (regular && !id.equals("minecraft") && !id.equals("neoforge")) {
                    mod.addProperty("bytes", Files.size(path));
                    mod.addProperty("sha256", digest(Files.readAllBytes(path)));
                }
                mods.add(id, mod);
            }
            result.add("mods", mods);
            List<String> requiredIntegrations = switch (profile) {
                case "standalone", "ftbTest" -> List.of();
                case "carryonTest" -> List.of("carryon");
                case "opacTest" -> List.of("openpartiesandclaims");
                case "unyieldingTest" -> List.of("carryon", "openpartiesandclaims");
                default -> throw new IllegalStateException("Unknown runtime profile " + profile);
            };
            for (String id : requiredIntegrations) {
                if (!mods.has(id)) errors.add("The " + profile + " profile requires installed mod " + id);
            }
            for (var requirement : Map.of("minecraft", text(baseline, "minecraft"),
                    "neoforge", text(baseline, "neoforge"), "carryeverything", text(baseline, "candidateVersion")).entrySet()) {
                if (!mods.has(requirement.getKey())) errors.add("Required mod is missing: " + requirement.getKey());
                else equal(errors, requirement.getKey() + " version",
                        text(mods.getAsJsonObject(requirement.getKey()), "version"), requirement.getValue());
            }
            for (var entry : baseline.getAsJsonObject("mods").entrySet()) {
                if (!mods.has(entry.getKey())) continue;
                JsonObject actual = mods.getAsJsonObject(entry.getKey());
                JsonObject target = entry.getValue().getAsJsonObject();
                if (!actual.get("regularJar").getAsBoolean()) errors.add(entry.getKey() + " is not loaded from a regular JAR");
                for (String field : List.of("version", "bytes", "sha256")) {
                    equal(errors, entry.getKey() + " " + field,
                            actual.has(field) ? actual.get(field).getAsString() : "<absent>", target.get(field).getAsString());
                }
            }

            var productionFile = ModList.get().getModContainerById("carryeverything").orElseThrow()
                    .getModInfo().getOwningFile().getFile();
            boolean exactJar = Files.isRegularFile(productionFile.getFilePath())
                    && Files.isSameFile(expectedJar, productionFile.getFilePath());
            if (!exactJar) errors.add("The loaded Carry Everything mod file is not the packaged deliverable JAR");
            URI moduleUri = productionFile.getSecureJar().moduleDataProvider().uri().normalize();
            JsonObject production = new JsonObject();
            production.addProperty("modFileJar", exactJar);
            production.addProperty("moduleUri", moduleUri.toString());
            production.addProperty("fmlModFolders", System.getProperty("fml.modFolders", ""));
            JsonArray classes = new JsonArray();
            JsonArray resources = new JsonArray();
            try (JarFile archive = new JarFile(expectedJar.toFile())) {
                List<Class<?>> observedClasses = new ArrayList<>(List.of(CarryEverything.class, CarryManager.class,
                        BlockCarryService.class, HouseBodyEntity.class));
                if (FMLEnvironment.dist.isClient()) {
                    for (String name : List.of("dev.anya.carryeverything.client.CarryClient$SeatRenderer",
                            "dev.anya.carryeverything.house.client.HouseRenderer")) {
                        observedClasses.add(Class.forName(name, false, CarryEverything.class.getClassLoader()));
                    }
                }
                for (Class<?> type : observedClasses) {
                    JsonObject item = new JsonObject();
                    String resource = type.getName().replace('.', '/') + ".class";
                    URI codeSource = type.getProtectionDomain().getCodeSource().getLocation().toURI().normalize();
                    URL classResource = type.getResource("/" + resource);
                    URI modResource = productionFile.findResource(resource).toUri().normalize();
                    boolean sameCodeSource = codeSource.equals(moduleUri);
                    boolean sameResource = classResource != null && classResource.toURI().normalize().equals(modResource);
                    item.addProperty("name", type.getName());
                    item.addProperty("module", type.getModule().getName());
                    item.addProperty("codeSource", codeSource.toString());
                    item.addProperty("moduleUri", moduleUri.toString());
                    item.addProperty("classResource", classResource == null ? null : classResource.toString());
                    item.addProperty("modFileResource", modResource.toString());
                    item.addProperty("codeSourceMatchesModFile", sameCodeSource);
                    item.addProperty("resourceMatchesModFile", sameResource);
                    if (!sameCodeSource || !sameResource) errors.add("Production class was not loaded from the JAR module: " + type.getName());
                    classes.add(item);
                    resources.add(compareResource(archive, resource, productionFile.findResource(resource), errors));
                }
                for (String resource : List.of("META-INF/neoforge.mods.toml", "carryeverything.mixins.json",
                        "assets/carryeverything/lang/en_us.json", "data/carryeverything/tags/block/protected_blocks.json")) {
                    resources.add(compareResource(archive, resource, productionFile.findResource(resource), errors));
                }
            }
            production.add("classes", classes);
            production.add("resources", resources);
            result.add("production", production);
            JsonObject fixture = new JsonObject();
            fixture.addProperty("class", RuntimeProof.class.getName());
            fixture.addProperty("codeSource", RuntimeProof.class.getProtectionDomain().getCodeSource().getLocation().toString());
            fixture.addProperty("excludedFromDeliverable", !RuntimeProof.class.getModule().equals(CarryEverything.class.getModule()));
            result.add("fixture", fixture);
            if (!fixture.get("excludedFromDeliverable").getAsBoolean()) errors.add("Fixture and production mod share a module");
        } catch (Exception error) {
            errors.add(error.getClass().getName() + ": " + error.getMessage());
        }
        result.add("errors", errors);
        result.addProperty("valid", errors.isEmpty());
        return result;
    }

    private static JsonObject compareResource(JarFile archive, String name, Path loaded, JsonArray errors) throws Exception {
        var entry = archive.getJarEntry(name);
        if (entry == null) throw new IllegalStateException("Missing packaged resource " + name);
        byte[] expected;
        try (var input = archive.getInputStream(entry)) { expected = input.readAllBytes(); }
        byte[] observed = Files.readAllBytes(loaded);
        JsonObject result = new JsonObject();
        result.addProperty("name", name);
        result.addProperty("loadedUri", loaded.toUri().toString());
        result.addProperty("sha256", digest(observed));
        boolean matches = java.util.Arrays.equals(expected, observed);
        result.addProperty("matchesPackagedEntry", matches);
        if (!matches) errors.add("Loaded resource differs from packaged JAR: " + name);
        return result;
    }

    private static JsonObject jarObservation(Path path) throws Exception {
        JsonObject result = new JsonObject();
        result.addProperty("file", path.getFileName().toString());
        result.addProperty("path", path.toString());
        result.addProperty("bytes", Files.size(path));
        result.addProperty("sha256", digest(Files.readAllBytes(path)));
        return result;
    }

    private static String digest(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static String text(JsonObject object, String key) { return object.get(key).getAsString(); }

    private static void equal(JsonArray errors, String label, String actual, String expected) {
        if (!actual.equals(expected)) errors.add(label + " expected " + expected + ", observed " + actual);
    }

    private static Path workspace() {
        if (!"true".equals(System.getenv("GITHUB_ACTIONS"))) throw new IllegalStateException("Runtime proof is Actions-only");
        String workspace = System.getenv("GITHUB_WORKSPACE");
        if (workspace == null) throw new IllegalStateException("Missing Actions workspace");
        return Path.of(workspace).toAbsolutePath().normalize();
    }
}
