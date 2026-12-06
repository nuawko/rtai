package dev.rtai.game;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.rtai.Config;
import dev.rtai.Net;
import dev.rtai.ai.AiClient;
import dev.rtai.ai.Prompts;
import dev.rtai.script.Scripts;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Picks a random player every interval and turns their wish into a live change. */
public class Rounds {
    public static boolean enabled = true;
    private static int ticks;
    private static UUID chosen;
    private static int timeLeft;
    private static boolean busy;
    /** changes on world load/unload so late AI answers are dropped */
    private static int session;

    public static void reset() {
        ticks = 0;
        chosen = null;
        busy = false;
        enabled = true;
        session++;
    }

    public static void tick(MinecraftServer server) {
        if (chosen != null && --timeLeft <= 0) {
            say(server, "§7[AI] Время вышло, ход сгорел.");
            endTurn(server);
        }
        if (!enabled || busy || chosen != null || server.getPlayerList().getPlayerCount() == 0) return;
        if (++ticks >= Config.INTERVAL.get() * 20) choose(server);
    }

    public static boolean choose(MinecraftServer server) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (busy || players.isEmpty()) return false;
        ServerPlayer p = players.get(new Random().nextInt(players.size()));
        ticks = 0;
        chosen = p.getUUID();
        timeLeft = Config.PROMPT_TIME.get() * 20;
        say(server, "§d[AI] §e" + p.getGameProfile().getName() + "§d может изменить мир!");
        p.sendSystemMessage(Component.literal("§aНажми G, чтобы написать запрос (" + Config.PROMPT_TIME.get() + " сек)."));
        PacketDistributor.sendToPlayer(p, new Net.ToClient("turn", String.valueOf(Config.PROMPT_TIME.get())));
        return true;
    }

    private static void endTurn(MinecraftServer server) {
        ServerPlayer p = chosen == null ? null : server.getPlayerList().getPlayer(chosen);
        if (p != null) PacketDistributor.sendToPlayer(p, new Net.ToClient("turn", "0"));
        chosen = null;
        ticks = 0;
    }

    public static void submit(ServerPlayer p, String text) {
        if (!p.getUUID().equals(chosen)) {
            p.sendSystemMessage(Component.literal("§c[AI] Сейчас не твой ход."));
            return;
        }
        if (text.isBlank()) return;
        endTurn(p.server);
        generate(p.server, p.getGameProfile().getName(), text.strip());
    }

    public static void generate(MinecraftServer server, String author, String request) {
        if (busy) {
            say(server, "§c[AI] Предыдущий запрос ещё выполняется.");
            return;
        }
        busy = true;
        int mySession = session;
        AiClient.isSafe(request, false).whenComplete((safe, err) -> server.execute(() -> {
            if (mySession != session) return;
            if (!safe) {
                say(server, "§c[AI] Запрос отклонён: защита от инъекций промпта сочла его опасным. §7Напиши просто, что добавить в мир.");
                busy = false;
                return;
            }
            run(server, author, request, mySession);
        }));
    }

    private static void run(MinecraftServer server, String author, String request, int mySession) {
        say(server, "§d[AI] " + author + ": §f" + request);
        say(server, "§7[AI] Придумываю и программирую...");
        List<JsonObject> chat = new ArrayList<>();
        chat.add(AiClient.message("system", Prompts.SYSTEM));
        chat.add(AiClient.message("user", "Already existing content:\n" + Scripts.describe()
                + "\nOnline players: " + server.getPlayerList().getPlayers().stream().map(p -> p.getGameProfile().getName()).toList()
                + "\nRequest from player " + author + ": " + request));
        attempt(server, chat, 0, mySession);
    }

    private static void attempt(MinecraftServer server, List<JsonObject> chat, int n, int mySession) {
        AiClient.chat(chat).whenComplete((answer, error) -> server.execute(() -> {
            if (mySession != session) return;
            if (error != null) {
                LogUtils.getLogger().error("AI request failed", error);
                say(server, "§c[AI] Ошибка запроса: " + error.getMessage());
                busy = false;
                return;
            }
            String code = AiClient.code(answer);
            String problem = Scripts.apply(code);
            if (problem == null) {
                say(server, "§a[AI] Готово! Изменение уже в игре. §7(/rtai undo — откатить)");
                busy = false;
            } else if (n < Config.FIX_ATTEMPTS.get()) {
                LogUtils.getLogger().warn("AI script failed: {}\n{}", problem, code);
                say(server, "§e[AI] Ошибка в коде, исправляю (" + (n + 1) + ")...");
                chat.add(AiClient.message("assistant", answer));
                chat.add(AiClient.message("user", "The script failed and was rolled back: " + problem
                        + "\nReply with the complete corrected script."));
                attempt(server, chat, n + 1, mySession);
            } else {
                say(server, "§c[AI] Не получилось: " + problem);
                busy = false;
            }
        }));
    }

    private static void say(MinecraftServer server, String msg) {
        server.getPlayerList().broadcastSystemMessage(Component.literal(msg), false);
    }
}
