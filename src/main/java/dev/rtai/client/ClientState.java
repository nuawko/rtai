package dev.rtai.client;

import com.google.gson.*;
import dev.rtai.content.Content;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

public class ClientState {
    static JsonObject fx = new JsonObject();
    static int turnTicks;

    static void receive(String kind, String json) {
        switch (kind) {
            case "reset" -> {
                Content.CLIENT.clear();
                fx = new JsonObject();
            }
            case "def" -> Content.CLIENT.put(Content.Def.fromJson(json));
            case "fx" -> fx = JsonParser.parseString(json).getAsJsonObject();
            case "turn" -> {
                turnTicks = Integer.parseInt(json) * 20;
                if (turnTicks == 0 && Minecraft.getInstance().screen instanceof PromptScreen)
                    Minecraft.getInstance().setScreen(null);
            }
            case "sound" -> Sounds.play(JsonParser.parseString(json).getAsJsonObject());
            case "ui" -> Minecraft.getInstance().setScreen(new UiScreen(JsonParser.parseString(json).getAsJsonObject()));
            case "closeui" -> {
                if (Minecraft.getInstance().screen instanceof UiScreen u) {
                    u.serverClosed = true;
                    Minecraft.getInstance().setScreen(null);
                }
            }
            default -> {}
        }
    }

    static void clear() {
        Content.CLIENT.clear();
        fx = new JsonObject();
        turnTicks = 0;
    }

    static void hud(GuiGraphics g) {
        var mc = Minecraft.getInstance();
        if (mc.options.hideGui) return;
        int w = g.guiWidth(), h = g.guiHeight();
        try {
            if (fx.has("tint")) g.fill(0, 0, w, h, Textures.color(fx.get("tint").getAsString()));
            for (String prefix : new String[]{"rect:", "hud:"})
                for (var e : fx.entrySet()) {
                    if (!e.getKey().startsWith(prefix)) continue;
                    JsonObject o = e.getValue().getAsJsonObject();
                    int x = (int) (o.get("x").getAsDouble() * w), y = (int) (o.get("y").getAsDouble() * h);
                    int color = Textures.color(o.get("color").getAsString());
                    if (prefix.equals("rect:"))
                        g.fill(x, y, x + (int) (o.get("w").getAsDouble() * w), y + (int) (o.get("h").getAsDouble() * h), color);
                    else g.drawString(mc.font, o.get("text").getAsString(), x, y, color);
                }
        } catch (RuntimeException ignored) {
            // bad AI-provided HUD data
        }
        if (turnTicks > 0)
            g.drawCenteredString(mc.font, "§dТвой ход! Нажми G — " + turnTicks / 20 + " сек", w / 2, 12, 0xffffff);
    }
}
