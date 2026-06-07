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

    // PLA: 임의 진리표. 정적 2포트 (In/Out)이지만 폭은 attrs.in_width/out_width (StdAttr.WIDTH
    // 없음, BitExtender 패턴). attrs.table 적용 시 in/out size 자동 도출 — dedicated AttrsBuilder
    // helper가 table 먼저 적용 후 width override 순서 강제.
    REGISTRY.put("PLA", new PortSpec(
        Map.of("In", 0, "Out", 1),
        Set.of("Out")));

    // Slider: GUI 입력 부품(io.extra). 단일 출력 포트 1개 — 사용자가 드래그한 값을 N비트로 출력.
    // 폭은 커스텀 WIDTH attr(StdAttr.WIDTH 아님) — AttrsBuilder가 attrs.width로 처리.
    REGISTRY.put("Slider", new PortSpec(
        Map.of("Out", 0),
        Set.of("Out")));

    // TFlipFlop: 1-input FF — DFF 패턴 동일하되 D 대신 T. T=0 유지, T=1 토글.
    REGISTRY.put("TFlipFlop", new PortSpec(
        Map.of("T", 0, "Clk", 1, "Q", 2, "Qn", 3, "Reset", 4, "Preset", 5),
        Set.of("Q", "Qn")));

    // JKFlipFlop: 2-input FF. JK 진리표 — 00:hold, 01:reset, 10:set, 11:toggle.
    // AbstractFlipFlop의 numInputs=2 패턴이라 Clk가 인덱스 2로 밀림 (DFF/TFF의 Clk=1과 다름).
    REGISTRY.put("JKFlipFlop", new PortSpec(
        Map.of("J", 0, "K", 1, "Clk", 2, "Q", 3, "Qn", 4, "Reset", 5, "Preset", 6),
        Set.of("Q", "Qn")));

    // SRFlipFlop: 2-input FF. SR 진리표 — 00:hold, 01:reset, 10:set, 11:invalid(구현 의존).
    REGISTRY.put("SRFlipFlop", new PortSpec(
        Map.of("S", 0, "R", 1, "Clk", 2, "Q", 3, "Qn", 4, "Reset", 5, "Preset", 6),
        Set.of("Q", "Qn")));

    // Random: LFSR PRNG. seed 고정 (attrs.seed) 시 결정론적 시퀀스. En(Logisim의 NXT)=1
    // 일 때만 Clk 상승엣지마다 step. Reset → seed 값으로 Q 복원. 4포트 정적.
    REGISTRY.put("Random", new PortSpec(
        Map.of("Q", 0, "Clk", 1, "En", 2, "Reset", 3),
        Set.of("Q")));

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

    // TTY: 터미널 출력. Data(7bit ASCII) on Clk 상승엣지에 WE!=0이면 한 글자 처리.
    // Clear=1이면 화면 클리어. 포트 인덱스 CLR=0, CK=1, WE=2, IN=3. 전부 입력.
    // Data는 고정 7bit(StdAttr.WIDTH 없음 → width 셋팅 자동 skip).
    REGISTRY.put("TTY", new PortSpec(
        Map.of("Clear", 0, "Clk", 1, "WE", 2, "Data", 3),
        Set.of()));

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

    // BitExtender: in_width → out_width 확장. type="zero"/"one"/"sign" 정적 2포트만
    // 지원 (Out=0, In=1). type="input" (3포트, extend bit를 외부 1-bit 핀이 결정)은
    // MVP 비범위. in_width/out_width/type 은 JSON {@code attrs} 로 명시:
    //   {"type":"BitExtender","attrs":{"in_width":"4","out_width":"8","type":"zero"}}
    // StdAttr.WIDTH가 없는 부품이라 buildByPortSpec의 width 셋팅 자동 skip,
    // applyExtraAttrs가 위 3개 attr을 처리. dedicated builder 불필요.
    REGISTRY.put("BitExtender", new PortSpec(
        Map.of("Out", 0, "In", 1),
        Set.of("Out")));

    // Divider: dividend = (Upper << W) | A, divisor = B → Out = floor(div), Rem = mod.
    // A/B/Out/Upper/Rem 모두 W비트. Upper는 N(북쪽) 입력, Rem은 S(남쪽) 출력 (SquareRoot
    // 패턴). 기본 unsigned (Comparator.MODE_ATTR). division-by-zero는 Logisim 구현 의존.
    REGISTRY.put("Divider", new PortSpec(
        Map.of("A", 0, "B", 1, "Out", 2, "Upper", 3, "Rem", 4),
        Set.of("Out", "Rem"),
        Map.of("A",     Direction.WEST,
               "B",     Direction.WEST,
               "Out",   Direction.EAST,
               "Upper", Direction.NORTH,
               "Rem",   Direction.SOUTH)));

    // BitSelector: 데이터 워드(W비트)에서 group 단위로 select 인덱스 위치 추출 → Out.
    // 포트: Out(0, group 비트), In(1, W비트), Sel(2, ceil(log2(W/group)) 비트 — Logisim 자동
    // 계산). group은 JSON {@code attrs.group="N"} 명시 (default 1 = 단일비트). buildByPortSpec
    // 의 StdAttr.WIDTH 셋팅이 그대로 통하고 (data width), group attr는 applyExtraAttrs 처리.
    REGISTRY.put("BitSelector", new PortSpec(
        Map.of("Out", 0, "In", 1, "Sel", 2),
        Set.of("Out")));

    // BitFinder: CLZ/CTZ — In(W비트) 워드에서 type 지정 비트('1' or '0', low or high) 첫 위치.
    // Present(0, 1비트) = 매치 존재 여부, Index(1, ceil(log2(W-1))비트) = 첫 매치 위치, In(2, W비트).
    // type attr: low1(기본)/high1/low0/high0. PriorityEncoder는 1-bit N-input, BitFinder는 word 1개.
    REGISTRY.put("BitFinder", new PortSpec(
        Map.of("Present", 0, "Index", 1, "In", 2),
        Set.of("Present", "Index")));

    // Negator: signed two's complement 부호 반전. In/Out 모두 W비트, 단일 attr=StdAttr.WIDTH.
    // minNeg(-2^(W-1)) 입력 시 양수 표현 불가 → bits 그대로 유지(Logisim 규약).
    REGISTRY.put("Negator", new PortSpec(
        Map.of("In", 0, "Out", 1),
        Set.of("Out")));

    // SquareRoot: num = (Upper << W) | In → Out = floor(sqrt(num)), Rem = num - Out^2.
    // In/Upper/Out/Rem 모두 W비트. Upper는 N(북쪽) 입력, Rem은 S(남쪽) 출력 (Divider 패턴).
    // W비트 한정이라 num이 큰 케이스에서 Rem이 W비트 오버플로우 가능 — 사용자가 width 적정 선택 필요.
    REGISTRY.put("SquareRoot", new PortSpec(
        Map.of("In", 0, "Out", 1, "Upper", 2, "Rem", 3),
        Set.of("Out", "Rem"),
        Map.of("In",    Direction.WEST,
               "Out",   Direction.EAST,
               "Upper", Direction.NORTH,
               "Rem",   Direction.SOUTH)));

    // MinMax: 두 입력 동시 비교 → min/max 둘 다 출력. A/B/Min/Max 모두 W비트.
    // 기본 unsigned (Comparator.MODE_ATTR=UNSIGNED_OPTION). signed 필요 시 attrs.mode.
    // Sobel magnitude 근사 max(|gx|,|gy|) (A3) + argmax 트리 (C 분류기)에서 사용.
    REGISTRY.put("MinMax", new PortSpec(
        Map.of("A", 0, "B", 1, "Min", 2, "Max", 3),
        Set.of("Min", "Max")));

    // Absolute: signed input → |val|. In/Out 둘 다 W비트, Overflow 1비트.
    // Overflow=1 iff In = minNeg (-2^(W-1)) (|−minNeg|이 W-bit signed로 표현 불가).
    REGISTRY.put("Absolute", new PortSpec(
        Map.of("In", 0, "Out", 1, "Overflow", 2),
        Set.of("Out", "Overflow"),
        Map.of("In",       Direction.WEST,
               "Out",      Direction.EAST,
               "Overflow", Direction.SOUTH)));

    // Subtractor: A/B on west, Out on east. Bin/Bout 둘 다 1비트 (Adder의 Cin/Cout 패턴).
    // Out = (A - B - Bin) mod 2^W. Bout = 1 iff 부족분 발생 (A < B + Bin, unsigned).
    REGISTRY.put("Subtractor", new PortSpec(
        Map.of("A", 0, "B", 1, "Out", 2, "Bin", 3, "Bout", 4),
        Set.of("Out", "Bout"),
        Map.of("A",    Direction.WEST,
               "B",    Direction.WEST,
               "Out",  Direction.EAST,
               "Bin",  Direction.NORTH,
               "Bout", Direction.SOUTH)));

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

    // RgbLed: 단일 RGB LED. Red(0)/Green(1)/Blue(2) 1비트 INPUT 각각. 출력 없는 디스플레이.
    // 8가지 색 표시 (3비트 컬러). 상태 표시 / RGB 신호 학습용.
    REGISTRY.put("RgbLed", new PortSpec(
        Map.of("Red", 0, "Green", 1, "Blue", 2),
        Set.of()));

    // SevenSegment: A..G(0..6) + DP(7), 전부 1비트 INPUT. 디스플레이 부품(출력 없음).
    // ATTR_DP=true 강제 (AttrsBuilder) → 항상 8포트 정적. 사용자가 DP를 ports에 안 넣으면
    // 그냥 unwired(에러 없음). 분류 결과 1자리 숫자 (0~9, F) 표시 — C 단계 데모.
    REGISTRY.put("SevenSegment", new PortSpec(
        Map.of("A", 0, "B", 1, "C", 2, "D", 3, "E", 4, "F", 5, "G", 6, "DP", 7),
        Set.of()));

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
