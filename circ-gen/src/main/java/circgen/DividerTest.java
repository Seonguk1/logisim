package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Divider 단위 테스트 (width=4, unsigned).
 *
 * <p>의도 고정: dividend = (UPPER &lt;&lt; W) | A, divisor = B → Out = floor(div),
 * Rem = mod. UPPER 활용 시 2W비트 피제수 처리 가능. division-by-zero는 Logisim 구현
 * 의존이라 테스트에서 제외.
 *
 * <p>회로: {@code examples/test_divider_basic.json}.
 */
public final class DividerTest {
  private static final String JSON_PATH = "examples/test_divider_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {A, B, UPPER → OutExpected, RemExpected}. dividend=(UPPER<<4)|A, div=B. */
  private static final int[][] CASES = {
      // UPPER=0
      {10, 3, 0,   3, 1},   // 10/3=3 r1
      {15, 4, 0,   3, 3},   // 15/4=3 r3
      { 8, 8, 0,   1, 0},
      { 7, 2, 0,   3, 1},
      { 6, 1, 0,   6, 0},
      { 0, 5, 0,   0, 0},
      {12, 5, 0,   2, 2},
      // UPPER 활용 (8-bit dividend)
      { 0, 8, 1,   2, 0},   // 16/8=2 r0
      { 0, 8, 2,   4, 0},   // 32/8=4 r0
      { 1, 8, 2,   4, 1},   // 33/8=4 r1
  };

  private DividerTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 나눗셈 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — A/B/UPPER 셋팅 + propagate + OUT/REM 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " divider cases");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  private static void verifyAllCases(CircuitState state) {
    for (int[] row : CASES) {
      int a = row[0], b = row[1], upper = row[2], expOut = row[3], expRem = row[4];
      SimulateMain.setPin(state, "IN0", a);
      SimulateMain.setPin(state, "IN1", b);
      SimulateMain.setPin(state, "UPPER", upper);
      SimulateMain.propagate(state);
      assertEquals(expOut, SimulateMain.readPin(state, "OUT"),
                   "OUT A=" + a + " B=" + b + " U=" + upper);
      assertEquals(expRem, SimulateMain.readPin(state, "REM"),
                   "REM A=" + a + " B=" + b + " U=" + upper);
    }
  }

  private static void assertEquals(int expected, int actual, String msg) {
    if (expected != actual) {
      throw new AssertionError("FAIL [" + msg + "] expected=" + expected + " got=" + actual);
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
