package dev.rtai.content;

import com.google.gson.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Runtime definitions of everything the AI invented. Same structure on server and client. */
public class Content {
    public static class Def {
        public final String kind, id;
        public final int slot;
        public final JsonObject data;

        public Def(String kind, String id, int slot, JsonObject data) {
            this.kind = kind;
            this.id = id;
            this.slot = slot;
            this.data = data;
        }

        public String str(String k, String fallback) {
            return data.has(k) && data.get(k).isJsonPrimitive() ? data.get(k).getAsString() : fallback;
        }

        public double num(String k, double fallback) {
            try {
                return data.has(k) ? data.get(k).getAsDouble() : fallback;
            } catch (RuntimeException e) {
                return fallback;
            }
        }

        public boolean flag(String k) {
            return data.has(k) && data.get(k).isJsonPrimitive() && data.get(k).getAsBoolean();
        }

        public String toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("kind", kind);
            o.addProperty("id", id);
            o.addProperty("slot", slot);
            o.add("data", data);
            return o.toString();
        }

        public static Def fromJson(String s) {
            JsonObject o = JsonParser.parseString(s).getAsJsonObject();
            return new Def(o.get("kind").getAsString(), o.get("id").getAsString(), o.get("slot").getAsInt(), o.getAsJsonObject("data"));
        }
    }

    // In single player the client and server share this class, so the two sides are kept apart.
    public static final Store SERVER = new Store(), CLIENT = new Store();

    public static class Store {
        private final Map<String, Def> byId = new ConcurrentHashMap<>();
        private final Map<String, Def> bySlot = new ConcurrentHashMap<>();
        /** bumps on every change so renderers can drop caches */
        public volatile int version;

        public void put(Def d) {
            byId.put(d.kind + ":" + d.id, d);
            bySlot.put(d.kind + ":" + d.slot, d);
            version++;
        }

        public Def get(String kind, String id) { return byId.get(kind + ":" + id); }
        public Def slot(String kind, int slot) { return bySlot.get(kind + ":" + slot); }
        public Collection<Def> all() { return byId.values(); }

        public void clear() {
            byId.clear();
            bySlot.clear();
            version++;
        }
    }

    /** Lookup from game logic that runs on both sides. */
    public static Def slot(String kind, int slot) {
        Def d = SERVER.slot(kind, slot);
        return d != null ? d : CLIENT.slot(kind, slot);
    }

    public static Def get(String kind, String id) {
        Def d = SERVER.get(kind, id);
        return d != null ? d : CLIENT.get(kind, id);
    }

    public static Collection<Def> all() {
        return SERVER.all().isEmpty() ? CLIENT.all() : SERVER.all();
    }
}
