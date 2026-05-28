package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * One-shot 스캔 컨트롤러 SUBCIRCUIT 단위 테스트.
 *
 * <p>의도 고정 (시연 시나리오 1회-풀스캔-원샷):
 * <ol>
 *   <li>리셋 직후 {@code in_scan=0}.</li>
 *   <li>{@code any_btn} 1틱 펄스 → {@code in_scan=1} 진입 후 hold (버튼 release 후에도 유지).</li>
 *   <li>{@code in_scan=1} 상태에서 {@code carry=1} (Counter wrap) → 다음 틱에 {@code in_scan=0}.</li>
 *   <li>{@code in_scan=0} 상태에서 idle (둘 다 0) → 유지.</li>
 *   <li>다시 {@code any_btn} 펄스 → 다시 {@code in_scan=1} (재트리거).</li>
 * </ol>
 *
 * <p>회로: {@code examples/cv/scan_controller.json}. SRFlipFlop 1개로 충분 (직접 D-FF +
 * 피드백 게이트 만들지 않음 — [[feedback-logisim-builtins-first]]).
 */
public final class ScanControllerTest {
  private static final String JSON_PATH = "examples/cv/scan_controller.json";
  private static final String CIRCUIT_NAME = "scan_controller";
  private static final int HOLD_TICKS = 10;
  private static final int IDLE_TICKS = 5;

  private ScanControllerTest() {}

  /** 본체 — 빌드 → 의도 5개 검증 → PASS 보고. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();
    // 2. 리셋 직후 in_scan=0 보장 (UNKNOWN-init 차단)
    verifyResetClearsScan(state);
    // 3. 버튼 1틱 펄스 → in_scan=1 진입 후 hold 보장
    verifyButtonTriggersAndHolds(state);
    // 4. carry=1 펄스 → in_scan=0 자동 클리어 후 hold 보장
    verifyCarryEndsAndHoldsLow(state);
    // 5. 두 번째 버튼 펄스 → 재트리거 보장
    verifyReTrigger(state);
    // 6. PASS 보고
    System.out.println("PASS - scan_controller one-shot latch behavior");
    return 0;
  }

  // === 검증 단계 ===

  /** 리셋 펄스 후 in_scan=0. */
  private static void verifyResetClearsScan(CircuitState state) {
    reset(state);
    assertScan(state, 0, "after reset");
  }

  /** 버튼 1틱 펄스 → in_scan=1, 이후 HOLD_TICKS 동안 hold. */
  private static void verifyButtonTriggersAndHolds(CircuitState state) {
    pulseButton(state);
    assertScan(state, 1, "after button pulse");
    tickIdle(state, HOLD_TICKS);
    assertScan(state, 1, "after " + HOLD_TICKS + " idle ticks while scanning");
  }

  /** carry=1 1틱 → in_scan=0, 이후 IDLE_TICKS 동안 hold 0. */
  private static void verifyCarryEndsAndHoldsLow(CircuitState state) {
    pulseCarry(state);
    assertScan(state, 0, "after carry pulse");
    tickIdle(state, IDLE_TICKS);
    assertScan(state, 0, "after " + IDLE_TICKS + " idle ticks while not scanning");
  }

  /** 두 번째 버튼 펄스 → 다시 in_scan=1. */
  private static void verifyReTrigger(CircuitState state) {
    pulseButton(state);
    assertScan(state, 1, "second button press re-triggers");
  }

  // === 기본 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  /** rst 한 사이클 펄스. 종료 후 모든 입력 0. */
  private static void reset(CircuitState state) {
    SimulateMain.setPin(state, "rst", 1);
    SimulateMain.setPin(state, "any_btn", 0);
    SimulateMain.setPin(state, "carry", 0);
    SimulateMain.setPin(state, "tick", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "rst", 0);
    SimulateMain.propagate(state);
  }

  /** any_btn=1로 1 클럭 엣지 친 후 any_btn=0 (release). */
  private static void pulseButton(CircuitState state) {
    SimulateMain.setPin(state, "any_btn", 1);
    tickClock(state);
    SimulateMain.setPin(state, "any_btn", 0);
  }

  /** carry=1로 1 클럭 엣지 친 후 carry=0. */
  private static void pulseCarry(CircuitState state) {
    SimulateMain.setPin(state, "carry", 1);
    tickClock(state);
    SimulateMain.setPin(state, "carry", 0);
  }

  /** N 틱 idle (모든 입력 0 유지). */
  private static void tickIdle(CircuitState state, int count) {
    for (int i = 0; i < count; i++) tickClock(state);
  }

  /** tick 상승 엣지 1회 (0→1). 다른 핀은 호출자가 미리 셋팅. */
  private static void tickClock(CircuitState state) {
    SimulateMain.setPin(state, "tick", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "tick", 1);
    SimulateMain.propagate(state);
  }

  private static void assertScan(CircuitState state, int expected, String msg) {
    int got = SimulateMain.readPin(state, "in_scan");
    if (expected != got) {
      throw new AssertionError("FAIL [" + msg + "] expected=" + expected + " got=" + got);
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
