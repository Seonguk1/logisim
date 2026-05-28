package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * LedBar 단위 테스트 — 1D LED 행, 디스플레이(출력 없음).
 *
 * <p>의도 고정: DotMatrixBase 기반이라 동일 attribute set(matrixrows/matrixcols/inputtype).
 * row mode에서는 Row0..Row{rows-1} 각 cols비트 INPUT. 1D는 rows=1, cols=N 으로
 * Row0 핀 하나에 N비트 워드. wiring + propagate 통과만 검증.
 *
 * <p>회로: {@code examples/test_ledbar_basic.json}.
 */
public final class LedBarTest {
  private static final String JSON_PATH = "examples/test_ledbar_basic.json";
  private static final String CIRCUIT_NAME = "main";
  /** 8비트 LED bar에 보낼 대표 패턴들. */
  private static final int[] PATTERNS = {
      0x00,  // 전부 off
      0xFF,  // 전부 on
      0x55,  // 격자 (홀)
      0xAA,  // 격자 (짝)
      0x01,  // LSB만
      0x80,  // MSB만
      0x0F,  // 하위 nibble
      0xF0,  // 상위 nibble
  };

  private LedBarTest() {}

  /** 테스트 본체 — 빌드 → 8 패턴 wiring/propagate 통과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비 (실패 시 wiring 문제 즉시 throw)
    CircuitState state = setup();

    // 2. 8가지 8비트 패턴으로 DATA 셋팅 + propagate — 예외 없으면 wiring 통과
    drivePatterns(state);

    System.out.println("PASS - " + PATTERNS.length + " ledbar patterns wired+propagated");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  private static void drivePatterns(CircuitState state) {
    for (int pattern : PATTERNS) {
      SimulateMain.setPin(state, "DATA", pattern);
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
