package dev.rtai.script;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.mojang.logging.LogUtils;
import dev.rtai.Net;
import dev.rtai.content.Content;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.network.PacketDistributor;
import org.mozilla.javascript.*;
import org.slf4j.Logger;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Runs AI-written JavaScript against the live server. Server thread only. */
public class Scripts {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static MinecraftServer server;
    static ScriptableObject scope;
    static boolean replaying;
    static GameApi api;

    static Map<String, Map<String, Function>> hooks = new HashMap<>();
    static Map<String, List<Listener>> events = new HashMap<>();
    static List<Timer> timers = new ArrayList<>();
    static List<Function> onceQueue = new ArrayList<>();
    static Map<String, Integer> slots = new LinkedHashMap<>();
    static JsonObject store = new JsonObject();
    static JsonObject fx = new JsonObject();
    static List<JsonObject> recipes = new ArrayList<>();
    static Map<String, Integer> hookErrors = new HashMap<>();
    static Map<String, Listener> commands = new HashMap<>();
    static final Set<String> registeredCommands = new HashSet<>();
    static final Map<UUID, Listener> uis = new HashMap<>();

    static class Listener {
        final Function fn;
        int errors;
        Listener(Function fn) { this.fn = fn; }
    }

    static class Timer {
        final Listener listener;
        final int period;
        int left;
        Timer(Function fn, int ticks, boolean repeat) {
            listener = new Listener(fn);
            left = Math.max(1, ticks);
            period = repeat ? left : 0;
        }
    }

    // ---- sandbox ----

    private static int depth;
    private static long deadline;

    private static final ContextFactory FACTORY = new ContextFactory() {
        @Override
        protected Context makeContext() {
            Context cx = super.makeContext();
            cx.setOptimizationLevel(-1);
            cx.setLanguageVersion(Context.VERSION_ES6);
            cx.setInstructionObserverThreshold(10000);
            cx.setMaximumInterpreterStackDepth(500);
            cx.setApplicationClassLoader(Scripts.class.getClassLoader());
            cx.setClassShutter(Scripts::allowed);
            cx.getWrapFactory().setJavaPrimitiveWrap(false);
            return cx;
        }

        @Override
        protected void observeInstructionCount(Context cx, int count) {
            if (System.currentTimeMillis() > deadline) throw new Error("Script took too long (infinite loop?)");
        }
    };

    private static final String[] ALLOWED = {"net.minecraft.", "net.neoforged.neoforge.", "com.mojang.math.",
            "com.mojang.brigadier.", "org.joml.", "java.util.", "dev.rtai.script.GameApi", "dev.rtai.content."};
    private static final String[] DENIED = {"net.minecraft.Util", "net.minecraft.server.Main", "java.util.concurrent.",
            "java.util.zip.", "java.util.jar.", "java.util.logging.", "java.util.prefs.", "java.util.ServiceLoader",
            "java.util.Timer", "net.neoforged.neoforge.common.util.LogicalSidedProvider"};
    private static final Set<String> LANG = Set.of("Object", "String", "Math", "Integer", "Long", "Double", "Float",
            "Boolean", "Short", "Byte", "Character", "Number", "Iterable", "CharSequence", "Enum", "Record",
            "Comparable", "RuntimeException", "IllegalArgumentException", "IllegalStateException", "NullPointerException");

    /** Best-effort restriction: no files, network, processes or reflection. Not a hard security boundary. */
    static boolean allowed(String name) {
        if (name.startsWith("java.lang.")) return LANG.contains(name.substring(10));
        for (String d : DENIED) if (name.startsWith(d)) return false;
        for (String a : ALLOWED) if (name.startsWith(a)) return true;
        return false;
    }

    interface Task { Object run(Context cx); }

    static Object exec(long millis, Task task) {
        Context cx = FACTORY.enterContext();
        if (depth++ == 0) deadline = System.currentTimeMillis() + millis;
        try {
            return task.run(cx);
        } catch (Error e) {
            if (e instanceof VirtualMachineError && !(e instanceof StackOverflowError)) throw e;
            throw new RuntimeException(e.getMessage(), e);
        } finally {
            depth--;
            Context.exit();
        }
    }

    static void call(Function fn, Object... args) {
        exec(1000, cx -> {
            Object[] wrapped = new Object[args.length];
            for (int i = 0; i < args.length; i++) wrapped[i] = Context.javaToJS(args[i], scope);
            return fn.call(cx, scope, scope, wrapped);
        });
    }

    // ---- hooks used by game objects ----

