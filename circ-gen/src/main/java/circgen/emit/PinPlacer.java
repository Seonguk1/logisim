package circgen.emit;

import circgen.netlist.Netlist;
import com.cburch.logisim.circuit.CircuitMutation;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.comp.ComponentFactory;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.instance.StdAttr;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Pin과 Tunnel을 어디에 어떻게 놓을지" 담당하는 책임의 본거지.
 *
 * <p>두 가지 공개 작업:
 * <ul>
 *   <li>{@link #effectiveBounds} — Placer에 넘길 컴포넌트의 *effective bounds*
 *       계산. 본체 bounds + 각 면의 tunnel 패딩.</li>
 *   <li>{@link #wirePin} — 컴포넌트의 특정 pin에 정확히 같은 좌표로 labelled
 *       Tunnel을 배치. 스텁 와이어 없음.</li>
 * </ul>
 *
 * <p>내부 메커니즘:
 * <ul>
 *   <li>{@code collectTunnelLabels} — 컴포넌트 타입에 따라 각 port가 어느 face
 *       (north/south/east/west)에 위치하는지 분류 (dispatcher + 9 type helper)</li>
 *   <li>{@code maxTunnelExtent} — 한 면에 놓일 tunnel들의 최대 body extent 계산</li>
 *   <li>{@code inferPortFacing} — instance의 bounds로부터 pin이 어느 edge에
 *       가까운지 closest-edge로 추론</li>
 * </ul>
 */
public final class PinPlacer {
  private PinPlacer() {}

  /**
   * 컴포넌트 1개의 *effective bounds* 계산.
   *
   * <p>본체 bounds + 각 면에 매달릴 tunnel들의 body extent (가장 긴 label 기준).
   * Placer가 이 bounds로 spacing을 결정하므로, tunnel이 옆 컴포넌트와 겹치지 않게
   * 미리 패딩 예약 효과.
   */
  public static Bounds effectiveBounds(String id,
                                       Map<String, AttributeSet> attrsBy,
                                       Map<String, ComponentFactory> factoryBy,
                                       Map<String, Netlist.Component> byId,
                                       Map<String, Netlist.Circuit> netlistCircuits,
                                       FactoryRegistry registry) {
    Bounds raw = factoryBy.get(id).getOffsetBounds(attrsBy.get(id));
    TunnelLabels labels = new TunnelLabels();
    collectTunnelLabels(id, byId, netlistCircuits, labels);

    int padWest  = labels.west.isEmpty()  ? 0 : maxTunnelExtent(labels.west,  Direction.WEST,  registry);
    int padEast  = labels.east.isEmpty()  ? 0 : maxTunnelExtent(labels.east,  Direction.EAST,  registry);
    int padNorth = labels.north.isEmpty() ? 0 : maxTunnelExtent(labels.north, Direction.NORTH, registry);
    int padSouth = labels.south.isEmpty() ? 0 : maxTunnelExtent(labels.south, Direction.SOUTH, registry);

    return Bounds.create(raw.getX() - padWest,
                         raw.getY() - padNorth,
                         raw.getWidth()  + padWest  + padEast,
                         raw.getHeight() + padNorth + padSouth);
  }

  /**
   * 컴포넌트의 특정 pin 좌표에 labelled Tunnel을 직접 배치 (스텁 와이어 없음).
   *
   * <p>Logisim에서 Pin endpoint와 Tunnel connection point가 같은 좌표에 있으면
   * 전기적으로 연결된 것으로 간주. 따라서 스텁 와이어 생략 가능 → 두 스텁이 같은
   * 축에 떨어져 fuse하는 클래스의 버그 자체가 사라짐.
   *
   * <p>Tunnel facing은 컴포넌트 본체 쪽으로 향함 (그래서 body는 바깥으로 펼쳐짐,
   * {@link #effectiveBounds}가 예약한 패딩 영역 안에 들어감).
   */
  public static void wirePin(CircuitMutation mut, Component instance, int endIdx,
                             String netLabel, FactoryRegistry r) {
    Location pinLoc = instance.getEnd(endIdx).getLocation();
    BitWidth width  = instance.getEnd(endIdx).getWidth();
    Direction portFacing = inferPortFacing(instance, pinLoc);
    Direction tunnelFacing =
        (portFacing == Direction.EAST)  ? Direction.WEST  :
        (portFacing == Direction.WEST)  ? Direction.EAST  :
        (portFacing == Direction.SOUTH) ? Direction.NORTH : Direction.SOUTH;
    AttributeSet attrs = r.tunnel().createAttributeSet();
    attrs.setValue(StdAttr.LABEL, netLabel);
    attrs.setValue(StdAttr.FACING, tunnelFacing);
    if (width != null && width.getWidth() > 1 && hasAttribute(attrs, StdAttr.WIDTH)) {
      attrs.setValue(StdAttr.WIDTH, width);
    }
    Component tunnel = r.tunnel().createComponent(pinLoc, attrs);
    mut.add(tunnel);
  }

  // ───── 내부: tunnel 방향 분류 + bounds 계산 ─────

  /** 한 컴포넌트의 모든 port에 대해 tunnel이 매달릴 face를 분류해 {@code out}에 담음. */
  private static void collectTunnelLabels(String id,
                                          Map<String, Netlist.Component> byId,
                                          Map<String, Netlist.Circuit> netlistCircuits,
                                          TunnelLabels out) {
    // I/O Pin (synthetic ID)
    if (id.startsWith("__in_")) {
      out.add(Direction.EAST, id.substring("__in_".length()));
      return;
    }
    if (id.startsWith("__out_")) {
      out.add(Direction.WEST, id.substring("__out_".length()));
      return;
    }
    Netlist.Component nc = byId.get(id);
    if (nc == null) return;

    // 타입별 dispatch
    switch (nc.type()) {
      case "Splitter"    -> tunnelDirsForSplitter(nc, out);
      case "Decoder"     -> tunnelDirsForDecoder(nc, out);
      case "Multiplexer" -> tunnelDirsForMultiplexer(nc, out);
      case "DotMatrix"   -> tunnelDirsForDotMatrix(nc, out);
      case "ROM", "RAM"  -> tunnelDirsForMemory(nc, out);
      case "SUBCIRCUIT"  -> tunnelDirsForSubcircuit(nc, netlistCircuits, out);
      default -> {
        if (PortSpec.isKnown(nc.type())) {
          tunnelDirsByPortSpec(nc, out);
        } else {
          // Plain gate fall-through: in[] west, out east.
          tunnelDirsForGate(nc, out);
        }
      }
    }
  }

  private static void tunnelDirsForSplitter(Netlist.Component nc, TunnelLabels out) {
    if (nc.ports() == null) return;
    // Default east-facing left-appearance: Combined east, numerics stack north.
    for (Map.Entry<String, String> e : nc.ports().entrySet()) {
      out.add("Combined".equals(e.getKey()) ? Direction.EAST : Direction.NORTH,
              e.getValue());
    }
  }

  private static void tunnelDirsForDecoder(Netlist.Component nc, TunnelLabels out) {
    if (nc.ports() == null) return;
    // Sel sits near south edge; outputs fan east.
    for (Map.Entry<String, String> e : nc.ports().entrySet()) {
      out.add("Sel".equals(e.getKey()) ? Direction.SOUTH : Direction.EAST,
              e.getValue());
    }
  }

  private static void tunnelDirsForMultiplexer(Netlist.Component nc, TunnelLabels out) {
    if (nc.ports() == null) return;
    // Data inputs west, Sel south, Out east.
    for (Map.Entry<String, String> e : nc.ports().entrySet()) {
      Direction d = "Out".equals(e.getKey()) ? Direction.EAST
                  : "Sel".equals(e.getKey()) ? Direction.SOUTH
                  : Direction.WEST;
      out.add(d, e.getValue());
    }
  }

  private static void tunnelDirsForDotMatrix(Netlist.Component nc, TunnelLabels out) {
    if (nc.ports() == null) return;
    // column mode: ports on the bottom edge → south. Otherwise west edge.
    Direction d = "column".equals(nc.inputTypeOrDefault()) ? Direction.SOUTH : Direction.WEST;
    for (Map.Entry<String, String> e : nc.ports().entrySet()) {
      out.add(d, e.getValue());
    }
  }

  private static void tunnelDirsForMemory(Netlist.Component nc, TunnelLabels out) {
    if (nc.ports() == null) return;
    // Logisim default appearance: A on west, Dout/D on east,
    // Din on west (RAM separate-bus), W/Clk/Sel/Clr clustered on south.
    for (Map.Entry<String, String> e : nc.ports().entrySet()) {
      Direction d = switch (e.getKey()) {
        case "A", "Din" -> Direction.WEST;
        case "D", "Dout" -> Direction.EAST;
        default -> Direction.SOUTH;  // W, Clk, Sel, Clr
      };
      out.add(d, e.getValue());
    }
  }

  private static void tunnelDirsByPortSpec(Netlist.Component nc, TunnelLabels out) {
    if (nc.ports() == null) return;
    PortSpec spec = PortSpec.get(nc.type());
    for (Map.Entry<String, String> e : nc.ports().entrySet()) {
      out.add(spec.directionOf(e.getKey()), e.getValue());
    }
  }

  private static void tunnelDirsForSubcircuit(Netlist.Component nc,
                                              Map<String, Netlist.Circuit> netlistCircuits,
                                              TunnelLabels out) {
    Netlist.Circuit target = netlistCircuits.get(nc.of());
    if (target == null || target.io() == null || nc.ports() == null) return;
    Set<String> inLabels  = Set.copyOf(target.io().in());
    Set<String> outLabels = Set.copyOf(target.io().out());
    for (Map.Entry<String, String> e : nc.ports().entrySet()) {
      if (inLabels.contains(e.getKey()))       out.add(Direction.WEST, e.getValue());
      else if (outLabels.contains(e.getKey())) out.add(Direction.EAST, e.getValue());
    }
  }

  private static void tunnelDirsForGate(Netlist.Component nc, TunnelLabels out) {
    if (nc.in() != null) for (String n : nc.in()) out.add(Direction.WEST, n);
    if (nc.out() != null) out.add(Direction.EAST, nc.out());
  }

  /**
   * 한 면에 매달릴 tunnel들의 최대 body extent.
   *
   * <p>주어진 {@code paddingDir} 면에 놓일 tunnel은 그 반대 방향을 향함 (스텁이
   * body 쪽). Tunnel body는 그러면 {@code paddingDir} 쪽으로 펼쳐짐. → "바깥에서
   * 본 label 길이" = horizontal padding이면 bounds.width, vertical이면 bounds.height.
   */
  private static int maxTunnelExtent(List<String> labels, Direction paddingDir,
                                     FactoryRegistry registry) {
    boolean horizontal = paddingDir == Direction.EAST || paddingDir == Direction.WEST;
    Direction tunnelFacing = paddingDir == Direction.EAST  ? Direction.WEST
                           : paddingDir == Direction.WEST  ? Direction.EAST
                           : paddingDir == Direction.NORTH ? Direction.SOUTH
                                                           : Direction.NORTH;
    int max = 0;
    for (String label : labels) {
      AttributeSet attrs = registry.tunnel().createAttributeSet();
      attrs.setValue(StdAttr.LABEL, label);
      attrs.setValue(StdAttr.FACING, tunnelFacing);
      Bounds b = registry.tunnel().getOffsetBounds(attrs);
      int extent = horizontal ? b.getWidth() : b.getHeight();
      if (extent > max) max = extent;
    }
    return max;
  }

  /**
   * pin 좌표가 body의 어느 edge에 가장 가까운지로 outward facing 추론.
   *
   * <p>Closest-edge (not strict on-edge): 일부 port는 edge에서 약간 안쪽
   * (예: Decoder Sel은 south edge에서 10px 안). 그래도 가장 가까운 edge로 분류.
   *
   * <p>Tie 순서: WEST &gt; EAST &gt; NORTH &gt; SOUTH.
   */
  private static Direction inferPortFacing(Component instance, Location pinLoc) {
    Bounds b = instance.getBounds();
    int dW = pinLoc.getX() - b.getX();
    int dE = (b.getX() + b.getWidth())  - pinLoc.getX();
    int dN = pinLoc.getY() - b.getY();
    int dS = (b.getY() + b.getHeight()) - pinLoc.getY();
    int min = Math.min(Math.min(dW, dE), Math.min(dN, dS));
    if (dW == min) return Direction.WEST;
    if (dE == min) return Direction.EAST;
    if (dN == min) return Direction.NORTH;
    return Direction.SOUTH;
  }

  private static boolean hasAttribute(AttributeSet attrs,
                                      com.cburch.logisim.data.Attribute<?> a) {
    return attrs.getAttributes().contains(a);
  }

  /** 한 컴포넌트의 tunnel label들을 면 (W/E/N/S) 별로 버킷팅. */
  private static final class TunnelLabels {
    final List<String> west  = new ArrayList<>();
    final List<String> east  = new ArrayList<>();
    final List<String> north = new ArrayList<>();
    final List<String> south = new ArrayList<>();

    void add(Direction dir, String label) {
      if (label == null || label.isBlank()) return;
      if (dir == Direction.WEST)  west.add(label);
      else if (dir == Direction.EAST)  east.add(label);
      else if (dir == Direction.NORTH) north.add(label);
      else if (dir == Direction.SOUTH) south.add(label);
    }
  }
}
