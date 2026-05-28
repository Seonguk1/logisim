package circgen.layout;

import circgen.emit.PortSpec;
import circgen.netlist.Netlist;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Location;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Bounds 인식 토폴로지 컬럼 배치.
 *
 * <p>컴포넌트는 두 가지 모드 중 하나로 좌표를 받음:
 * <ul>
 *   <li><b>layout hint 모드</b>: JSON에서 {@code "layout":{"x":1,"y":3}} 명시한 노드 →
 *       그리드 셀(x, y)에 직접 배치. 동적 spacing(모든 layouted 노드의 최대 bounds 기반).</li>
 *   <li><b>토포 컬럼 모드</b>: hint 없는 노드 → 위상 깊이로 컬럼 결정,
 *       컬럼 내에서 수직 스택. PIN_IN=depth 0, PIN_OUT=마지막.</li>
 * </ul>
 *
 * <p>컬럼 폭과 행 높이는 호출자가 넘긴 {@code bounds} 함수로 노드별 실제 Logisim
 * bounding box를 조회해서 동적 계산. 타입별 spacing 상수는 없음.
 *
 * <p>출력 맵의 synthetic node id:
 * <ul>
 *   <li>실제 컴포넌트: {@code component.id()}</li>
 *   <li>자동 생성 input pin: {@code "__in_" + label}</li>
 *   <li>자동 생성 output pin: {@code "__out_" + label}</li>
 * </ul>
 *
 * <p>"전체 배치 흐름이 뭐지?" 궁금하면 {@link #place} 본문 3단계만 읽으면 끝.
 */
public final class Placer {

  /** Where the first column's loc.x lands (after accounting for its leftmost extent). */
  public static final int X_ORIGIN = 100;
  /** Where the first row's top edge sits. */
  public static final int Y_ORIGIN = 100;
  /**
   * Extra visual buffer between adjacent columns' effective bounds. Effective
   * bounds already include tunnel-stub reach, so this is just breathing room.
   */
  public static final int COL_GAP  = 20;
  /** Vertical gap between rows within a column. */
  public static final int ROW_GAP  = 20;
  /** Logisim grid is 10px; snap to it so wires & ports align. */
  public static final int GRID     = 10;
  /**
   * Grid-cell spacing used when a component carries an explicit
   * {@code layout: {x, y}} hint. Sized for SUBCIRCUITs with ~13 ports
   * (Conway cell). Adjust if you start placing larger boxes via layout hint.
   */
  public static final int LAYOUT_SPACING_X = 200;
  public static final int LAYOUT_SPACING_Y = 160;
  /**
   * 같은 (type, of) 그룹 멤버 수가 이 값 이상이면 명시적 {@code "auto_layout":"2d"}가
   * 없어도 자동으로 2D 격자로 배치(GUI 부하 방지). 미만이면 토폴로지 컬럼 배치 유지
   * (작은 회로의 데이터 흐름 가독성 유지).
   */
  public static final int AUTO_2D_THRESHOLD = 16;

  public record Placement(Map<String, Location> locations) {}

  /** 회로의 모든 노드 좌표를 계산. 3단계로 구성. */
  public static Placement place(Netlist.Circuit circuit,
                                Map<String, Netlist.Circuit> allCircuits,
                                Function<String, Bounds> bounds) {
    // 1) 노드 수집 + auto-layout 좌표 합성 + 분류
    Map<String, Netlist.Component> componentById = indexById(circuit);
    List<Node> allNodes = collectNodes(circuit, allCircuits);
    Map<String, int[]> autoCoords = synthesizeAutoLayout(circuit);
    Partition parts = partitionByHint(allNodes, componentById, autoCoords);

    Map<String, Location> locations = new HashMap<>();

    // 2) layout hint 또는 auto_layout 좌표 있는 노드 → 그리드 배치 (동적 spacing)
    int layoutRightEdge = placeWithHints(parts.layouted, componentById, autoCoords, bounds, locations);

    // 3) 좌표 없는 노드 → 토포 컬럼 배치 (layouted 영역 오른쪽부터)
    int topoStartX = parts.layouted.isEmpty() ? X_ORIGIN : layoutRightEdge + COL_GAP * 2;
    placeTopologically(parts.nonLayouted, topoStartX, bounds, locations);

    return new Placement(locations);
  }

  // ───── place 3단계 helpers ─────

  private static Map<String, Netlist.Component> indexById(Netlist.Circuit circuit) {
    Map<String, Netlist.Component> byId = new HashMap<>();
    for (Netlist.Component c : circuit.components()) byId.put(c.id(), c);
    return byId;
  }

  /**
   * 업그레이드 A — (type, of) 그룹에 (gx, gy) 좌표를 자동 합성.
   *
   * <p>대상 선정 (둘 중 하나라도 만족):
   * <ul>
   *   <li>컴포넌트에 명시적 {@code "auto_layout":"2d"} (작은 그룹도 강제 격자화)</li>
   *   <li>그 (type, of) 그룹 멤버 수가 {@link #AUTO_2D_THRESHOLD} 이상 (디폴트 자동 발동
   *       — 큰 foreach 산물의 GUI 부하 자동 방지)</li>
   * </ul>
   *
   * <p>각 그룹은 K=⌈√N⌉ 격자에 배치 ({@code i % K, i / K}). 여러 그룹은 X 방향으로
   * 나란히 (그룹 간 1셀 갭). 그룹 안 순서는 회로 정의 순서.
   *
   * @return node id → [gx, gy] (auto-layout 대상만). 명시적 {@code layout} hint
   *         (x, y 좌표)가 있는 노드는 hint 우선이므로 여기서 제외.
   */
  private static Map<String, int[]> synthesizeAutoLayout(Netlist.Circuit circuit) {
    // 1. (type, of) 그룹 크기 카운트 (layout hint 보유 컴포넌트는 제외)
    Map<String, Integer> sizeByKey = countGroupSizes(circuit);

    // 2. 격자화 대상 컴포넌트 수집 — explicit-2d OR 임계값 이상
    java.util.LinkedHashMap<String, List<Netlist.Component>> groups = collectGriddedGroups(circuit, sizeByKey);

    // 3. 그룹마다 K×K 격자 좌표 부여, 그룹 간 X 오프셋 누적
    return assignGridCoords(groups);
  }

  private static Map<String, Integer> countGroupSizes(Netlist.Circuit circuit) {
    Map<String, Integer> sizeByKey = new HashMap<>();
    for (Netlist.Component c : circuit.components()) {
      if (hasExplicitLayout(c)) continue;
      sizeByKey.merge(groupKey(c), 1, Integer::sum);
    }
    return sizeByKey;
  }

  private static java.util.LinkedHashMap<String, List<Netlist.Component>> collectGriddedGroups(
      Netlist.Circuit circuit, Map<String, Integer> sizeByKey) {
    java.util.LinkedHashMap<String, List<Netlist.Component>> groups = new java.util.LinkedHashMap<>();
    for (Netlist.Component c : circuit.components()) {
      if (hasExplicitLayout(c)) continue;
      String key = groupKey(c);
      boolean explicit2d = "2d".equals(c.autoLayout());
      boolean autoBySize = sizeByKey.getOrDefault(key, 0) >= AUTO_2D_THRESHOLD;
      if (!explicit2d && !autoBySize) continue;
      groups.computeIfAbsent(key, k -> new ArrayList<>()).add(c);
    }
    return groups;
  }

  private static Map<String, int[]> assignGridCoords(
      java.util.LinkedHashMap<String, List<Netlist.Component>> groups) {
    Map<String, int[]> result = new HashMap<>();
    int groupOffsetX = 0;
    for (List<Netlist.Component> group : groups.values()) {
      int n = group.size();
      int k = Math.max(1, (int) Math.ceil(Math.sqrt(n)));
      for (int i = 0; i < n; i++) {
        result.put(group.get(i).id(), new int[]{ groupOffsetX + (i % k), i / k });
      }
      groupOffsetX += k + 1;
    }
    return result;
  }

  private static String groupKey(Netlist.Component c) {
    return c.type() + "::" + (c.of() == null ? "" : c.of());
  }

  private static boolean hasExplicitLayout(Netlist.Component c) {
    return c.layout() != null && c.layout().containsKey("x") && c.layout().containsKey("y");
  }

  /** 결과: (layouted 노드 리스트, non-layouted 노드 리스트). */
  private record Partition(List<Node> layouted, List<Node> nonLayouted) {}

  /**
   * 1단계 보조: 각 노드에 명시적 layout hint(x,y) 또는 합성된 auto_layout 좌표가
   * 있는지 보고 분류.
   */
  private static Partition partitionByHint(List<Node> allNodes,
                                           Map<String, Netlist.Component> componentById,
                                           Map<String, int[]> autoCoords) {
    List<Node> layouted = new ArrayList<>();
    List<Node> nonLayouted = new ArrayList<>();
    for (Node n : allNodes) {
      Netlist.Component c = componentById.get(n.id);
      boolean hasExplicit = c != null && c.layout() != null
          && c.layout().containsKey("x") && c.layout().containsKey("y");
      boolean hasAuto = autoCoords.containsKey(n.id);
      if (hasExplicit || hasAuto) {
        layouted.add(n);
      } else {
        nonLayouted.add(n);
      }
    }
    return new Partition(layouted, nonLayouted);
  }

  /**
   * 2단계: layouted 노드들을 그리드 셀(x, y)에 배치. 좌표 출처는 명시적 {@code layout}
   * hint 우선, 없으면 합성된 auto_layout 좌표. spacing은 layouted 노드들의 최대
   * effective bounds로 동적 결정(작은 셀이 큰 셀을 침범 안 하게).
   *
   * @return 배치된 layouted 영역의 가장 오른쪽 X 좌표 (다음 토포 컬럼 시작 위치 계산용)
   */
  private static int placeWithHints(List<Node> layoutedNodes,
                                    Map<String, Netlist.Component> componentById,
                                    Map<String, int[]> autoCoords,
                                    Function<String, Bounds> bounds,
                                    Map<String, Location> locations) {
    if (layoutedNodes.isEmpty()) return X_ORIGIN;

    int cellSpanX = LAYOUT_SPACING_X;
    int cellSpanY = LAYOUT_SPACING_Y;
    for (Node n : layoutedNodes) {
      Bounds b = bounds.apply(n.id);
      cellSpanX = Math.max(cellSpanX, b.getWidth() + COL_GAP);
      cellSpanY = Math.max(cellSpanY, b.getHeight() + ROW_GAP);
    }
    int spacingX = snap(cellSpanX);
    int spacingY = snap(cellSpanY);

    int rightEdge = X_ORIGIN;
    for (Node n : layoutedNodes) {
      Netlist.Component c = componentById.get(n.id);
      int gx, gy;
      if (c != null && c.layout() != null
          && c.layout().containsKey("x") && c.layout().containsKey("y")) {
        gx = c.layout().get("x");
        gy = c.layout().get("y");
      } else {
        int[] auto = autoCoords.get(n.id);
        gx = auto[0];
        gy = auto[1];
      }
      Bounds b = bounds.apply(n.id);
      int locX = snap(X_ORIGIN + gx * spacingX - b.getX());
      int locY = snap(Y_ORIGIN + gy * spacingY - b.getY());
      locations.put(n.id, Location.create(locX, locY, false));
      rightEdge = Math.max(rightEdge, locX + b.getX() + b.getWidth());
    }
    return rightEdge;
  }

  /**
   * 3단계: non-layouted 노드를 위상 깊이별 컬럼에 배치. 컬럼 내에서는 수직 스택.
   *
   * <p>업그레이드 A(자동 2D layout) 적용 자리 — 노드 수가 많으면 1D 컬럼 대신
   * 2D 그리드 배치로 분기 예정.
   */
  private static void placeTopologically(List<Node> nonLayouted,
                                         int startX,
                                         Function<String, Bounds> bounds,
                                         Map<String, Location> locations) {
    // 3a) net → driver 노드 매핑
    Map<String, Node> byId = new HashMap<>();
    Map<String, String> netDriver = new HashMap<>();
    for (Node n : nonLayouted) {
      byId.put(n.id, n);
      for (String out : n.outputs) netDriver.put(out, n.id);
    }

    // 3b) 노드별 위상 깊이 계산 + 깊이별 bucket
    Map<String, Integer> depth = new HashMap<>();
    for (Node n : nonLayouted) {
      depthOf(n, byId, netDriver, depth, new HashMap<>());
    }
    Map<Integer, List<Node>> byDepth = new HashMap<>();
    for (Node n : nonLayouted) {
      byDepth.computeIfAbsent(depth.get(n.id), k -> new ArrayList<>()).add(n);
    }
    int maxCol = byDepth.keySet().stream().max(Integer::compareTo).orElse(-1);

    // 3c) 각 컬럼의 X 좌표 결정 (컬럼별 최대 bounds로 동적 폭 계산)
    int[] colLocX = new int[Math.max(maxCol + 1, 0)];
    int cursorRight = startX;
    for (int c = 0; c <= maxCol; c++) {
      List<Node> col = byDepth.getOrDefault(c, List.of());
      int maxLeft  = col.stream().mapToInt(n -> -bounds.apply(n.id).getX()).max().orElse(0);
      int maxRight = col.stream()
          .mapToInt(n -> bounds.apply(n.id).getX() + bounds.apply(n.id).getWidth())
          .max().orElse(0);
      colLocX[c]  = snap(cursorRight + maxLeft);
      cursorRight = colLocX[c] + maxRight + COL_GAP;
    }

    // 3d) 각 컬럼 내에서 노드를 수직 스택
    for (Map.Entry<Integer, List<Node>> entry : byDepth.entrySet()) {
      int c = entry.getKey();
      int cursorY = Y_ORIGIN;
      for (Node n : entry.getValue()) {
        Bounds b = bounds.apply(n.id);
        int locY = snap(cursorY - b.getY());
        locations.put(n.id, Location.create(colLocX[c], locY, false));
        cursorY = locY + b.getY() + b.getHeight() + ROW_GAP;
      }
    }
  }

  private static int snap(int v) {
    int r = v % GRID;
    return r == 0 ? v : v + (GRID - r);
  }

  private static int depthOf(Node n,
                             Map<String, Node> byId,
                             Map<String, String> netDriver,
                             Map<String, Integer> cache,
                             Map<String, Boolean> visiting) {
    Integer cached = cache.get(n.id);
    if (cached != null) return cached;
    if (Boolean.TRUE.equals(visiting.get(n.id))) {
      cache.put(n.id, 0);
      return 0;
    }
    visiting.put(n.id, true);

    int d = 0;
    for (String inNet : n.inputs) {
      String driverId = netDriver.get(inNet);
      if (driverId == null) continue;
      Node driver = byId.get(driverId);
      if (driver == null) continue;
      d = Math.max(d, depthOf(driver, byId, netDriver, cache, visiting) + 1);
    }
    visiting.remove(n.id);
    cache.put(n.id, d);
    return d;
  }

  private static List<Node> collectNodes(Netlist.Circuit circuit,
                                         Map<String, Netlist.Circuit> allCircuits) {
    List<Node> nodes = new ArrayList<>();
    if (circuit.io() != null) {
      for (String label : circuit.io().in()) {
        nodes.add(new Node("__in_" + label, "PIN_IN", List.of(), List.of(label)));
      }
    }
    for (Netlist.Component c : circuit.components()) {
      nodes.add(new Node(c.id(), c.type(),
          inputsOf(c, allCircuits), outputsOf(c, allCircuits)));
    }
    if (circuit.io() != null) {
      for (String label : circuit.io().out()) {
        nodes.add(new Node("__out_" + label, "PIN_OUT", List.of(label), List.of()));
      }
    }
    return nodes;
  }

  private static List<String> inputsOf(Netlist.Component c,
                                       Map<String, Netlist.Circuit> circuits) {
    return switch (c.type()) {
      case "PIN_IN" -> List.of();
      case "PIN_OUT" -> c.in() == null ? List.of() : c.in();
      case "SUBCIRCUIT" -> {
        Netlist.Circuit target = circuits.get(c.of());
        if (target == null || target.io() == null || c.ports() == null) yield List.of();
        List<String> result = new ArrayList<>();
        for (String inLabel : target.io().in()) {
          String net = c.ports().get(inLabel);
          if (net != null) result.add(net);
        }
        yield result;
      }
      case "Decoder"     -> portsByRole(c, Set.of("Sel"), true);
      case "Multiplexer" -> portsByRole(c, Set.of("Out"), false);
      // Splitter is bidirectional and DotMatrix is leaf-like; both contribute
      // no depth edges. They fall through to depth 0 alongside PIN_INs, which
      // is fine — they'll get their own row stacking.
      case "Splitter", "DotMatrix" -> List.of();
      default -> {
        if (PortSpec.isKnown(c.type())) {
          PortSpec spec = PortSpec.get(c.type());
          List<String> result = new ArrayList<>();
          if (c.ports() != null) {
            for (Map.Entry<String, String> e : c.ports().entrySet()) {
              if (!spec.isOutput(e.getKey())) result.add(e.getValue());
            }
          }
          yield result;
        }
        yield c.in() == null ? List.of() : c.in();
      }
    };
  }

  private static List<String> outputsOf(Netlist.Component c,
                                        Map<String, Netlist.Circuit> circuits) {
    return switch (c.type()) {
      case "PIN_OUT" -> List.of();
      case "SUBCIRCUIT" -> {
        Netlist.Circuit target = circuits.get(c.of());
        if (target == null || target.io() == null || c.ports() == null) yield List.of();
        List<String> result = new ArrayList<>();
        for (String outLabel : target.io().out()) {
          String net = c.ports().get(outLabel);
          if (net != null) result.add(net);
        }
        yield result;
      }
      case "Decoder"     -> portsByRole(c, Set.of("Sel"), false);
      case "Multiplexer" -> portsByRole(c, Set.of("Out"), true);
      case "Splitter", "DotMatrix" -> List.of();
      default -> {
        if (PortSpec.isKnown(c.type())) {
          PortSpec spec = PortSpec.get(c.type());
          List<String> result = new ArrayList<>();
          if (c.ports() != null) {
            for (Map.Entry<String, String> e : c.ports().entrySet()) {
              if (spec.isOutput(e.getKey())) result.add(e.getValue());
            }
          }
          yield result;
        }
        yield c.out() == null ? List.of() : List.of(c.out());
      }
    };
  }

  /** Pick nets whose port name is (or is not) in the given role set. */
  private static List<String> portsByRole(Netlist.Component c, Set<String> roleNames,
                                          boolean inRole) {
    if (c.ports() == null) return List.of();
    List<String> result = new ArrayList<>();
    for (Map.Entry<String, String> e : c.ports().entrySet()) {
      if (roleNames.contains(e.getKey()) == inRole) result.add(e.getValue());
    }
    return result;
  }

  private record Node(String id, String type, List<String> inputs, List<String> outputs) {}
}
