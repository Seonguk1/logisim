package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Multiplier 단위 테스트 (width=4, unsigned).
 *
 * <p>의도 고정: {@code A * B + Cin} → 2W비트 결과를 {@code Out}(low W) + {@code Cout}(high W)
 * 로 분리. Adder처럼 Cin/Cout이 1비트가 아니라 W비트라는 점이 핵심 함정.
 *
 * <p>회로: {@code examples/test_multiplier_basic.json}.
 */
public final class MultiplierTest {
  private static final String JSON_PATH = "examples/test_multiplier_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {A, B, Cin → OutExpected, CoutExpected}. 4-bit unsigned. */
  private static final int[][] CASES = {
      // 기본
      { 0,  0, 0,   0, 0},   // 0
      { 1,  1, 0,   1, 0},   // 1
      { 3,  5, 0,  15, 0},   // 15, 자리수 미초과
      // overflow 경계
      { 4,  4, 0,   0, 1},   // 16 → OUT=0, COUT=1
      { 5,  5, 0,   9, 1},   // 25 → OUT=9, COUT=1
      {15, 15, 0,   1, 14},  // 225 → OUT=225&15=1, COUT=225>>4=14
      // Cin 가산
      { 3,  4, 2,  14, 0},   // 12+2 = 14
      {15, 15, 15,  0, 15},  // 225+15=240 → OUT=240&15=0, COUT=240>>4=15
      // 0 곱셈 + Cin
      { 0, 12, 7,   7, 0},
      // unsigned 보장 (signed면 -1*-1=1, unsigned면 15*15=225)
      {15, 15, 0,   1, 14},
  };

  private MultiplierTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 곱셈 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — A/B/Cin 셋팅 + propagate + Out/Cout 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " multiplier cases");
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
      int a = row[0], b = row[1], cin = row[2], expOut = row[3], expCout = row[4];
      SimulateMain.setPin(state, "A", a);
      SimulateMain.setPin(state, "B", b);
      SimulateMain.setPin(state, "CIN", cin);
      SimulateMain.propagate(state);
      assertEquals(expOut,  SimulateMain.readPin(state, "OUT"),
                   "OUT  A=" + a + " B=" + b + " Cin=" + cin);
      assertEquals(expCout, SimulateMain.readPin(state, "COUT"),
                   "COUT A=" + a + " B=" + b + " Cin=" + cin);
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
