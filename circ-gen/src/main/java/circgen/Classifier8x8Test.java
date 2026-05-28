package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage C — 4-class 8×8 이미지 분류기 통합 테스트.
 *
 * <p>의도 고정 (state machine + 4 SAD 누산기 + argmin):
 * <ol>
 *   <li>RST 1회 → Counter Q=0, 누산기 모두 0.</li>
 *   <li>RUN 버튼 1틱 펄스 → scan_controller가 in_scan=1로 래치, Counter 시작.</li>
 *   <li>64+ 틱 진행 → Counter Wrap → in_scan=0, 누산기 hold (4 SAD 완성).</li>
 *   <li>argmin_4가 SAD 중 최솟값 인덱스를 class_idx에 출력.</li>
 * </ol>
 *
 * <p>JSON 시점에 image_rom에 template 0(원) 픽셀을 그대로 embed → SAD_0=0,
 * 다른 SAD_i &gt; 0 → 정답 class=0. 사용자는 시연 시 .mem Load Image로
 * 임의 이미지 덮어쓰기.
 *
 * <p>회로: {@code examples/cv/classifier_8x8.json}.
 */
public final class Classifier8x8Test {
  private static final String JSON_PATH = "examples/cv/classifier_8x8.json";
  private static final String CIRCUIT_NAME = "classifier_8x8";
  /** 64 픽셀 스캔 + 안전 마진. */
  private static final int SCAN_TICKS = 80;
  /** image_rom이 template 0(원)과 동일하므로 SAD_0=0 → argmin=0. */
  private static final int EXPECTED_CLASS = 0;

  private Classifier8x8Test() {}

  /** 본체 — 빌드 → 리셋 → RUN 스캔 → class_idx 검증 → PASS. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();
    // 2. RST 펄스 (Counter 초기화)
    resetCircuit(state);
    // 3. RUN 버튼 펄스 + 풀스캔 실행
    runOneShotScan(state);
    // 4. class_idx 검증 (image=template_0 → 클래스 0)
    assertClassIdx(state, EXPECTED_CLASS);
    // 5. PASS 보고
    System.out.println("PASS - classifier_8x8 with embedded image=template_0 → class " + EXPECTED_CLASS);
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  /** rst 펄스 — Counter Q=UNKNOWN → 0 정착. */
  private static void resetCircuit(CircuitState state) {
    drivePin(state, "rst", 1);
    drivePin(state, "run", 0);
    tickClock(state);
    drivePin(state, "rst", 0);
    tickClock(state);
  }

  /** RUN 1틱 펄스 후 N틱 동안 자동 스캔. */
  private static void runOneShotScan(CircuitState state) {
    drivePin(state, "run", 1);
    tickClock(state);
    drivePin(state, "run", 0);
    for (int i = 0; i < SCAN_TICKS; i++) tickClock(state);
  }

  private static void tickClock(CircuitState state) {
    drivePin(state, "tick", 0);
    SimulateMain.propagate(state);
    drivePin(state, "tick", 1);
    SimulateMain.propagate(state);
  }

  private static void drivePin(CircuitState state, String label, int value) {
    SimulateMain.setPin(state, label, value);
  }

  private static void assertClassIdx(CircuitState state, int expected) {
    int got = SimulateMain.readPin(state, "class_idx");
    if (expected != got) {
      throw new AssertionError("FAIL [class_idx] expected=" + expected + " got=" + got);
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
