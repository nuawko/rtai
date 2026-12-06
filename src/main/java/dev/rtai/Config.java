package dev.rtai;

import net.neoforged.neoforge.common.ModConfigSpec;

public class Config {
    private static final ModConfigSpec.Builder B = new ModConfigSpec.Builder();
    public static final ModConfigSpec.ConfigValue<String> BASE_URL = B.comment("OpenAI-compatible base URL (without /chat/completions)")
            .define("baseUrl", "https://api.openai.com/v1");
    public static final ModConfigSpec.ConfigValue<String> API_KEY = B.comment("API key. Env var RTAI_API_KEY overrides it.")
            .define("apiKey", "");
    public static final ModConfigSpec.ConfigValue<String> MODEL = B.comment("Model name. Use a strong coding model.")
            .define("model", "gpt-4.1");
    public static final ModConfigSpec.IntValue MAX_TOKENS = B.defineInRange("maxTokens", 16000, 1000, 200000);
    public static final ModConfigSpec.IntValue TIMEOUT = B.defineInRange("timeoutSeconds", 300, 30, 1800);
    public static final ModConfigSpec.IntValue INTERVAL = B.comment("Seconds between rounds")
            .defineInRange("intervalSeconds", 120, 20, 3600);
    public static final ModConfigSpec.IntValue PROMPT_TIME = B.comment("Seconds the chosen player has to submit")
            .defineInRange("promptSeconds", 90, 15, 600);
    public static final ModConfigSpec.IntValue FIX_ATTEMPTS = B.comment("How many times the AI may fix a failing script")
            .defineInRange("fixAttempts", 3, 0, 10);
    public static final ModConfigSpec.ConfigValue<String> FALLBACK_URL = B.comment("Fallback endpoint, used when the main one fails (no tokens, rate limit, outage). Empty = disabled.")
            .define("fallbackBaseUrl", "");
    public static final ModConfigSpec.ConfigValue<String> FALLBACK_KEY = B.comment("Fallback API key. Env var RTAI_FALLBACK_API_KEY overrides it.")
            .define("fallbackApiKey", "");
    public static final ModConfigSpec.ConfigValue<String> FALLBACK_MODEL = B.comment("Fallback model name (empty = same as main)")
            .define("fallbackModel", "");
    public static final ModConfigSpec SPEC = B.build();

    public static String fallbackKey() {
        String env = System.getenv("RTAI_FALLBACK_API_KEY");
        return env != null && !env.isBlank() ? env : FALLBACK_KEY.get();
    }

    public static String apiKey() {
        String env = System.getenv("RTAI_API_KEY");
        return env != null && !env.isBlank() ? env : API_KEY.get();
    }
}