    public static boolean has(String kind, String id, String name) {
        Map<String, Function> m = hooks.get(kind + ":" + id);
        return m != null && m.containsKey(name);
    }

    public static void hook(String kind, String id, String name, Object... args) {
        Map<String, Function> m = hooks.get(kind + ":" + id);
        Function fn = m == null ? null : m.get(name);
        if (fn == null) return;
        try {
            call(fn, args);
        } catch (RuntimeException e) {
            String key = kind + ":" + id + "." + name;
            int n = hookErrors.merge(key, 1, Integer::sum);
            if (n >= 5) {
                m.remove(name);
                report("Hook " + key + " disabled after 5 errors: " + e.getMessage());
            } else if (n == 1) report("Hook " + key + " error: " + e.getMessage());
        }
    }

    public static void fire(String event, Object... args) {
        List<Listener> list = events.get(event);
        if (list == null) return;
        for (Listener l : new ArrayList<>(list)) run(l, "event " + event, list, args);
    }

    static boolean run(Listener l, String what, List<?> owner, Object... args) {
        try {
            call(l.fn, args);
        } catch (RuntimeException e) {
            if (++l.errors >= 5) {
                owner.remove(l);
                report("Disabled broken " + what + ": " + e.getMessage());
                return false;
            }
        }
        return true;
    }

    public static void tick() {
        if (server == null) return;
        for (Timer t : new ArrayList<>(timers)) {
            if (--t.left > 0) continue;
            if (t.period == 0) timers.remove(t);
            else t.left = t.period;
            if (!run(t.listener, "timer", new ArrayList<>(), new Object[0])) timers.remove(t);
        }
        fire("tick", server.getTickCount());
        api.flushBlocks(6000);
    }

    static void report(String msg) {
        LOG.warn(msg);
        if (server != null) server.getPlayerList().broadcastSystemMessage(Component.literal("§c[AI] " + msg), false);
    }

    // ---- lifecycle ----

    private static Path dir() { return server.getWorldPath(LevelResource.ROOT).resolve("rtai"); }

    private static List<Path> saved() {
        Path d = dir().resolve("scripts");
        if (!Files.isDirectory(d)) return List.of();
        try (var s = Files.list(d)) {
            return s.filter(p -> p.toString().endsWith(".js")).sorted().toList();
        } catch (IOException e) {
            LOG.error("Cannot list scripts", e);
            return List.of();
        }
    }

    private static void reset() {
        hooks = new HashMap<>();
        events = new HashMap<>();
        timers = new ArrayList<>();
        onceQueue = new ArrayList<>();
        recipes = new ArrayList<>();
        commands = new HashMap<>();
        hookErrors = new HashMap<>();
        uis.clear();
        fx = new JsonObject();
        Content.SERVER.clear();
        api = new GameApi();
        exec(1000, cx -> {
            scope = cx.initStandardObjects();
            ScriptableObject.deleteProperty(scope, "JavaAdapter");
            ScriptableObject.putProperty(scope, "game", Context.javaToJS(api, scope));
            cx.evaluateString(scope, "var shared = {};", "init", 1, null);
            return null;
        });
    }

    public static void load(MinecraftServer s) {
        server = s;
        try {
            Path f = dir().resolve("slots.json");
            slots = Files.exists(f) ? GSON.fromJson(Files.readString(f), new TypeToken<LinkedHashMap<String, Integer>>() {}.getType())
                    : new LinkedHashMap<>();
            Path st = dir().resolve("store.json");
            store = Files.exists(st) ? JsonParser.parseString(Files.readString(st)).getAsJsonObject() : new JsonObject();
        } catch (Exception e) {
            LOG.error("Cannot read saved state", e);
        }
        replay();
    }

    private static void replay() {
        reset();
        replaying = true;
        for (Path p : saved()) {
            try {
                evaluate(Files.readString(p), p.getFileName().toString());
            } catch (Exception e) {
                report("Saved script " + p.getFileName() + " failed: " + e.getMessage());
            }
        }
        replaying = false;
        syncAll();
    }

    public static void unload() {
        if (server == null) return;
        saveState();
        Content.SERVER.clear();
        hooks.clear();
        events.clear();
        timers.clear();
        commands.clear();
        registeredCommands.clear();
        uis.clear();
        server = null;
    }

    static void saveState() {
        try {
            Files.createDirectories(dir());
            Files.writeString(dir().resolve("slots.json"), GSON.toJson(slots));
            Files.writeString(dir().resolve("store.json"), GSON.toJson(store));
        } catch (IOException e) {
            LOG.error("Cannot save state", e);
        }
    }

