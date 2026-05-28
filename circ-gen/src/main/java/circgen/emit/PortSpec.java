package circgen.emit;

import com.cburch.logisim.data.Direction;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 정적 포트를 가진 Logisim 부품의 "port 이름 → 인덱스" 매핑
 * (예: flip-flop의 D/Clk/Q, MUX의 Sel/In/Out).
 *
 * <p>인덱스는 Logisim factory의 {@code computePorts}/{@code updatePorts}에서 정의된
 * {@code Component.getEnd(i)} 순서와 일치해야 함. 새 부품 추가 전
 * {@code vendor/logisim-evolution/} 의 upstream source를 먼저 읽어 확인.
 *
 * <p>각 port는 facing {@link Direction}도 가짐 — 부품 body의 어느 면에서 튀어나오는지.
 * 기본값은 output={@link Direction#EAST}, input={@link Direction#WEST}. 일부 부품은
 * north/south 방향 port가 있음 (예: Adder의 Cin은 북쪽, Cout은 남쪽). {@link PinPlacer}가
 * 4방향 모두에 layout padding을 예약할 때 사용.
 *
 * <p>동적 포트 부품(ROM/RAM/Splitter/Decoder/Multiplexer/DotMatrix)은 여기 등록하지
 * 않고 {@link Wirer}에서 dedicated wire 함수로 처리.
 */
public final class PortSpec {
  private final Map<String, Integer> indices;
  private final Set<String> outputs;
  private final Map<String, Direction> directions;

  public PortSpec(Map<String, Integer> indices, Set<String> outputs) {
    this(indices, outputs, null);
  }

  public PortSpec(Map<String, Integer> indices, Set<String> outputs,
                  Map<String, Direction> directions) {
    this.indices = Map.copyOf(indices);
    this.outputs = Set.copyOf(outputs);
    if (directions == null) {
      Map<String, Direction> defaults = new HashMap<>();
      for (String name : indices.keySet()) {
        defaults.put(name, outputs.contains(name) ? Direction.EAST : Direction.WEST);
      }
      this.directions = Map.copyOf(defaults);
    } else {
      this.directions = Map.copyOf(directions);
    }
  }

  public boolean hasPort(String portName)     { return indices.containsKey(portName); }
  public Integer indexOf(String portName)     { return indices.get(portName); }
  public boolean isOutput(String portName)    { return outputs.contains(portName); }
  public Set<String> portNames()              { return indices.keySet(); }
  public Direction directionOf(String portName) {
    Direction d = directions.get(portName);
    return d != null ? d : (outputs.contains(portName) ? Direction.EAST : Direction.WEST);
  }

  private static final Map<String, PortSpec> REGISTRY = new HashMap<>();

  static {
    REGISTRY.put("DFF", new PortSpec(
        Map.of("D", 0, "Clk", 1, "Q", 2, "Qn", 3, "Reset", 4, "Preset", 5),
        Set.of("Q", "Qn")));

    REGISTRY.put("Register", new PortSpec(
        Map.of("Q", 0, "D", 1, "Clk", 2, "Reset", 3, "En", 4),
        Set.of("Q")));

    REGISTRY.put("Clock", new PortSpec(
        Map.of("Out", 0),
        Set.of("Out")));

    REGISTRY.put("Constant", new PortSpec(
        Map.of("Out", 0),
        Set.of("Out")));

    REGISTRY.put("LED", new PortSpec(
        Map.of("In", 0),
        Set.of()));

    // HexDigit: 4-bit value on Hex (auto-decoded as 0..F), DecPoint optional.
    // ATTR_DP defaults to TRUE, so the DP port exists at index 1.
    REGISTRY.put("HexDigit", new PortSpec(
        Map.of("Hex", 0, "DecPoint", 1),
        Set.of()));

    REGISTRY.put("Button", new PortSpec(
        Map.of("Out", 0),
        Set.of("Out")));

    REGISTRY.put("Counter", new PortSpec(
        Map.of("Q", 0, "D", 1, "Clk", 2, "Reset", 3,
               "Load", 4, "UpDown", 5, "En", 6, "Carry", 7),
        Set.of("Q", "Carry")));

    REGISTRY.put("Comparator", new PortSpec(
        Map.of("A", 0, "B", 1, "GT", 2, "EQ", 3, "LT", 4),
        Set.of("GT", "EQ", "LT")));

    // Shifter: In on west (data), Sh on west below (shift amount, log2(width)-bit),
    // Out on east (data). Default shift mode = logical-left ("ll"); use
    // attrs.shift = "lr"/"ar"/"rl"/"rr" to change.
    REGISTRY.put("Shifter", new PortSpec(
        Map.of("In", 0, "Sh", 1, "Out", 2),
        Set.of("Out")));

    // Multiplier: A/B on west (data width), Out on east (low W bits), Cin on north
    // (W-bit, NOT 1-bit — added to product), Cout on south (high W bits = overflow).
    // Default mode = unsigned (Comparator.MODE_ATTR=UNSIGNED). attrs.mode="signed"로 변경 가능.
    REGISTRY.put("Multiplier", new PortSpec(
        Map.of("A", 0, "B", 1, "Out", 2, "Cin", 3, "Cout", 4),
        Set.of("Out", "Cout"),
        Map.of("A",    Direction.WEST,
               "B",    Direction.WEST,
               "Out",  Direction.EAST,
               "Cin",  Direction.NORTH,
               "Cout", Direction.SOUTH)));

    // Adder: A/B on west edge, S on east, but Cin/Cout poke out N/S of the body.
    REGISTRY.put("Adder", new PortSpec(
        Map.of("A", 0, "B", 1, "S", 2, "Cin", 3, "Cout", 4),
        Set.of("S", "Cout"),
        Map.of("A",    Direction.WEST,
               "B",    Direction.WEST,
               "S",    Direction.EAST,
               "Cin",  Direction.NORTH,
               "Cout", Direction.SOUTH)));

    // ShiftRegister: serial-only (parallel=false 강제, AttrsBuilder가 셋팅).
    // 5포트 정적 매핑 — IN(데이터 in, width=W), SH(shift en, 1-bit), CK(clk, 1-bit),
    // CLR(clear, 1-bit), OUT(데이터 out, width=W). Logisim 상수 IN=0, SH=1, CK=2,
    // CLR=3, OUT=4 그대로 사용 (ShiftRegister.java). 길이는 attrs.length="N" (1..64).
    REGISTRY.put("ShiftRegister", new PortSpec(
        Map.of("IN", 0, "SH", 1, "CK", 2, "CLR", 3, "OUT", 4),
        Set.of("OUT")));

    // Video (RGB framebuffer display): all 6 ports are inputs along the body's
    // bottom edge (south). Pin widths are attribute-driven (X/Y = ceil(log2 of
    // resolution), DATA = color bpp) — set in AttrsBuilder, not here.
    REGISTRY.put("Video", new PortSpec(
        Map.of("RST", 0, "CLK", 1, "WE", 2, "X", 3, "Y", 4, "DATA", 5),
        Set.of(),
        Map.of("RST", Direction.SOUTH, "CLK", Direction.SOUTH, "WE", Direction.SOUTH,
               "X",   Direction.SOUTH, "Y",   Direction.SOUTH, "DATA", Direction.SOUTH)));
  }

  public static PortSpec get(String type)     { return REGISTRY.get(type); }
  public static boolean isKnown(String type)  { return REGISTRY.containsKey(type); }
}
