package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Mode-select SUBCIRCUIT 단위 테스트.
 *
 * <p>의도 고정 (PriorityEncoder + 게이팅된 Register):
 * <ol>
 *   <li>리셋 직후 {@code mode=0}, {@code any_btn=0}.</li>
 *   <li>{@code btn_i} 누름 + 틱 → {@code mode=i} 래치. 버튼 release 후에도 mode 유지.</li>
 *   <li>{@code any_btn} = PriorityEncoder.GS — 어떤 버튼이라도 눌리면 1, 모두 release면 0 (조합).</li>
 *   <li>{@code in_scan=1} 동안 버튼 누름 → mode 업데이트 차단 (scan 중 모드 고정).</li>
 *   <li>동시 누름 시 높은 인덱스 우선 (PriorityEncoder 기본).</li>
 * </ol>
 *
 * <p>회로: {@code examples/cv/mode_select.json}.
 */
public final class ModeSelectTest {
  private static final String JSON_PATH = "examples/cv/mode_select.json";
  private static final String CIRCUIT_NAME = "mode_select";
  private static final String[] BTN_PINS = {"btn0", "btn1", "btn2", "btn3"};

  private ModeSelectTest() {}

  /** 본체 — 빌드 → 의도 5개 검증 → PASS 보고. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();
    // 2. 리셋 직후 mode=0, any_btn=0
    verifyResetClearsMode(state);
    // 3. 각 버튼 누름 → mode_btn 인덱스 래치 (4개 모두)
    verifyEachButtonLatchesMode(state);
    // 4. any_btn 조합 출력 (누름→1, release→0)
    verifyAnyBtnCombinational(state);
    // 5. in_scan=1 동안 버튼 누름 → 모드 잠금
    verifyScanLocksMode(state);
    // 6. 동시 누름 시 높은 인덱스 우선
    verifyPriorityHighestWins(state);
    // 7. PASS 보고
    System.out.println("PASS - mode_select latching + gating + priority");
    return 0;
  }

  // === 검증 단계 ===

  private static void verifyResetClearsMode(CircuitState state) {
    reset(state);
    assertPin(state, "mode", 0, "after reset");
    assertPin(state, "any_btn", 0, "any_btn after reset");
  }

  private static void verifyEachButtonLatchesMode(CircuitState state) {
    for (int i = 0; i < BTN_PINS.length; i++) {
      pressButton(state, i);
      assertPin(state, "mode", i, "after press btn" + i);
      releaseAllButtons(state);
      assertPin(state, "mode", i, "mode held after release of btn" + i);
    }
  }

  private static void verifyAnyBtnCombinational(CircuitState state) {
    setOnlyButton(state, 2);
    SimulateMain.propagate(state);
    assertPin(state, "any_btn", 1, "any_btn=1 while btn2 held");
    releaseAllButtons(state);
    assertPin(state, "any_btn", 0, "any_btn=0 after release");
  }

  private static void verifyScanLocksMode(CircuitState state) {
    pressButton(state, 1);
    int locked = SimulateMain.readPin(state, "mode");
    enterScan(state);
    pressButton(state, 3);
    assertPin(state, "mode", locked, "mode locked during in_scan=1");
    exitScan(state);
  }

  private static void verifyPriorityHighestWins(CircuitState state) {
    setOnlyButtons(state, 1, 3);
    tickClock(state);
    assertPin(state, "mode", 3, "highest index wins (btn1 + btn3 → 3)");
    releaseAllButtons(state);
  }

  // === 기본 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  /** rst 1 사이클 펄스. 모든 입력 0으로 정착. */
  private static void reset(CircuitState state) {
    releaseAllButtons(state);
    SimulateMain.setPin(state, "in_scan", 0);
    SimulateMain.setPin(state, "tick", 0);
    SimulateMain.setPin(state, "rst", 1);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "rst", 0);
    SimulateMain.propagate(state);
  }

  /** 단일 버튼 누름 + 1틱 → 래치. */
  private static void pressButton(CircuitState state, int index) {
    setOnlyButton(state, index);
    tickClock(state);
  }

  /** btn[index]=1, 나머지=0. propagate는 하지 않음 (호출자 책임). */
  private static void setOnlyButton(CircuitState state, int index) {
    for (int i = 0; i < BTN_PINS.length; i++) {
      SimulateMain.setPin(state, BTN_PINS[i], i == index ? 1 : 0);
    }
  }

  /** 두 버튼만 1, 나머지 0. */
  private static void setOnlyButtons(CircuitState state, int a, int b) {
    for (int i = 0; i < BTN_PINS.length; i++) {
      SimulateMain.setPin(state, BTN_PINS[i], (i == a || i == b) ? 1 : 0);
    }
  }

  private static void releaseAllButtons(CircuitState state) {
    for (String p : BTN_PINS) SimulateMain.setPin(state, p, 0);
    SimulateMain.propagate(state);
  }

  private static void enterScan(CircuitState state) {
    SimulateMain.setPin(state, "in_scan", 1);
    SimulateMain.propagate(state);
  }

  private static void exitScan(CircuitState state) {
    SimulateMain.setPin(state, "in_scan", 0);
    SimulateMain.propagate(state);
  }

  /** tick 상승 엣지 1회. */
  private static void tickClock(CircuitState state) {
    SimulateMain.setPin(state, "tick", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "tick", 1);
    SimulateMain.propagate(state);
  }

  private static void assertPin(CircuitState state, String pin, int expected, String msg) {
    int got = SimulateMain.readPin(state, pin);
    if (expected != got) {
      throw new AssertionError("FAIL [" + msg + "] pin=" + pin + " expected=" + expected + " got=" + got);
    }
  }

  public static void main(String[] args) {
    try {
      System.exit(run(args));
    } catch (Throwable t) {
      System.err.println(t.getMessage());
      System.exit(1);
    }
  }
}
