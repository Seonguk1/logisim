package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * BitAdder 단위 테스트 (9 inputs × 1비트 = popcount, 출력 4비트).
 *
 * <p>의도 고정: 입력 set-bit 수의 합을 출력. 동적 포트 부품 (NUM_INPUTS attr으로 입력
 * 개수 결정) — circ-gen JSON {@code "inputs": 9} 필드로 명시. width=1 (각 입력 1비트).
 *
 * <p>회로: {@code examples/test_bit_adder_basic.json}.
 */
public final class BitAdderTest {
  private static final String JSON_PATH = "examples/test_bit_adder_basic.json";
  private static final String CIRCUIT_NAME = "main";
  private static final String[] PINS = {"B0","B1","B2","B3","B4","B5","B6","B7","B8"};

  /** 케이스 = {각 핀의 1비트, 마지막 = expected popcount}. 10번째 = expected. */
  private static final int[][] CASES = {
      {0,0,0,0,0,0,0,0,0,   0},
      {1,1,1,1,1,1,1,1,1,   9},   // max
      {1,0,0,0,0,0,0,0,0,   1},   // 단일 비트 (LSB)
      {0,0,0,0,0,0,0,0,1,   1},   // 단일 비트 (MSB)
      {1,1,1,1,1,0,0,0,0,   5},
      {1,0,1,0,1,0,1,0,1,   5},   // 격번
      {0,1,0,1,0,1,0,1,0,   4},
      {1,1,1,0,0,0,1,1,1,   6},
  };

  private BitAdderTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 popcount 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — 9핀 셋팅 + propagate + CNT 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " bit_adder cases (9-input popcount)");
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
      int expected = row[9];
      for (int i = 0; i < PINS.length; i++) {
        SimulateMain.setPin(state, PINS[i], row[i]);
      }
      SimulateMain.propagate(state);
      int got = SimulateMain.readPin(state, "CNT");
      assertEquals(expected, got, "popcount of " + describe(row));
    }
  }

  private static String describe(int[] row) {
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < PINS.length; i++) {
      if (i > 0) sb.append(',');
      sb.append(row[i]);
    }
    return sb.append(']').toString();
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
