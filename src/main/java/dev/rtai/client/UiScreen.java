package dev.rtai.client;

import com.google.gson.*;
import dev.rtai.Net;
import dev.rtai.content.Lookup;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.LinkedHashMap;
import java.util.Map;

/** A screen described entirely by an AI-written JSON layout. Positions and sizes are fractions of the screen. */
public class UiScreen extends Screen {
    private final JsonObject spec;
    private final Map<String, EditBox> inputs = new LinkedHashMap<>();
    boolean serverClosed;

    public UiScreen(JsonObject spec) {
        super(Component.literal(spec.has("title") ? spec.get("title").getAsString() : ""));
        this.spec = spec;
    }

    private JsonArray widgets() { return spec.has("widgets") ? spec.getAsJsonArray("widgets") : new JsonArray(); }
    private double d(JsonObject o, String k, double f) { return o.has(k) ? o.get(k).getAsDouble() : f; }
    private String s(JsonObject o, String k, String f) { return o.has(k) ? o.get(k).getAsString() : f; }

    @Override
    protected void init() {
        inputs.clear();
        int count = 0;
        for (JsonElement el : widgets()) {
            if (++count > 100) break;
            try {
                JsonObject o = el.getAsJsonObject();
                String type = s(o, "type", "text");
                int x = (int) (d(o, "x", 0.3) * width), y = (int) (d(o, "y", 0.3) * height);
                int w = Math.max(20, (int) (d(o, "w", 0.2) * width)), h = Math.max(14, (int) (d(o, "h", 0.06) * height));
                String id = s(o, "id", "w" + count);
                if (type.equals("button")) {
                    boolean close = o.has("close") && o.get("close").getAsBoolean();
                    addRenderableWidget(Button.builder(Component.literal(s(o, "text", id)), b -> click(id, close)).bounds(x, y, w, h).build());
                } else if (type.equals("input")) {
                    EditBox box = new EditBox(font, x, y, w, h, Component.literal(id));
                    box.setMaxLength(500);
                    box.setValue(s(o, "text", ""));
                    inputs.put(id, box);
                    addRenderableWidget(box);
                }
            } catch (RuntimeException ignored) {
                // skip a broken widget, keep the rest
            }
        }
    }

    private void click(String id, boolean close) {
        JsonObject values = new JsonObject();
        inputs.forEach((k, v) -> values.addProperty(k, v.getValue()));
        JsonObject msg = new JsonObject();
        msg.addProperty("id", id);
        msg.add("values", values);
        PacketDistributor.sendToServer(new Net.Action("ui", msg.toString()));
        if (close) {
            serverClosed = true;
            onClose();
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        super.renderBackground(g, mx, my, pt);
        int count = 0;
        for (JsonElement el : widgets()) {
            if (++count > 100) break;
            try {
                JsonObject o = el.getAsJsonObject();
                String type = s(o, "type", "text");
                int x = (int) (d(o, "x", 0.3) * width), y = (int) (d(o, "y", 0.3) * height);
                int color = o.has("color") ? Textures.color(o.get("color").getAsString()) : 0xffffffff;
                switch (type) {
                    case "rect" -> g.fill(x, y, x + (int) (d(o, "w", 0.1) * width), y + (int) (d(o, "h", 0.1) * height), color);
                    case "text" -> {
                        if (o.has("w")) g.drawWordWrap(font, Component.literal(s(o, "text", "")), x, y, (int) (d(o, "w", 0.3) * width), color | 0xff000000);
                        else g.drawString(font, s(o, "text", ""), x, y, color | 0xff000000);
                    }
                    case "item" -> {
                        ItemStack st = new ItemStack(Lookup.item(s(o, "item", "minecraft:stone")), (int) d(o, "count", 1));
                        g.renderItem(st, x, y);
                        g.renderItemDecorations(font, st, x, y);
                    }
                    default -> {}
                }
            } catch (RuntimeException ignored) {
                // bad widget
            }
        }
        g.drawCenteredString(font, title, width / 2, 8, 0xffffff);
    }

    @Override
    public void onClose() {
        if (!serverClosed) {
            JsonObject msg = new JsonObject();
            msg.addProperty("id", "__close");
            msg.add("values", new JsonObject());
            PacketDistributor.sendToServer(new Net.Action("ui", msg.toString()));
        }
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
