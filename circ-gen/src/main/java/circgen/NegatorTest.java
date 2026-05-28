package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Negator 단위 테스트 (width=4, two's complement).
 *
 * <p>의도 고정: 입력의 부호 반전 — bits 단위로 {@code Out = (~In + 1) mod 2^W}.
 * minNeg(-2^(W-1))의 negation은 양수 W비트로 표현 불가 → 그 bits를 그대로 유지하는
 * Logisim 규약을 따름. 4비트 기준 8(=-8) 입력 시 Out=8.
 *
 * <p>회로: {@code examples/test_negator_basic.json}.
 */
public final class NegatorTest {
  private static final String JSON_PATH = "examples/test_negator_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {InRaw(4-bit), OutExpected(4-bit)}. signed 해석은 별도. */
  private static final int[][] CASES = {
      // 양수 입력 (0..7)
      { 0,  0},
      { 1, 15},   // -1
      { 5, 11},   // -5
      { 7,  9},   // -7
      // 음수 입력 (8..15, signed -8..-1)
      { 8,  8},   // -(-8) = 8 (오버플로우, 표현 불가 → bits 유지)
      { 9,  7},   // -(-7) = 7
      {11,  5},   // -(-5) = 5
      {15,  1},   // -(-1) = 1
  };

  private NegatorTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 부호 반전 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — IN 셋팅 + propagate + OUT 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " negator cases");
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
      int in = row[0], expOut = row[1];
      SimulateMain.setPin(state, "IN", in);
      SimulateMain.propagate(state);
      assertEquals(expOut, SimulateMain.readPin(state, "OUT"), "OUT IN=" + in);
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
