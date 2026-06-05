package circgen;

import circgen.emit.Emitter;
import circgen.netlist.Netlist;
import circgen.netlist.NetlistParser;
import circgen.netlist.Validator;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Value;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.instance.Instance;
import com.cburch.logisim.instance.InstanceState;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.proj.Project;
import com.cburch.logisim.std.memory.MemContents;
import com.cburch.logisim.std.memory.Rom;
import com.cburch.logisim.std.wiring.Pin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Step 9 PoC entry — headless로 Logisim 시뮬 호출 가능성 검증.
 *
 * <p>본체 함수 {@link #run}은 단계 주석만으로 흐름이 드러나도록 헬퍼만 호출.
 * 세부 구현은 같은 클래스의 public/private static 헬퍼로 분리.
 *
 * <p>외부({@link SimulateTest})가 호출하는 public 헬퍼 5개:
 * {@link #buildFromJson}, {@link #newState}, {@link #setPin}, {@link #propagate}, {@link #readPin}.
 */
public final class SimulateMain {
  /** PoC 기본 회로 이름 (full_adder.json은 단일 main 회로 구조). */
  private static final String DEFAULT_CIRCUIT = "main";

  private SimulateMain() {}

  /** CLI 본체 — 한 입력 조합으로 시뮬 1회 + 출력 출력. */
  public static int run(String[] args) throws Exception {
    // 1. JSON 입력을 LogisimFile로 빌드 (인자 없으면 full_adder 예제)
    String jsonPath = args.length > 0 ? args[0] : "examples/full_adder.json";
    LogisimFile lf = buildFromJson(jsonPath);
    // 2. 시뮬할 회로 + 상태 + 전파기 준비 (현재 thread를 propagator thread로)
    Circuit circ = lf.getCircuit(DEFAULT_CIRCUIT);
    CircuitState state = newState(lf, circ);
    // 3. 초기 전파 (UNKNOWN → 0/1 정착)
    propagate(state);
    return 0;
  }

  // === 외부 호출용 public static 헬퍼 ===

  /** JSON 파일 → LogisimFile. NetlistParser + Validator + Emitter.build 재사용. */
  public static LogisimFile buildFromJson(String jsonPath) throws Exception {
    Netlist nl = NetlistParser.parseFile(Path.of(jsonPath));
    Validator.validate(nl);
    return Emitter.build(nl);
  }

  /** Circuit의 새 root CircuitState 생성. 현재 thread를 propagator thread로 지정해 헤드리스 호출 가능. */
  public static CircuitState newState(LogisimFile lf, Circuit circuit) {
    Project proj = new Project(lf);
    return new CircuitState(proj, circuit, null, Thread.currentThread());
  }

  /**
   * {@code circuitName} 회로 안의 모든 ROM 내용물을 {@code program}으로 덮어쓴다.
   * 프로그램(기계어 워드열)을 회로 ROM에 런타임 주입 — 회로를 복제하지 않고 여러 프로그램을
   * 같은 CPU에서 검증하거나 데모에서 교체하기 위함. CPU의 명령 ROM 2개(instr·imm)가 같은
   * 프로그램을 가지므로 회로의 ROM 전부에 동일하게 채운다. {@link #newState} 전에 호출.
   */
  public static void loadRom(LogisimFile lf, String circuitName, long[] program) {
    loadRom(lf, circuitName, program, null);
  }

  /**
   * {@code labelPrefix}가 지정되면 라벨이 그 접두사로 시작하는 ROM에만 주입(예: 명령ROM
   * "IMEM0"·"IMEM1"을 "IMEM"으로 함께, 마이크로코드 "UCODE"는 보존). null이면 모든 ROM에.
   * (같은 라벨이 중복되면 Logisim이 제거하므로 명령 ROM 2개는 IMEM0/IMEM1로 구분.)
   */
  public static void loadRom(LogisimFile lf, String circuitName, long[] program, String labelPrefix) {
    Circuit circuit = lf.getCircuit(circuitName);
    int romCount = 0;
    for (Component comp : circuit.getNonWires()) {
      if (!(comp.getFactory() instanceof Rom)) continue;
      String romLabel = comp.getAttributeSet().getValue(StdAttr.LABEL);
      if (labelPrefix != null && (romLabel == null || !romLabel.startsWith(labelPrefix))) continue;
      MemContents mem = comp.getAttributeSet().getValue(Rom.CONTENTS_ATTR);
      mem.clear();
      for (int i = 0; i < program.length; i++) mem.set(i, program[i]);
      romCount++;
    }
    if (romCount == 0) throw new RuntimeException("ROM 없음: 회로 " + circuitName
        + (labelPrefix != null ? " (라벨 " + labelPrefix + ")" : ""));
  }

  /**
   * Logisim v2.0 raw `.mem` 파일(asm.py 출력)을 읽어 {@link #loadRom}으로 주입.
   * asm → .mem → ROM 적재 파이프라인이 GUI의 "Load Image"와 동일 경로다. 헤더 토큰
   * (v2.0/raw)은 건너뛰고 나머지를 16진 워드로 파싱.
   */
  public static void loadRomFromMem(LogisimFile lf, String circuitName, Path memPath)
      throws IOException {
    String text = Files.readString(memPath);
    List<Long> vals = new ArrayList<>();
    for (String tok : text.trim().split("\\s+")) {
      if (tok.equalsIgnoreCase("v2.0") || tok.equalsIgnoreCase("raw")) continue;
      vals.add(Long.parseLong(tok, 16));
    }
    long[] program = new long[vals.size()];
    for (int i = 0; i < program.length; i++) program[i] = vals.get(i);
    loadRom(lf, circuitName, program);
  }

  /**
   * label로 식별된 Pin에 정수 값 주입. 핀의 {@code StdAttr.WIDTH} 속성으로 비트폭을
   * 읽어 {@link Value#createKnown(BitWidth, long)}로 채움 — 1비트 핀은 0/1, 4비트
   * 핀은 0..15, 8비트는 0..255 등 폭에 맞게 동작. (이전엔 1비트 고정이었음.)
   */
  public static void setPin(CircuitState state, String label, long value) {
    InstanceState pinState = findInputPinState(state, label);
    BitWidth width = pinState.getAttributeValue(StdAttr.WIDTH);
    Value driveValue = Value.createKnown(width, value);
    Pin.FACTORY.driveInputPin(pinState, driveValue);
    state.markComponentAsDirty(pinState.getInstance().getComponent());
  }

  /** state의 Propagator로 한 라운드 전파. */
  public static void propagate(CircuitState state) {
    state.getPropagator().propagate();
  }

  /** label로 식별된 1-bit Pin의 현재 값을 0/1로 읽기. UNKNOWN/ERROR은 -1 반환. */
  public static int readPin(CircuitState state, String label) {
    InstanceState pinState = findPinState(state, label);
    Value v = Pin.FACTORY.getValue(pinState);
    if (v.isUnknown() || v.isErrorValue()) return -1;
    return (int) v.toLongValue();
  }

  // === 내부 헬퍼 ===

  /** circuit 내부에서 라벨 일치하는 Pin component를 찾아 InstanceState 반환. 입력 핀만. */
  private static InstanceState findInputPinState(CircuitState state, String label) {
    InstanceState s = findPinByLabel(state, label, /*inputOnly*/ true);
    if (s == null) throw new RuntimeException("input pin not found: " + label);
    return s;
  }

  /** circuit 내부에서 라벨 일치하는 Pin component (input/output 무관)의 InstanceState 반환. */
  private static InstanceState findPinState(CircuitState state, String label) {
    InstanceState s = findPinByLabel(state, label, /*inputOnly*/ false);
    if (s == null) throw new RuntimeException("pin not found: " + label);
    return s;
  }

  /** 공통 lookup — Circuit.getNonWires() 순회하면서 Pin factory + label 매치. */
  private static InstanceState findPinByLabel(CircuitState state, String label, boolean inputOnly) {
    for (Component comp : state.getCircuit().getNonWires()) {
      if (!(comp.getFactory() instanceof Pin)) continue;
      Instance inst = Instance.getInstanceFor(comp);
      if (inst == null) continue;
      InstanceState pinState = state.getInstanceState(comp);
      String pinLabel = pinState.getAttributeValue(StdAttr.LABEL);
      if (!label.equals(pinLabel)) continue;
      if (inputOnly && !Pin.FACTORY.isInputPin(inst)) continue;
      return pinState;
    }
    return null;
  }

  public static void main(String[] args) throws Exception {
    System.exit(run(args));
  }
}
