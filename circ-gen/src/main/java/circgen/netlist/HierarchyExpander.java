package circgen.netlist;

import circgen.HierarchyAdvisor;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Expands hierarchy macros inside a circuit's {@code components} array.
 * Two modes: {@code group_size: K} (single level, K-cell inner SUBCIRCUIT)
 * and {@code auto_hierarchy: true} (multi-level via
 * {@link HierarchyAdvisor#optimalHierarchy}).
 *
 * <p>Called by {@link ImportResolver} just before
 * {@code ComponentParser.parseCircuit}.
 *
 * <p>JSON shape ({@code group_size} mode):
 * <pre>
 * {"foreach": {"r":[0,12]},
 *  "group_size": 4,
 *  "group_name": "buf_quad",
 *  "exposed_ports": {"in":["x"], "out":["y"]},
 *  "template": {
 *    "id":"buf_{r}", "type":"SUBCIRCUIT", "of":"buf_unit",
 *    "ports": {"x":"a{r}", "y":"o{r}"}
 *  }}
 * </pre>
 *
 * <p>Constraints:
 * <ul>
 *   <li>One foreach variable</li>
 *   <li>{@code group_size} must divide the range</li>
 *   <li>Every template port must appear in {@code exposed_ports.in/out}</li>
 *   <li>1-bit ports only</li>
 *   <li>Template type should be SUBCIRCUIT (others need a ports map)</li>
 *   <li>Net expressions: literal, {@code {var}}, {@code {var+N}}, {@code {var-N}}, {@code {var*N}} (single op only)</li>
 * </ul>
 */
public final class HierarchyExpander {
  private static final Pattern VAR_REF =
      Pattern.compile("\\{([a-zA-Z_]\\w*)(?:\\s*([+\\-*])\\s*(-?\\d+))?\\}");

  private HierarchyExpander() {}

  /**
   * 회로 JSON 하나를 전처리. {@code group_size} foreach 또는 {@code auto_hierarchy:true}
   * foreach가 있으면 inner SUBCIRCUIT 정의(들)를 새로 만들고 outer는 explicit
   * SUBCIRCUIT instance들로 교체.
   *
   * <p>두 매크로 모드:
   * <ul>
   *   <li>{@code group_size: K} 명시 — 한 단(level) 분해. K가 N을 나눠야 함.</li>
   *   <li>{@code auto_hierarchy: true} — 다단 자동 분해.
   *       N의 소인수분해와 threshold(기본 15)로 leaf→top 그룹 크기 자동 결정,
   *       각 단마다 SUBCIRCUIT 생성. {@link HierarchyAdvisor#optimalHierarchy} 호출.</li>
   * </ul>
   *
   * @return 출력 회로 리스트. 매크로가 없으면 입력 그대로 단일 원소.
   *         있으면 [수정된 outer, inner_1, inner_2, ...] 순서.
   */
  public static List<JsonObject> preprocessCircuit(JsonObject circuitObj) {
    if (!circuitObj.has("components") || !circuitObj.get("components").isJsonArray()) {
      return List.of(circuitObj);
    }
    JsonArray comps = circuitObj.getAsJsonArray("components");

    boolean hasAny = false;
    for (JsonElement el : comps) {
      if (el.isJsonObject()) {
        JsonObject o = el.getAsJsonObject();
        if (o.has("group_size") || isAutoHierarchy(o)) {
          hasAny = true;
          break;
        }
      }
    }
    if (!hasAny) return List.of(circuitObj);

    // 매크로들을 모두 분해
    List<JsonObject> innerCircuits = new ArrayList<>();
    JsonArray newComps = new JsonArray();
    for (JsonElement el : comps) {
      JsonObject c = el.getAsJsonObject();
      if (c.has("foreach") && isAutoHierarchy(c)) {
        // 다단 자동 분해 (auto_hierarchy:true)
        MultiLevelResult mr = expandMultiLevel(c, circuitObj);
        innerCircuits.addAll(mr.innerCircuits);
        for (JsonObject inst : mr.outerInstances) newComps.add(inst);
      } else if (c.has("group_size") && c.has("foreach")) {
        // 단일단 명시 분해 (group_size:K)
        ExpansionResult er = expandOne(c, circuitObj);
        innerCircuits.add(er.innerCircuit);
        for (JsonObject inst : er.outerInstances) newComps.add(inst);
      } else {
        newComps.add(c);
      }
    }

    // outer circuit 새로 구성 (components만 교체, io 등은 그대로)
    JsonObject newOuter = shallowCopy(circuitObj);
    newOuter.add("components", newComps);

    List<JsonObject> result = new ArrayList<>();
    result.add(newOuter);
    result.addAll(innerCircuits);
    return result;
  }

  private static boolean isAutoHierarchy(JsonObject o) {
    return o.has("auto_hierarchy") && o.get("auto_hierarchy").getAsBoolean();
  }

  private record ExpansionResult(JsonObject innerCircuit, List<JsonObject> outerInstances) {}

  /** group_size foreach 하나를 inner SUBCIRCUIT 정의 + outer 인스턴스 리스트로 분해. */
  private static ExpansionResult expandOne(JsonObject macro, JsonObject circuitObj) {
    String circuitName = circuitObj.has("name") ? circuitObj.get("name").getAsString() : "<unknown>";
    String macroCtx = "circuit '" + circuitName + "' group_size foreach";

    // ─── 입력 파싱 ───
    JsonObject foreachVars = requireObject(macro, "foreach", macroCtx);
    if (foreachVars.size() != 1) {
      throw new IllegalArgumentException(macroCtx + ": single foreach variable required");
    }
    Map.Entry<String, JsonElement> ve = foreachVars.entrySet().iterator().next();
    String var = ve.getKey();
    JsonArray range = ve.getValue().getAsJsonArray();
    int rangeStart = range.get(0).getAsInt();
    int rangeEnd = range.get(1).getAsInt();
    int N = rangeEnd - rangeStart;

    int K = macro.get("group_size").getAsInt();
    if (K <= 0 || N % K != 0) {
      throw new IllegalArgumentException(
          macroCtx + ": group_size " + K + " must divide range " + N);
    }
    int M = N / K;

    String groupName = macro.get("group_name").getAsString();
    JsonObject exposedPorts = requireObject(macro, "exposed_ports", macroCtx);
    Set<String> inPorts = toStringSet(exposedPorts.getAsJsonArray("in"));
    Set<String> outPorts = toStringSet(exposedPorts.getAsJsonArray("out"));

    JsonObject template = requireObject(macro, "template", macroCtx);
    JsonObject templatePorts = requireObject(template, "ports", macroCtx + " template");

    // ─── port 분류: broadcast(=foreach 변수 의존 X) vs per-instance ───
    Map<String, Boolean> isPerInstance = new LinkedHashMap<>();
    Map<String, String> portNetExpr = new LinkedHashMap<>();
    for (Map.Entry<String, JsonElement> pe : templatePorts.entrySet()) {
      String portName = pe.getKey();
      String netExpr = pe.getValue().getAsString();
      if (!inPorts.contains(portName) && !outPorts.contains(portName)) {
        throw new IllegalArgumentException(macroCtx + ": port '" + portName
            + "' missing from exposed_ports.in/out (every template port must be classified)");
      }
      isPerInstance.put(portName, dependsOnVar(netExpr, var));
      portNetExpr.put(portName, netExpr);
    }

    // ─── inner SUBCIRCUIT 빌드 ───
    JsonObject innerCircuit = new JsonObject();
    innerCircuit.addProperty("name", groupName);
    innerCircuit.add("io", buildInnerIo(inPorts, outPorts, isPerInstance, K));
    innerCircuit.add("components", buildInnerComponents(template, isPerInstance, K));

    // ─── outer 인스턴스 M개 빌드 ───
    List<JsonObject> outerInstances = new ArrayList<>();
    for (int rg = 0; rg < M; rg++) {
      outerInstances.add(buildOuterInstance(groupName, rg, K, var, rangeStart,
          isPerInstance, portNetExpr));
    }

    return new ExpansionResult(innerCircuit, outerInstances);
  }

  // ═════════════════════════════════════════════════════════
  // 다단 자동 분해 (auto_hierarchy:true)
  // ═════════════════════════════════════════════════════════

  private record MultiLevelResult(List<JsonObject> innerCircuits,
                                   List<JsonObject> outerInstances) {}

  /**
   * {@code auto_hierarchy:true} 매크로 하나를 다단 SUBCIRCUIT 계층으로 분해.
   *
   * <p>알고리즘:
   * <ol>
   *   <li>foreach range로 N 결정 + threshold(기본 15) 추출</li>
   *   <li>{@link HierarchyAdvisor#optimalHierarchy}로 leaf→top 그룹 크기
   *       리스트 {@code [g_1, g_2, ..., g_L]} 산출 (누적곱 = N)</li>
   *   <li>L_1 (leaf): 사용자 template의 g_1개 인스턴스. {@link #buildInnerIo} +
   *       {@link #buildInnerComponents} 재사용</li>
   *   <li>L_i (i≥2): L_{i-1}의 g_i개 인스턴스. per-instance port가
   *       g_{i-1} 배 fan-out</li>
   *   <li>outer: L_L 인스턴스 1개. per-instance port가 N개로 펼쳐져
   *       외부 net으로 라우팅</li>
   * </ol>
   *
   * <p>broadcast port (foreach 변수 비의존)는 모든 단에서 단일 port 유지.
   * per-instance port (foreach 변수 의존)는 단마다 누적곱 만큼 port 수 증가.
   *
   * @return {@code MultiLevelResult(innerCircuits = [L_1, L_2, ..., L_L],
   *         outerInstances = [top 1개])}
   */
  private static MultiLevelResult expandMultiLevel(JsonObject macro, JsonObject circuitObj) {
    String circuitName = circuitObj.has("name") ? circuitObj.get("name").getAsString() : "<unknown>";
    String macroCtx = "circuit '" + circuitName + "' auto_hierarchy foreach";

    // ─── 입력 파싱 ───
    JsonObject foreachVars = requireObject(macro, "foreach", macroCtx);
    if (foreachVars.size() != 1) {
      throw new IllegalArgumentException(macroCtx + ": single foreach variable required");
    }
    Map.Entry<String, JsonElement> ve = foreachVars.entrySet().iterator().next();
    String var = ve.getKey();
    JsonArray range = ve.getValue().getAsJsonArray();
    int rangeStart = range.get(0).getAsInt();
    int rangeEnd = range.get(1).getAsInt();
    int N = rangeEnd - rangeStart;
    if (N <= 0) {
      throw new IllegalArgumentException(macroCtx + ": foreach range must be positive, got N=" + N);
    }

    int threshold = macro.has("threshold") ? macro.get("threshold").getAsInt() : 15;
    String groupNameBase = macro.has("group_name") ? macro.get("group_name").getAsString() : "level";

    JsonObject exposedPorts = requireObject(macro, "exposed_ports", macroCtx);
    Set<String> inPorts = toStringSet(exposedPorts.getAsJsonArray("in"));
    Set<String> outPorts = toStringSet(exposedPorts.getAsJsonArray("out"));

    JsonObject template = requireObject(macro, "template", macroCtx);
    JsonObject templatePorts = requireObject(template, "ports", macroCtx + " template");

    // ─── port 분류: broadcast(=foreach 변수 비의존) vs per-instance ───
    LinkedHashMap<String, Boolean> isPerInstance = new LinkedHashMap<>();
    LinkedHashMap<String, String> portNetExpr = new LinkedHashMap<>();
    for (Map.Entry<String, JsonElement> pe : templatePorts.entrySet()) {
      String portName = pe.getKey();
      String netExpr = pe.getValue().getAsString();
      if (!inPorts.contains(portName) && !outPorts.contains(portName)) {
        throw new IllegalArgumentException(macroCtx + ": port '" + portName
            + "' missing from exposed_ports.in/out");
      }
      isPerInstance.put(portName, dependsOnVar(netExpr, var));
      portNetExpr.put(portName, netExpr);
    }

    // ─── 알고리즘 호출 ───
    List<Integer> levels = HierarchyAdvisor.optimalHierarchy(N, threshold);
    long product = 1;
    for (int g : levels) product *= g;
    if (product != N) {
      throw new IllegalStateException(macroCtx + ": hierarchy product " + product
          + " != N=" + N + " (algorithm bug)");
    }
    if (levels.size() == 1 && levels.get(0) > threshold) {
      System.err.println("WARNING: " + macroCtx + ": N=" + N + " factorizes only above"
          + " threshold " + threshold + " — single flat group of " + N + " instances");
    }

    // ─── 단별 회로 빌드 ───
    List<JsonObject> innerCircuits = new ArrayList<>();

    // L_1 (leaf): 사용자 template로 빌드. 기존 buildInnerIo + buildInnerComponents 재사용.
    int g1 = levels.get(0);
    String l1Name = groupNameBase + "_1";
    JsonObject l1 = new JsonObject();
    l1.addProperty("name", l1Name);
    l1.add("io", buildInnerIo(inPorts, outPorts, isPerInstance, g1));
    l1.add("components", buildInnerComponents(template, isPerInstance, g1));
    innerCircuits.add(l1);

    // L_2 .. L_L: 이전 단을 g_i개 묶음. per-instance port count는 누적곱.
    int prevCount = g1;
    String prevName = l1Name;
    for (int i = 1; i < levels.size(); i++) {
      int gi = levels.get(i);
      String levelName = groupNameBase + "_" + (i + 1);
      JsonObject level = new JsonObject();
      level.addProperty("name", levelName);
      level.add("io", buildInnerIo(inPorts, outPorts, isPerInstance, gi * prevCount));
      level.add("components", buildIntermediateComponents(prevName, isPerInstance, gi, prevCount));
      innerCircuits.add(level);
      prevCount *= gi;
      prevName = levelName;
    }
    if (prevCount != N) {
      throw new IllegalStateException(macroCtx + ": prevCount " + prevCount + " != N=" + N
          + " after build (algorithm bug)");
    }

    // ─── outer 인스턴스: top 단 1개, N개 per-instance port를 외부 net으로 ───
    List<JsonObject> outerInstances = new ArrayList<>();
    outerInstances.add(buildTopOuterInstance(prevName, groupNameBase + "_top",
        var, rangeStart, N, isPerInstance, portNetExpr));

    return new MultiLevelResult(innerCircuits, outerInstances);
  }

  /**
   * 중간 단(L_i, i≥2)의 components: K개의 prev-level SUBCIRCUIT 인스턴스.
   * 각 인스턴스 sub는 prev_level의 port {@code p_0..p_(prevCount-1)}을
   * 자기 단의 port {@code p_(sub*prevCount + x)}로 라우트.
   */
  private static JsonArray buildIntermediateComponents(String prevLevelName,
                                                        Map<String, Boolean> isPerInstance,
                                                        int K, int prevCount) {
    JsonArray arr = new JsonArray();
    for (int sub = 0; sub < K; sub++) {
      JsonObject inst = new JsonObject();
      inst.addProperty("id", "inst_" + sub);
      inst.addProperty("type", "SUBCIRCUIT");
      inst.addProperty("of", prevLevelName);

      JsonObject ports = new JsonObject();
      for (Map.Entry<String, Boolean> ipe : isPerInstance.entrySet()) {
        String portName = ipe.getKey();
        if (ipe.getValue()) {
          for (int x = 0; x < prevCount; x++) {
            ports.addProperty(portName + "_" + x,
                portName + "_" + (sub * prevCount + x));
          }
        } else {
          ports.addProperty(portName, portName);
        }
      }
      inst.add("ports", ports);
      arr.add(inst);
    }
    return arr;
  }

  /**
   * Top 단(L_L)의 단일 outer 인스턴스. per-instance port {@code p_0..p_(N-1)}은
   * 사용자 template의 net 표현에 var=rangeStart+i를 substitute해 외부 net으로 연결.
   * broadcast port는 template의 net 표현 그대로.
   */
  private static JsonObject buildTopOuterInstance(String topLevelName, String instId,
                                                   String var, int rangeStart, int N,
                                                   Map<String, Boolean> isPerInstance,
                                                   Map<String, String> portNetExpr) {
    JsonObject inst = new JsonObject();
    inst.addProperty("id", instId);
    inst.addProperty("type", "SUBCIRCUIT");
    inst.addProperty("of", topLevelName);

    JsonObject ports = new JsonObject();
    for (Map.Entry<String, String> pne : portNetExpr.entrySet()) {
      String portName = pne.getKey();
      String netExpr = pne.getValue();
      if (isPerInstance.get(portName)) {
        for (int i = 0; i < N; i++) {
          ports.addProperty(portName + "_" + i,
              substituteVar(netExpr, var, rangeStart + i));
        }
      } else {
        ports.addProperty(portName, netExpr);
      }
    }
    inst.add("ports", ports);
    return inst;
  }

  // ───── inner 빌드 helpers ─────

  private static JsonObject buildInnerIo(Set<String> inPorts, Set<String> outPorts,
                                         Map<String, Boolean> isPerInstance, int K) {
    JsonObject io = new JsonObject();
    JsonArray inArr = new JsonArray();
    JsonArray outArr = new JsonArray();
    for (String p : inPorts) {
      if (isPerInstance.getOrDefault(p, false)) {
        for (int sub = 0; sub < K; sub++) inArr.add(p + "_" + sub);
      } else {
        inArr.add(p);
      }
    }
    for (String p : outPorts) {
      if (isPerInstance.getOrDefault(p, false)) {
        for (int sub = 0; sub < K; sub++) outArr.add(p + "_" + sub);
      } else {
        outArr.add(p);
      }
    }
    io.add("in", inArr);
    io.add("out", outArr);
    return io;
  }

  /** K개의 template 인스턴스. ports를 inner net 이름 (port_name 또는 port_name_sub)으로 라우팅. */
  private static JsonArray buildInnerComponents(JsonObject template,
                                                Map<String, Boolean> isPerInstance, int K) {
    JsonArray arr = new JsonArray();
    for (int sub = 0; sub < K; sub++) {
      JsonObject inst = new JsonObject();
      inst.addProperty("id", "inst_" + sub);
      inst.addProperty("type", template.get("type").getAsString());
      if (template.has("of")) {
        inst.addProperty("of", template.get("of").getAsString());
      }
      // Copy through other static fields if present (width, label, etc.)
      copyIfPresent(template, inst, "width");
      copyIfPresent(template, inst, "label");

      JsonObject instPorts = new JsonObject();
      for (Map.Entry<String, Boolean> ipe : isPerInstance.entrySet()) {
        String portName = ipe.getKey();
        instPorts.addProperty(portName,
            ipe.getValue() ? (portName + "_" + sub) : portName);
      }
      inst.add("ports", instPorts);
      arr.add(inst);
    }
    return arr;
  }

  /** outer 인스턴스 1개. rg번째 그룹의 ports map은 K개의 sub에 대해 외부 net 값 확정. */
  private static JsonObject buildOuterInstance(String groupName, int rg, int K, String var,
                                               int rangeStart,
                                               Map<String, Boolean> isPerInstance,
                                               Map<String, String> portNetExpr) {
    JsonObject inst = new JsonObject();
    inst.addProperty("id", groupName + "_grp_" + rg);
    inst.addProperty("type", "SUBCIRCUIT");
    inst.addProperty("of", groupName);

    JsonObject ports = new JsonObject();
    for (Map.Entry<String, String> pne : portNetExpr.entrySet()) {
      String portName = pne.getKey();
      String netExpr = pne.getValue();
      if (isPerInstance.get(portName)) {
        for (int sub = 0; sub < K; sub++) {
          int r = rangeStart + rg * K + sub;
          ports.addProperty(portName + "_" + sub, substituteVar(netExpr, var, r));
        }
      } else {
        ports.addProperty(portName, netExpr);
      }
    }
    inst.add("ports", ports);
    return inst;
  }

  // ───── 표현식 helpers ─────

  /** 표현식이 {var}, {var+N}, {var-N}, {var*N} 형태로 var를 참조하는지. */
  private static boolean dependsOnVar(String expr, String var) {
    if (expr.indexOf('{') < 0) return false;
    Matcher m = VAR_REF.matcher(expr);
    while (m.find()) {
      if (var.equals(m.group(1))) return true;
    }
    return false;
  }

  /**
   * {var}, {var+N}, {var-N}, {var*N}을 var=value로 치환. 다른 변수는 그대로 둠.
   * (MacroExpander.substituteString과 동일한 패턴 단일 변수 버전.)
   */
  private static String substituteVar(String expr, String var, int value) {
    if (expr.indexOf('{') < 0) return expr;
    Matcher m = VAR_REF.matcher(expr);
    StringBuffer sb = new StringBuffer();
    while (m.find()) {
      String name = m.group(1);
      if (!var.equals(name)) {
        m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
        continue;
      }
      int result = value;
      if (m.group(2) != null) {
        int operand = Integer.parseInt(m.group(3));
        result = switch (m.group(2)) {
          case "+" -> value + operand;
          case "-" -> value - operand;
          case "*" -> value * operand;
          default -> value;
        };
      }
      m.appendReplacement(sb, Integer.toString(result));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  // ───── JSON helpers ─────

  private static JsonObject requireObject(JsonObject parent, String key, String ctx) {
    if (!parent.has(key) || !parent.get(key).isJsonObject()) {
      throw new IllegalArgumentException(ctx + ": missing required '" + key + "' object");
    }
    return parent.getAsJsonObject(key);
  }

  private static Set<String> toStringSet(JsonArray arr) {
    Set<String> out = new LinkedHashSet<>();
    if (arr == null) return out;
    for (JsonElement el : arr) out.add(el.getAsString());
    return out;
  }

  private static void copyIfPresent(JsonObject src, JsonObject dst, String key) {
    if (src.has(key)) dst.add(key, src.get(key));
  }

  /** components만 다음에 덮어쓸 거라 shallow copy. */
  private static JsonObject shallowCopy(JsonObject src) {
    JsonObject out = new JsonObject();
    for (Map.Entry<String, JsonElement> e : src.entrySet()) {
      out.add(e.getKey(), e.getValue());
    }
    return out;
  }
}
