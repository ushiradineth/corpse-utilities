package dev.corpseutilities;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

public final class Messages {
    private static final Map<String, String> ENGLISH = load();
    private Messages() {}

    private static Map<String, String> load() {
        try (var reader = new InputStreamReader(Objects.requireNonNull(Messages.class.getResourceAsStream(
                "/assets/corpseutilities/lang/en_us.json")), StandardCharsets.UTF_8)) {
            return new Gson().fromJson(reader, new TypeToken<Map<String, String>>() {}.getType());
        } catch (Exception e) {
            throw new IllegalStateException("Missing Corpse Utilities English messages", e);
        }
    }

    public static Component text(String key, Object... arguments) {
        String fullKey = "message.corpseutilities." + key;
        // Vanilla's fallback is readable without the addon; installed translations can still override it.
        return Component.translatableWithFallback(fullKey, Objects.requireNonNull(ENGLISH.get(fullKey), key), arguments);
    }

    public static void send(ServerPlayer player, String key, Object... arguments) {
        player.sendSystemMessage(text(key, arguments));
    }

    public static void error(ServerPlayer player, String key, Object... arguments) {
        player.sendSystemMessage(text(key, arguments).copy().withStyle(ChatFormatting.RED));
    }
}
