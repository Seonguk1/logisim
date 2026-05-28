package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * SquareRoot 단위 테스트 (width=4).
 *
 * <p>의도 고정: 2W비트 num = (UPPER &lt;&lt; W) | IN. {@code OUT = floor(sqrt(num))},
 * {@code REM = num - OUT^2}. REM이 W비트라 num 클 때 오버플로우 가능 — 테스트는
 * UPPER &lt;= 2 범위에서 REM이 16 미만인 케이스만 사용.
 *
 * <p>회로: {@code examples/test_sqrt_basic.json}.
 */
public final class SquareRootTest {
  private static final String JSON_PATH = "examples/test_sqrt_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {IN, UPPER → OutExpected, RemExpected}. num=(UPPER<<4)|IN. */
  private static final int[][] CASES = {
      // UPPER=0
      { 0, 0,   0, 0},
      { 1, 0,   1, 0},
      { 3, 0,   1, 2},   // sqrt(3)=1, rem=2
      { 4, 0,   2, 0},
      { 8, 0,   2, 4},   // sqrt(8)=2, rem=4
      { 9, 0,   3, 0},
      {15, 0,   3, 6},   // sqrt(15)=3, rem=6
      // UPPER=1 → num=16..31
      { 0, 1,   4, 0},   // sqrt(16)=4
      { 4, 1,   4, 4},   // num=20, OUT=4, rem=4
      // UPPER=2 → num=32..47
      { 1, 2,   5, 8},   // num=33, OUT=5, rem=8
  };

  private SquareRootTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 sqrt 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — IN/UPPER 셋팅 + propagate + OUT/REM 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " sqrt cases");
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
      int in = row[0], upper = row[1], expOut = row[2], expRem = row[3];
      SimulateMain.setPin(state, "IN", in);
      SimulateMain.setPin(state, "UPPER", upper);
      SimulateMain.propagate(state);
      assertEquals(expOut, SimulateMain.readPin(state, "OUT"),
                   "OUT IN=" + in + " UPPER=" + upper);
      assertEquals(expRem, SimulateMain.readPin(state, "REM"),
                   "REM IN=" + in + " UPPER=" + upper);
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
