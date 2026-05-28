package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage C 분류기 argmin_4 SUBCIRCUIT 단위 테스트.
 *
 * <p>의도 고정: 4개의 10비트 unsigned 값 v0..v3 입력 → 가장 작은 값의 인덱스(2비트).
 * 동률(tie) 시 가장 낮은 인덱스 우선 (BitFinder type=low1 동작).
 *
 * <p>구현 패턴:
 * <pre>
 *   MinMax 트리: mm01(v0,v1).Min · mm23(v2,v3).Min · mm_final → final_min
 *   Comparator × 4: 각 v_i == final_min → eq_i (1비트)
 *   Splitter combine: {eq0,eq1,eq2,eq3} → 4비트 match_mask
 *   BitFinder(low1): match_mask → Index (2비트)
 * </pre>
 * 10비트 폭은 8×8 픽셀 SAD 최댓값(64×15=960)에 맞춘 것.
 *
 * <p>회로: {@code examples/cv/argmin_4.json}.
 */
public final class Argmin4Test {
  private static final String JSON_PATH = "examples/cv/argmin_4.json";
  private static final String CIRCUIT_NAME = "argmin_4";

  /** {v0, v1, v2, v3, expected_idx}. v_i는 10비트(0..1023). */
  private static final int[][] CASES = {
      // v0가 min
      {0, 1, 2, 3, 0},
      {100, 200, 300, 400, 0},
      // v1이 min
      {1, 0, 2, 3, 1},
      {500, 100, 800, 700, 1},
      // v2가 min
      {3, 2, 0, 5, 2},
      {500, 600, 400, 700, 2},
      // v3가 min
      {3, 2, 1, 0, 3},
      {10, 5, 8, 3, 3},
      // tie — 가장 낮은 인덱스
      {5, 5, 5, 5, 0},
      {0, 0, 0, 0, 0},
      {7, 7, 3, 3, 2},
      // 10비트 경계
      {1023, 1022, 1021, 1020, 3},
      {1023, 0, 1023, 1023, 1},
  };

  private Argmin4Test() {}

  /** 본체 — 빌드 → CASES 전부 검증 → PASS 보고. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();
    // 2. 모든 케이스 검증
    verifyAllCases(state);
    // 3. PASS 보고
    System.out.println("PASS - " + CASES.length + " argmin_4 cases (tie → low index)");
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
      SimulateMain.setPin(state, "v0", row[0]);
      SimulateMain.setPin(state, "v1", row[1]);
      SimulateMain.setPin(state, "v2", row[2]);
      SimulateMain.setPin(state, "v3", row[3]);
      SimulateMain.propagate(state);
      int got = SimulateMain.readPin(state, "idx");
      int exp = row[4];
      assertEquals(exp, got, describe(row));
    }
  }

  private static String describe(int[] row) {
    return "v=[" + row[0] + "," + row[1] + "," + row[2] + "," + row[3] + "]";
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
