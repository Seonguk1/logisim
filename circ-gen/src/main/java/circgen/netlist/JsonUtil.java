package circgen.netlist;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Static JSON helpers used across the netlist parser pipeline. Pure helpers
 * (reqStr / optStr / reqArr / toStringList) plus a small file-reading
 * convenience ({@link #readJson}). The shared {@link Gson} instance is exposed
 * package-private so other parser classes can use it for type-token decoding.
 */
public final class JsonUtil {
  static final Gson GSON = new Gson();

  private JsonUtil() {}

  /** Read a UTF-8 JSON file and parse to {@link JsonObject}. */
  public static JsonObject readJson(Path path) throws IOException {
    String content = Files.readString(path, StandardCharsets.UTF_8);
    JsonObject obj = GSON.fromJson(content, JsonObject.class);
    if (obj == null) {
      throw new IllegalArgumentException("Empty or invalid JSON: " + path);
    }
    return obj;
  }

  /** Required string field; throws if missing or null. */
  public static String reqStr(JsonObject obj, String key) {
    if (!obj.has(key) || obj.get(key).isJsonNull()) {
      throw new IllegalArgumentException("Missing required field: " + key);
    }
    return obj.get(key).getAsString();
  }

  /** Optional string field; returns null if missing or null. */
  public static String optStr(JsonObject obj, String key) {
    return (obj.has(key) && !obj.get(key).isJsonNull()) ? obj.get(key).getAsString() : null;
  }

  /** Required JSON array field. */
  public static JsonArray reqArr(JsonObject obj, String key) {
    if (!obj.has(key) || !obj.get(key).isJsonArray()) {
      throw new IllegalArgumentException("Missing or non-array field: " + key);
    }
    return obj.getAsJsonArray(key);
  }

  /** Convert a JSON array of strings to an unmodifiable List. */
  public static List<String> toStringList(JsonElement el) {
    if (!el.isJsonArray()) {
      throw new IllegalArgumentException("Expected array, got " + el);
    }
    List<String> result = new ArrayList<>();
    for (JsonElement item : el.getAsJsonArray()) {
      result.add(item.getAsString());
    }
    return Collections.unmodifiableList(result);
  }
}
