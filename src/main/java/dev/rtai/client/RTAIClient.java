package dev.rtai.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.rtai.Net;
import dev.rtai.RTAI;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import java.util.ArrayList;
import java.util.List;

@Mod(value = RTAI.ID, dist = Dist.CLIENT)
public class RTAIClient {
    private static final KeyMapping KEY = new KeyMapping("key.rtai.prompt", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, "key.categories.rtai");
    private static final KeyMapping[] KEYS = new KeyMapping[6];
    private static final int[] DEFAULTS = {GLFW.GLFW_KEY_Z, GLFW.GLFW_KEY_X, GLFW.GLFW_KEY_C, GLFW.GLFW_KEY_V, GLFW.GLFW_KEY_B, GLFW.GLFW_KEY_N};
    private static Renderers.Items itemRenderer;

    public RTAIClient(IEventBus bus) {
        Net.clientHandler = ClientState::receive;
        for (int i = 0; i < KEYS.length; i++)
            KEYS[i] = new KeyMapping("key.rtai.k" + (i + 1), InputConstants.Type.KEYSYM, DEFAULTS[i], "key.categories.rtai");
        bus.addListener((RegisterKeyMappingsEvent e) -> {
            e.register(KEY);
            for (KeyMapping k : KEYS) e.register(k);
        });
        bus.addListener((EntityRenderersEvent.RegisterRenderers e) -> {
            e.registerEntityRenderer(RTAI.MOB.get(), Renderers.Mobs::new);
            e.registerEntityRenderer(RTAI.PROJECTILE.get(), Renderers.Projectiles::new);
            e.registerBlockEntityRenderer(RTAI.BLOCK_ENTITY.get(), ctx -> new Renderers.Blocks());
        });
        bus.addListener((RegisterClientExtensionsEvent e) -> {
            List<Item> items = new ArrayList<>();
            RTAI.ITEM_POOL.forEach(i -> items.add(i.get()));
            RTAI.BLOCK_ITEM_POOL.forEach(i -> items.add(i.get()));
            e.registerItem(new IClientItemExtensions() {
                @Override
                public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                    if (itemRenderer == null) itemRenderer = new Renderers.Items();
                    return itemRenderer;
                }
            }, items.toArray(Item[]::new));
        });
        bus.addListener((RegisterGuiLayersEvent e) -> e.registerAboveAll(RTAI.id("hud"), (g, delta) -> ClientState.hud(g)));

        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            if (ClientState.turnTicks > 0) ClientState.turnTicks--;
            Sounds.tick();
            var mc = Minecraft.getInstance();
            for (int i = 0; i < KEYS.length; i++)
                while (KEYS[i].consumeClick())
                    if (mc.player != null && mc.screen == null)
                        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new Net.Action("key", String.valueOf(i + 1)));
            while (KEY.consumeClick())
                if (ClientState.turnTicks > 0) Minecraft.getInstance().setScreen(new PromptScreen());
        });
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> { ClientState.clear(); Sounds.clear(); });
        NeoForge.EVENT_BUS.addListener((ViewportEvent.ComputeFogColor e) -> {
            if (!ClientState.fx.has("fog")) return;
            int c = Textures.color(ClientState.fx.get("fog").getAsString());
            e.setRed((c >> 16 & 255) / 255f);
            e.setGreen((c >> 8 & 255) / 255f);
            e.setBlue((c & 255) / 255f);
        });
    }
}
