package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Subtractor 단위 테스트 (width=4).
 *
 * <p>의도 고정: {@code Out = (A - B - Bin) mod 2^W}, {@code Bout = 1} iff 부족분 발생
 * (A &lt; B + Bin). Bin/Bout 둘 다 1비트 (Adder 패턴).
 *
 * <p>회로: {@code examples/test_subtractor_basic.json}.
 */
public final class SubtractorTest {
  private static final String JSON_PATH = "examples/test_subtractor_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {A, B, Bin → OutExpected, BoutExpected}. 4-bit. */
  private static final int[][] CASES = {
      // 기본 (borrow 없음)
      { 5,  3, 0,   2, 0},
      {15,  1, 0,  14, 0},
      { 8,  8, 0,   0, 0},
      // borrow 발생 — 결과는 2's complement (4-bit)
      { 3,  5, 0,  14, 1},   // 3-5 = -2 → 14, Bout=1
      { 0,  1, 0,  15, 1},   // 0-1 = -1 → 15
      // Bin
      { 5,  3, 1,   1, 0},   // 5-3-1 = 1
      { 5,  3, 0,   2, 0},   // 대조
      { 0,  0, 1,  15, 1},   // 0-0-1 = -1 → 15
      // 경계
      {15, 15, 0,   0, 0},   // 0
      {15, 15, 1,  15, 1},   // -1 → 15
  };

  private SubtractorTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 차연산 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — A/B/Bin 셋팅 + propagate + Out/Bout 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " subtractor cases");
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
      int a = row[0], b = row[1], bin = row[2], expOut = row[3], expBout = row[4];
      SimulateMain.setPin(state, "A", a);
      SimulateMain.setPin(state, "B", b);
      SimulateMain.setPin(state, "BIN", bin);
      SimulateMain.propagate(state);
      assertEquals(expOut,  SimulateMain.readPin(state, "OUT"),
                   "OUT  A=" + a + " B=" + b + " Bin=" + bin);
      assertEquals(expBout, SimulateMain.readPin(state, "BOUT"),
                   "BOUT A=" + a + " B=" + b + " Bin=" + bin);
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