    private static void evaluate(String code, String name) {
        exec(5000, cx -> {
            cx.evaluateString(scope, "(function(){\n" + code + "\n})();", name, 0, null);
            List<Function> once = onceQueue;
            onceQueue = new ArrayList<>();
            for (Function fn : once) fn.call(cx, scope, scope, new Object[0]);
            return null;
        });
    }

    /** Runs a new script. On failure the mod's registrations are rolled back and the error is returned. */
    public static String apply(String code) {
        var oldHooks = new HashMap<String, Map<String, Function>>();
        hooks.forEach((k, v) -> oldHooks.put(k, new HashMap<>(v)));
        var oldEvents = new HashMap<String, List<Listener>>();
        events.forEach((k, v) -> oldEvents.put(k, new ArrayList<>(v)));
        var oldTimers = new ArrayList<>(timers);
        var oldSlots = new LinkedHashMap<>(slots);
        var oldRecipes = new ArrayList<>(recipes);
        var oldDefs = new ArrayList<>(Content.SERVER.all());
        String oldFx = fx.toString();
        int oldBlocks = api.pendingBlocks();
        try {
            evaluate(code, "ai.js");
            Path d = dir().resolve("scripts");
            Files.createDirectories(d);
            Files.writeString(d.resolve(String.format("%013d.js", System.currentTimeMillis())), code);
            saveState();
            api.syncRecipes();
            return null;
        } catch (Exception e) {
            hooks = oldHooks;
            events = oldEvents;
            timers = oldTimers;
            slots = oldSlots;
            recipes = oldRecipes;
            onceQueue = new ArrayList<>();
            fx = JsonParser.parseString(oldFx).getAsJsonObject();
            api.truncateBlocks(oldBlocks);
            Content.SERVER.clear();
            oldDefs.forEach(Content.SERVER::put);
            syncAll();
            return String.valueOf(e.getMessage());
        }
    }

    /** Removes the newest script and rebuilds everything else. Blocks already placed stay in the world. */
    public static boolean undo() {
        List<Path> all = saved();
        if (all.isEmpty()) return false;
        Path last = all.get(all.size() - 1);
        try {
            Files.move(last, last.resolveSibling(last.getFileName() + ".undone"));
        } catch (IOException e) {
            LOG.error("Undo failed", e);
            return false;
        }
        replay();
        api.syncRecipes();
        return true;
    }

    /** Compact description of what already exists, so the AI can build on it. */
    public static String describe() {
        StringBuilder b = new StringBuilder();
        for (Content.Def d : Content.SERVER.all())
            b.append(d.kind).append(" rtai:").append(d.id).append(" \"").append(d.str("name", d.id)).append("\"\n");
        b.append("events in use: ").append(events.keySet()).append("\nhud ids / visuals: ").append(fx)
                .append("\nfree slots: items ").append(dev.rtai.RTAI.ITEM_SLOTS - count("item:"))
                .append(", blocks ").append(dev.rtai.RTAI.BLOCK_SLOTS - count("block:"));
        return b.toString();
    }

    private static long count(String prefix) { return slots.keySet().stream().filter(k -> k.startsWith(prefix)).count(); }

    // ---- input from clients ----

    public static void action(ServerPlayer p, String kind, String data) {
        if (server == null) return;
        try {
            if (kind.equals("key")) fire("key", p, Integer.parseInt(data));
            else if (kind.equals("ui")) {
                Listener l = uis.get(p.getUUID());
                if (l == null) return;
                JsonObject o = JsonParser.parseString(data).getAsJsonObject();
                Object values = exec(1000, cx -> cx.evaluateString(scope, "(" + o.get("values") + ")", "ui", 1, null));
                run(l, "ui", new ArrayList<>(), p, o.get("id").getAsString(), values);
            }
        } catch (RuntimeException e) {
            report("Input handling failed: " + e.getMessage());
        }
    }

    // ---- sync ----

    public static void recipes() {
        if (server != null) api.syncRecipes();
    }


    static void send(String kind, String json) {
        if (server != null) PacketDistributor.sendToAllPlayers(new Net.ToClient(kind, json));
    }

    public static void sync(ServerPlayer p) {
        PacketDistributor.sendToPlayer(p, new Net.ToClient("reset", "{}"));
        for (Content.Def d : Content.SERVER.all()) PacketDistributor.sendToPlayer(p, new Net.ToClient("def", d.toJson()));
        PacketDistributor.sendToPlayer(p, new Net.ToClient("fx", fx.toString()));
        api.sendRecipes(p);
    }

    static void syncAll() {
        if (server != null) server.getPlayerList().getPlayers().forEach(Scripts::sync);
    }
}
