package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Absolute 단위 테스트 (width=4, signed).
 *
 * <p>의도 고정: {@code Out = |sign_extend(In)|} (W비트로 다시 저장),
 * {@code Overflow = 1} iff In = minNeg (-2^(W-1)). 4비트 기준 -8 입력 시 |val|=8이
 * 4-bit 양수로 표현 불가 → bits=0b1000, signed로 다시 읽으면 -8 &lt; 0이므로 OV=1.
 *
 * <p>회로: {@code examples/test_absolute_basic.json}.
 */
public final class AbsoluteTest {
  private static final String JSON_PATH = "examples/test_absolute_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {InRaw, OutExpected, OvExpected}. InRaw는 4-bit unsigned bits, signed 해석 별도. */
  private static final int[][] CASES = {
      // 양수 (0..7)
      { 0,  0, 0},
      { 1,  1, 0},
      { 3,  3, 0},
      { 7,  7, 0},   // max positive
      // 음수 (8..15, signed -8..-1)
      { 8,  8, 1},   // -8 → |−8|=8 unrepresentable as 4-bit signed → OV=1
      { 9,  7, 0},   // -7 → 7
      {10,  6, 0},   // -6 → 6
      {14,  2, 0},   // -2 → 2
      {15,  1, 0},   // -1 → 1
  };

  private AbsoluteTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 |In| 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — IN 셋팅 + propagate + OUT/OV 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " absolute cases");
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
      int in = row[0], expOut = row[1], expOv = row[2];
      SimulateMain.setPin(state, "IN", in);
      SimulateMain.propagate(state);
      assertEquals(expOut, SimulateMain.readPin(state, "OUT"), "OUT IN=" + in);
      assertEquals(expOv,  SimulateMain.readPin(state, "OV"),  "OV  IN=" + in);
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
