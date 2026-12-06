package dev.rtai;

import dev.rtai.game.Rounds;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.function.BiConsumer;

public class Net {
    /** Server -> client. kind: reset | def | fx | turn */
    public record ToClient(String kind, String json) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<ToClient> TYPE = new CustomPacketPayload.Type<>(RTAI.id("to_client"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ToClient> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), ToClient::kind, ByteBufCodecs.stringUtf8(262144), ToClient::json, ToClient::new);
        @Override public CustomPacketPayload.Type<ToClient> type() { return TYPE; }
    }

    /** Client -> server: the chosen player's request. */
    public record Prompt(String text) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Prompt> TYPE = new CustomPacketPayload.Type<>(RTAI.id("prompt"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Prompt> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(2000), Prompt::text, Prompt::new);
        @Override public CustomPacketPayload.Type<Prompt> type() { return TYPE; }
    }

    /** Client -> server: key presses and UI clicks. kind: key | ui */
    public record Action(String kind, String data) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<Action> TYPE = new CustomPacketPayload.Type<>(RTAI.id("action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(16), Action::kind, ByteBufCodecs.stringUtf8(65536), Action::data, Action::new);
        @Override public CustomPacketPayload.Type<Action> type() { return TYPE; }
    }

    /** Set by the client entry point; keeps client classes off the dedicated server. */
    public static BiConsumer<String, String> clientHandler = (k, j) -> {};

    static void register(RegisterPayloadHandlersEvent event) {
        var reg = event.registrar("1");
        reg.playToClient(ToClient.TYPE, ToClient.CODEC,
                (msg, ctx) -> ctx.enqueueWork(() -> clientHandler.accept(msg.kind(), msg.json())));
        reg.playToServer(Action.TYPE, Action.CODEC, (msg, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer p) dev.rtai.script.Scripts.action(p, msg.kind(), msg.data());
        }));
        reg.playToServer(Prompt.TYPE, Prompt.CODEC, (msg, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer p) Rounds.submit(p, msg.text());
        }));
    }
}
