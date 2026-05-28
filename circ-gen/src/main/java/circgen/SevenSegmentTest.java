package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * SevenSegment 단위 테스트 — 디스플레이 부품이라 출력 검증은 불가, *wiring + propagate
 * 통과* 자체가 의도 고정.
 *
 * <p>의도: 8개 1비트 segment(A..G + DP)가 PortSpec에 정확한 인덱스(A=0..G=6, DP=7)로
 * 등록되어 있어, builder/wirer가 모든 segment를 unknown port 에러 없이 와이어 가능.
 * builder는 {@code ATTR_DP=true} 를 강제해 항상 8포트 (Logisim의 ATTR_DP=false 시
 * 7포트로 줄어드는 동적성 차단).
 *
 * <p>검증 방법: 알려진 7-segment 숫자 패턴 몇 개로 8핀 셋팅 + propagate 호출 → 예외 없으면
 * PASS. setPin이 알 수 없는 핀 만나거나 wire mismatch면 throw.
 *
 * <p>회로: {@code examples/test_sevenseg_basic.json}.
 */
public final class SevenSegmentTest {
  private static final String JSON_PATH = "examples/test_sevenseg_basic.json";
  private static final String CIRCUIT_NAME = "main";
  /** segment 핀 라벨 순서 (A=0..G=6, DP=7). */
  private static final String[] PINS = {"A","B","C","D","E","F","G","DP"};
  /** 알려진 패턴 — 7-segment 숫자 0/1/8 + 전부 켜짐 + 전부 꺼짐. DP는 마지막 비트. */
  private static final int[][] PATTERNS = {
      {0,0,0,0,0,0,0,0},   // 전부 off
      {1,1,1,1,1,1,1,1},   // 전부 on (decimal point 포함)
      {1,1,1,1,1,1,0,0},   // "0" (g off, dp off)
      {0,1,1,0,0,0,0,0},   // "1"
      {1,1,1,1,1,1,1,0},   // "8" (모든 segment on, dp off)
  };

  private SevenSegmentTest() {}

  /** 테스트 본체 — 빌드 → 패턴별 8핀 셋팅 + propagate 통과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비 (실패 시 wiring 문제 — PortSpec/FactoryRegistry 누락 잡힘)
    CircuitState state = setup();

    // 2. 알려진 7-seg 패턴으로 8핀을 셋팅 + propagate — 예외 없으면 wiring 통과
    drivePatterns(state);

    System.out.println("PASS - " + PATTERNS.length + " sevenseg patterns wired+propagated");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  private static void drivePatterns(CircuitState state) {
    for (int[] bits : PATTERNS) {
      for (int i = 0; i < PINS.length; i++) {
        SimulateMain.setPin(state, PINS[i], bits[i]);
      }
      SimulateMain.propagate(state);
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
