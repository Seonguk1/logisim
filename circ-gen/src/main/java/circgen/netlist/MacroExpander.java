package circgen.netlist;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Expands {@code foreach}/{@code template} macros found in component arrays and
 * inside {@code ports} objects, plus placeholder substitution like
 * {@code "{i+1}"} in string values.
 *
 * <p>This class operates purely at the JSON level — it never references the
 * {@link Netlist} record types. Callers convert expanded {@link JsonObject}s
 * into records (see {@link ComponentParser}).
 *
 * <p>The Cartesian-product iteration that drives both {@link #expandForeach}
 * and {@link #expandPorts} lives in a single helper ({@code iterateCartesian})
 * to keep the two callers DRY.
 */
public final class MacroExpander {
  /** Matches {@code {var}}, {@code {var+N}}, {@code {var-N}}, {@code {var*N}}. */
  private static final Pattern VAR_REF =
      Pattern.compile("\\{([a-zA-Z_]\\w*)(?:\\s*([+\\-*])\\s*(-?\\d+))?\\}");

  private MacroExpander() {}

  /**
   * Expand a {@code {"foreach": {...}, "template": ...}} macro into a flat list
   * of JsonObjects with placeholders substituted. Ranges are half-open
   * {@code [start, end)}; multiple variables produce a Cartesian product.
   * {@code template} may be a single object or an array of objects. Nested
   * {@code foreach} inside an expanded template is recursively expanded.
   */
  public static List<JsonObject> expandForeach(JsonObject macro) {
    if (!macro.has("template")) {
      throw new IllegalArgumentException("foreach: missing 'template'");
    }
    JsonObject vars = macro.getAsJsonObject("foreach");
    List<JsonObject> templates = parseTemplates(macro.get("template"));

    List<JsonObject> result = new ArrayList<>();
    iterateCartesian(vars, binding -> {
      for (JsonObject t : templates) {
        JsonObject expanded = (JsonObject) substituteValue(t, binding);
        if (expanded.has("foreach")) {
          result.addAll(expandForeach(expanded));
        } else {
          result.add(expanded);
        }
      }
    });
    return result;
  }

  /**
   * Expand a ports object into a flat key→net map. Static keys are written
   * first; if a {@code foreach}/{@code template} pair is present, its expanded
   * entries are added afterward (and may overwrite static keys).
   */
  public static void expandPorts(JsonObject portsObj, Map<String, String> out) {
    for (Map.Entry<String, JsonElement> e : portsObj.entrySet()) {
      String key = e.getKey();
      if ("foreach".equals(key) || "template".equals(key)) continue;
      out.put(key, e.getValue().getAsString());
    }
    if (!portsObj.has("foreach")) return;
    if (!portsObj.has("template")) {
      throw new IllegalArgumentException("ports.foreach requires a 'template' sibling");
    }

    JsonObject vars = portsObj.getAsJsonObject("foreach");
    JsonObject template = portsObj.getAsJsonObject("template");

    iterateCartesian(vars, binding -> {
      for (Map.Entry<String, JsonElement> e : template.entrySet()) {
        String k = substituteString(e.getKey(), binding);
        String v = substituteString(e.getValue().getAsString(), binding);
        out.put(k, v);
      }
    });
  }

  // --- helpers ---

  private static List<JsonObject> parseTemplates(JsonElement el) {
    List<JsonObject> templates = new ArrayList<>();
    if (el.isJsonArray()) {
      for (JsonElement t : el.getAsJsonArray()) {
        templates.add(t.getAsJsonObject());
      }
    } else {
      templates.add(el.getAsJsonObject());
    }
    return templates;
  }

  /**
   * Iterate the Cartesian product of foreach ranges, calling {@code body} once
   * per binding. Each binding maps variable name → current value. Variables
   * iterate in declaration order with the last one as the inner loop.
   */
  private static void iterateCartesian(JsonObject foreachVars,
                                       Consumer<Map<String, Integer>> body) {
    List<String> varNames = new ArrayList<>();
    List<int[]> ranges = new ArrayList<>();
    for (Map.Entry<String, JsonElement> e : foreachVars.entrySet()) {
      JsonArray r = e.getValue().getAsJsonArray();
      if (r.size() != 2) {
        throw new IllegalArgumentException(
            "foreach var '" + e.getKey() + "' must be [start, end]");
      }
      varNames.add(e.getKey());
      ranges.add(new int[]{r.get(0).getAsInt(), r.get(1).getAsInt()});
    }

    int[] idx = new int[varNames.size()];
    while (true) {
      Map<String, Integer> binding = new LinkedHashMap<>();
      for (int i = 0; i < varNames.size(); i++) {
        binding.put(varNames.get(i), ranges.get(i)[0] + idx[i]);
      }
      body.accept(binding);

      int dim = idx.length - 1;
      while (dim >= 0) {
        idx[dim]++;
        if (idx[dim] < ranges.get(dim)[1] - ranges.get(dim)[0]) break;
        idx[dim] = 0;
        dim--;
      }
      if (dim < 0) break;
    }
  }

  /** Recursively substitute placeholders in any JSON value. */
  private static JsonElement substituteValue(JsonElement el, Map<String, Integer> binding) {
    if (el == null || el.isJsonNull()) return el;
    if (el.isJsonPrimitive()) {
      JsonPrimitive prim = el.getAsJsonPrimitive();
      if (prim.isString()) {
        return new JsonPrimitive(substituteString(prim.getAsString(), binding));
      }
      return el;
    }
    if (el.isJsonObject()) {
      JsonObject out = new JsonObject();
      for (Map.Entry<String, JsonElement> e : el.getAsJsonObject().entrySet()) {
        out.add(substituteString(e.getKey(), binding),
                substituteValue(e.getValue(), binding));
      }
      return out;
    }
    if (el.isJsonArray()) {
      JsonArray out = new JsonArray();
      for (JsonElement item : el.getAsJsonArray()) {
        out.add(substituteValue(item, binding));
      }
      return out;
    }
    return el;
  }

  /** Substitute {@code {var}}, {@code {var+N}}, {@code {var-N}}, {@code {var*N}} in a string. */
  private static String substituteString(String s, Map<String, Integer> binding) {
    if (s.indexOf('{') < 0) return s;
    Matcher m = VAR_REF.matcher(s);
    StringBuffer sb = new StringBuffer();
    while (m.find()) {
      String name = m.group(1);
      Integer val = binding.get(name);
      if (val == null) {
        // Not a foreach var — leave as-is (user-supplied placeholder).
        m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
        continue;
      }
      int result = val;
      if (m.group(2) != null) {
        int operand = Integer.parseInt(m.group(3));
        result = switch (m.group(2)) {
          case "+" -> val + operand;
          case "-" -> val - operand;
          case "*" -> val * operand;
          default -> val;
        };
      }
      m.appendReplacement(sb, Integer.toString(result));
    }
    m.appendTail(sb);
    return sb.toString();
  }
}
