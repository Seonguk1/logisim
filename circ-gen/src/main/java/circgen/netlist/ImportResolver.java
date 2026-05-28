package circgen.netlist;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Resolves {@code "imports": [...]} declarations recursively, gathering all
 * circuits from the entry file and its transitive imports. Detects cyclic
 * imports via a visited-path set and forbids duplicate circuit names across
 * files.
 *
 * <p>The entry file's {@code main} and {@code name} fields are NOT consumed
 * here; they belong to the entry file alone (see {@link NetlistParser}).
 *
 * <p>Walk order: depth-first, imports of a file processed before its own
 * circuits. The resulting list reflects insertion order.
 */
public final class ImportResolver {
  private ImportResolver() {}

  /**
   * Collect circuits from the entry file (with its already-read root) plus all
   * transitive imports.
   */
  public static List<Netlist.Circuit> collectAll(Path entry, JsonObject root) throws IOException {
    Map<String, Netlist.Circuit> byName = new LinkedHashMap<>();
    Set<Path> visited = new HashSet<>();
    collectFromFile(entry, root, visited, byName);
    return new ArrayList<>(byName.values());
  }

  /** Process one file: imports first (depth-first), then its own circuits. */
  private static void collectFromFile(Path filePath, JsonObject root,
                                      Set<Path> visited,
                                      Map<String, Netlist.Circuit> out) throws IOException {
    Path canonical = filePath.toAbsolutePath().normalize();
    if (!visited.add(canonical)) return;
    resolveImports(filePath, root, visited, out);
    addCircuitsFromRoot(filePath, root, out);
  }

  private static void resolveImports(Path filePath, JsonObject root,
                                     Set<Path> visited,
                                     Map<String, Netlist.Circuit> out) throws IOException {
    if (!root.has("imports") || !root.get("imports").isJsonArray()) return;
    Path baseDir = filePath.getParent() != null ? filePath.getParent() : Path.of(".");
    for (JsonElement el : root.getAsJsonArray("imports")) {
      Path importPath = baseDir.resolve(el.getAsString()).normalize();
      JsonObject importedRoot = JsonUtil.readJson(importPath);
      collectFromFile(importPath, importedRoot, visited, out);
    }
  }

  private static void addCircuitsFromRoot(Path filePath, JsonObject root,
                                          Map<String, Netlist.Circuit> out) {
    if (!root.has("circuits") || !root.get("circuits").isJsonArray()) return;
    for (JsonElement el : root.getAsJsonArray("circuits")) {
      // Phase 2 C: group_size foreach가 있으면 inner SUBCIRCUIT 정의 + outer를
      // explicit 인스턴스로 분해한 회로 리스트로 펼쳐짐. 없으면 입력 그대로 단일 원소.
      for (JsonObject expanded : HierarchyExpander.preprocessCircuit(el.getAsJsonObject())) {
        Netlist.Circuit c = ComponentParser.parseCircuit(expanded);
        if (out.put(c.name(), c) != null) {
          throw new IllegalArgumentException(
              "Duplicate circuit name '" + c.name() + "' (last seen in " + filePath + ")");
        }
      }
    }
  }
}
