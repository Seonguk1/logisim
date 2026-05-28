package circgen.netlist;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts JSON objects into {@link Netlist.Circuit}, {@link Netlist.Io}, and
 * {@link Netlist.Component} records. Foreach macros inside {@code components}
 * arrays are pre-expanded via {@link MacroExpander} before each entry is
 * turned into a {@link Netlist.Component}.
 *
 * <p>{@link #parseComponent} is split into small {@code parseXxx(JsonObject)}
 * helpers so its body reads as a flat list of field extractions rather than a
 * single 65-line block.
 */
public final class ComponentParser {
  private ComponentParser() {}

  /** Parse one circuit JSON object → {@link Netlist.Circuit}. */
  public static Netlist.Circuit parseCircuit(JsonObject obj) {
    String name = JsonUtil.reqStr(obj, "name");
    Netlist.Io io = parseIo(obj.has("io") ? obj.getAsJsonObject("io") : null);
    List<Netlist.Component> components = parseComponentsArray(JsonUtil.reqArr(obj, "components"));
    return new Netlist.Circuit(name, io, components);
  }

  /** Walk a circuit's components array, expanding inline {@code foreach} macros. */
  private static List<Netlist.Component> parseComponentsArray(JsonArray arr) {
    List<Netlist.Component> result = new ArrayList<>();
    for (JsonElement el : arr) {
      JsonObject compObj = el.getAsJsonObject();
      if (compObj.has("foreach")) {
        for (JsonObject expanded : MacroExpander.expandForeach(compObj)) {
          result.add(parseComponent(expanded));
        }
      } else if (isCommentOnly(compObj)) {
        // Skip {"_comment": "..."} sectioning markers.
        continue;
      } else {
        result.add(parseComponent(compObj));
      }
    }
    return result;
  }

  private static Netlist.Io parseIo(JsonObject obj) {
    if (obj == null) {
      return new Netlist.Io(List.of(), List.of(), Map.of());
    }
    List<String> in  = obj.has("in")  ? JsonUtil.toStringList(obj.get("in"))  : List.of();
    List<String> out = obj.has("out") ? JsonUtil.toStringList(obj.get("out")) : List.of();
    Map<String, Integer> widths = Map.of();
    if (obj.has("widths") && obj.get("widths").isJsonObject()) {
      Map<String, Integer> w = new LinkedHashMap<>();
      for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("widths").entrySet()) {
        w.put(e.getKey(), e.getValue().getAsInt());
      }
      widths = Map.copyOf(w);
    }
    return new Netlist.Io(in, out, widths);
  }

  private static Netlist.Component parseComponent(JsonObject obj) {
    String id    = JsonUtil.reqStr(obj, "id");
    String type  = JsonUtil.reqStr(obj, "type");
    String out   = JsonUtil.optStr(obj, "out");
    String label = JsonUtil.optStr(obj, "label");
    String size  = JsonUtil.optStr(obj, "size");
    String of    = JsonUtil.optStr(obj, "of");
    Integer inputs = obj.has("inputs") ? obj.get("inputs").getAsInt() : null;
    Long value     = obj.has("value")  ? obj.get("value").getAsLong()  : null;
    Integer width  = obj.has("width")  ? obj.get("width").getAsInt()   : null;
    Integer selectBits = obj.has("select_bits") ? obj.get("select_bits").getAsInt() : null;
    Integer cols = obj.has("cols") ? obj.get("cols").getAsInt() : null;
    Integer rows = obj.has("rows") ? obj.get("rows").getAsInt() : null;
    String inputType = JsonUtil.optStr(obj, "input_type");
    Integer addrBits = obj.has("addr_bits") ? obj.get("addr_bits").getAsInt() : null;
    Integer dataBits = obj.has("data_bits") ? obj.get("data_bits").getAsInt() : null;

    List<Long> contents = parseContents(obj);
    List<String> in     = parseInField(obj, id);
    Map<String, String>  ports  = parsePorts(obj);
    Map<String, Object>  attrs  = parseAttrs(obj);
    Map<String, Integer> layout = parseLayout(obj);
    String autoLayout   = JsonUtil.optStr(obj, "auto_layout");

    return new Netlist.Component(id, type, in, out, label, inputs, size, of, ports, attrs,
        value, width, selectBits, cols, rows, inputType, addrBits, dataBits, contents, layout,
        autoLayout);
  }

  // --- per-field helpers ---

  private static List<Long> parseContents(JsonObject obj) {
    if (!obj.has("contents") || !obj.get("contents").isJsonArray()) return null;
    List<Long> list = new ArrayList<>();
    for (JsonElement item : obj.getAsJsonArray("contents")) {
      list.add(item.getAsLong());
    }
    return Collections.unmodifiableList(list);
  }

  private static List<String> parseInField(JsonObject obj, String id) {
    if (!obj.has("in") || obj.get("in").isJsonNull()) return null;
    JsonElement inEl = obj.get("in");
    if (inEl.isJsonPrimitive()) return List.of(inEl.getAsString());
    if (inEl.isJsonArray())     return JsonUtil.toStringList(inEl);
    throw new IllegalArgumentException(
        "Component " + id + ": 'in' must be a string or array of strings");
  }

  private static Map<String, String> parsePorts(JsonObject obj) {
    if (!obj.has("ports") || !obj.get("ports").isJsonObject()) return null;
    Map<String, String> ports = new LinkedHashMap<>();
    MacroExpander.expandPorts(obj.getAsJsonObject("ports"), ports);
    return Collections.unmodifiableMap(ports);
  }

  private static Map<String, Object> parseAttrs(JsonObject obj) {
    if (!obj.has("attrs") || !obj.get("attrs").isJsonObject()) return null;
    Map<String, Object> attrs = JsonUtil.GSON.fromJson(
        obj.get("attrs"),
        new TypeToken<LinkedHashMap<String, Object>>(){}.getType());
    return Collections.unmodifiableMap(attrs);
  }

  private static Map<String, Integer> parseLayout(JsonObject obj) {
    if (!obj.has("layout") || !obj.get("layout").isJsonObject()) return null;
    Map<String, Integer> lay = new LinkedHashMap<>();
    for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("layout").entrySet()) {
      lay.put(e.getKey(), e.getValue().getAsInt());
    }
    return Collections.unmodifiableMap(lay);
  }

  /** True if every key on the object is underscore-prefixed (used as inline doc). */
  private static boolean isCommentOnly(JsonObject obj) {
    if (obj.entrySet().isEmpty()) return false;
    for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
      if (!e.getKey().startsWith("_")) return false;
    }
    return true;
  }
}
