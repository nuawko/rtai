package dev.rtai.client;

import dev.rtai.Net;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public class PromptScreen extends Screen {
    private EditBox input;
    private String draft = "";

    public PromptScreen() { super(Component.literal("Как изменить мир?")); }

    @Override
    protected void init() {
        int w = Math.min(420, width - 32), x = (width - w) / 2, y = height / 2 - 20;
        input = new EditBox(font, x, y, w, 20, title);
        input.setMaxLength(2000);
        input.setValue(draft);
        input.setResponder(s -> draft = s);
        addRenderableWidget(input);
        addRenderableWidget(Button.builder(Component.literal("Воплотить"), b -> send()).bounds(x, y + 28, w / 2 - 4, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Отмена"), b -> onClose()).bounds(x + w / 2 + 4, y + 28, w / 2 - 4, 20).build());
        setInitialFocus(input);
    }

    private void send() {
        if (draft.isBlank()) return;
        PacketDistributor.sendToServer(new Net.Prompt(draft));
        ClientState.turnTicks = 0;
        onClose();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
            send();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        g.drawCenteredString(font, title, width / 2, height / 2 - 50, 0xffffff);
        g.drawCenteredString(font, "Осталось: " + ClientState.turnTicks / 20 + " сек", width / 2, height / 2 - 36, 0xaaaaaa);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
