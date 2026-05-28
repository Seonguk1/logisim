package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * RgbLed 단위 테스트 — 디스플레이 부품(출력 없음). wiring + propagate 통과로 의도 고정.
 *
 * <p>의도: 3개 1비트 입력(Red=0, Green=1, Blue=2)이 PortSpec에 정확한 인덱스로 등록되어
 * builder/wirer가 unknown port 에러 없이 와이어. 8가지 색 패턴으로 setPin + propagate.
 *
 * <p>회로: {@code examples/test_rgbled_basic.json}.
 */
public final class RgbLedTest {
  private static final String JSON_PATH = "examples/test_rgbled_basic.json";
  private static final String CIRCUIT_NAME = "main";
  private static final String[] PINS = {"R", "G", "B"};
  /** 8가지 색 — RGB 3비트 전수. */
  private static final int[][] PATTERNS = {
      {0,0,0}, {1,0,0}, {0,1,0}, {0,0,1},
      {1,1,0}, {1,0,1}, {0,1,1}, {1,1,1},
  };

  private RgbLedTest() {}

  /** 테스트 본체 — 빌드 → 8 색 패턴 wiring/propagate 통과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비 (실패 시 wiring 문제 즉시 throw)
    CircuitState state = setup();

    // 2. 8가지 색 패턴으로 RGB 핀 셋팅 + propagate — 예외 없으면 wiring 통과
    drivePatterns(state);

    System.out.println("PASS - " + PATTERNS.length + " rgbled patterns wired+propagated");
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
