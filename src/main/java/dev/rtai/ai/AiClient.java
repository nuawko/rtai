package dev.rtai.ai;

import com.google.gson.*;
import com.mojang.logging.LogUtils;
import dev.rtai.Config;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.regex.*;

/** Minimal client for any OpenAI-compatible /chat/completions endpoint, with an optional fallback endpoint. */
public class AiClient {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    private static final Pattern CODE = Pattern.compile("```(?:javascript|js)?[ \\t]*\\r?\\n(.*?)```", Pattern.DOTALL);

    public static JsonObject message(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content);
        return m;
    }

    public static CompletableFuture<String> chat(List<JsonObject> messages) {
        CompletableFuture<String> primary = send(Config.BASE_URL.get(), Config.apiKey(), Config.MODEL.get(), messages);
        return primary.exceptionallyCompose(err -> {
            String url = Config.FALLBACK_URL.get();
            if (url.isBlank()) return CompletableFuture.failedFuture(err);
            LogUtils.getLogger().warn("Main AI endpoint failed ({}), trying fallback", reason(err));
            String model = Config.FALLBACK_MODEL.get().isBlank() ? Config.MODEL.get() : Config.FALLBACK_MODEL.get();
            return send(url, Config.fallbackKey(), model, messages).exceptionallyCompose(err2 ->
                    CompletableFuture.failedFuture(new IllegalStateException("main: " + reason(err) + " | fallback: " + reason(err2))));
        });
    }

    private static String reason(Throwable t) {
        while ((t instanceof CompletionException || t instanceof java.util.concurrent.ExecutionException) && t.getCause() != null) t = t.getCause();
        return String.valueOf(t.getMessage());
    }

    private static final Pattern SAFE_WORD = Pattern.compile("\\b(safe|unsafe)\\b");

    /**
     * Checks a player prompt for prompt injection using the guard model (llama-prompt-guard-2 on Groq).
     * llama-prompt-guard is a classification model: it only accepts a single user message and its raw output is
     * just one token — either "safe" or "unsafe" (a float logprob value only appears if logprobs are requested,
     * which we don't do here). So we parse the returned text word.
     * Completes with true when the prompt is safe.
     * If the guard endpoint fails the request is allowed through (fail-open) so the game never stalls; set failClosed=true to block instead.
     */
    public static CompletableFuture<Boolean> isSafe(String prompt, boolean failClosed) {
        if (!Config.GUARD_ENABLED.get()) return CompletableFuture.completedFuture(true);
        List<JsonObject> msgs = List.of(message("user", prompt));
        return send(Config.GUARD_URL.get(), Config.guardKey(), Config.GUARD_MODEL.get(), msgs)
                .thenApply(a -> {
                    // Model output should be exactly "safe" or "unsafe"; find the last such word to be robust
                    // against any extra tokens some endpoints may append.
                    Matcher m = SAFE_WORD.matcher(a.strip().toLowerCase(Locale.ROOT));
                    String word = null;
                    while (m.find()) word = m.group(1);
                    if (word == null) {
                        LogUtils.getLogger().warn("Prompt guard returned unrecognized answer '{}', {}", a.strip(),
                                failClosed ? "blocking the prompt" : "allowing the prompt anyway");
                        return !failClosed;
                    }
                    boolean safe = word.equals("safe");
                    LogUtils.getLogger().info("Prompt guard verdict: {}", word);
                    return safe;
                })
                .exceptionally(err -> {
                    LogUtils.getLogger().warn("Prompt guard request failed ({}), {}", reason(err),
                            failClosed ? "blocking the prompt" : "allowing the prompt anyway");
                    return !failClosed;
                });
    }

    private static CompletableFuture<String> send(String baseUrl, String key, String model, List<JsonObject> messages) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("max_tokens", Config.MAX_TOKENS.get());
        JsonArray arr = new JsonArray();
        messages.forEach(arr::add);
        body.add("messages", arr);
        HttpRequest.Builder req;
        try {
            req = HttpRequest.newBuilder(URI.create(baseUrl.replaceAll("/+$", "") + "/chat/completions"))
                    .timeout(Duration.ofSeconds(Config.TIMEOUT.get()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        } catch (RuntimeException e) {
            return CompletableFuture.failedFuture(e);
        }
        if (!key.isBlank()) req.header("Authorization", "Bearer " + key);
        return HTTP.sendAsync(req.build(), HttpResponse.BodyHandlers.ofString()).thenApply(r -> {
            if (r.statusCode() / 100 != 2)
                throw new IllegalStateException("HTTP " + r.statusCode() + ": " + r.body().substring(0, Math.min(300, r.body().length())));
            JsonObject choice = JsonParser.parseString(r.body()).getAsJsonObject().getAsJsonArray("choices").get(0).getAsJsonObject();
            if (choice.has("finish_reason") && !choice.get("finish_reason").isJsonNull()
                    && choice.get("finish_reason").getAsString().equals("length"))
                throw new IllegalStateException("Answer was cut off, raise maxTokens");
            return choice.getAsJsonObject("message").get("content").getAsString();
        });
    }

    public static String code(String answer) {
        Matcher m = CODE.matcher(answer);
        return m.find() ? m.group(1) : answer;
    }
}
