package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * MinMax 단위 테스트 (width=4, unsigned).
 *
 * <p>의도 고정: 한 컴포넌트가 두 입력의 min과 max를 동시에 출력. unsigned 기본 모드라
 * 4비트 0..15 범위에서 부호 함정 없음. argmax 트리 (C 단계 분류기) + Sobel magnitude
 * 근사 max(|gx|,|gy|) (A3) 양쪽에 활용.
 *
 * <p>회로: {@code examples/test_minmax_basic.json}.
 */
public final class MinMaxTest {
  private static final String JSON_PATH = "examples/test_minmax_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {A, B, MinExpected, MaxExpected}. 4-bit unsigned. */
  private static final int[][] CASES = {
      // 기본
      { 3,  5,  3,  5},
      { 5,  3,  3,  5},   // 대칭
      { 0, 15,  0, 15},
      {15,  0,  0, 15},
      // 동등
      { 7,  7,  7,  7},
      { 0,  0,  0,  0},
      // unsigned 경계 (signed로 해석하면 8 = -8 이라 결과가 뒤집힘)
      { 8,  4,  4,  8},   // unsigned: 8 > 4 → MIN=4 MAX=8
      {15,  1,  1, 15},   // unsigned: 15 > 1
      {10, 12, 10, 12},
  };

  private MinMaxTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 min/max 동시 출력 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — A/B 셋팅 + propagate + MIN/MAX 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " minmax cases");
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
      int a = row[0], b = row[1], expMin = row[2], expMax = row[3];
      SimulateMain.setPin(state, "A", a);
      SimulateMain.setPin(state, "B", b);
      SimulateMain.propagate(state);
      assertEquals(expMin, SimulateMain.readPin(state, "MIN"), "MIN A=" + a + " B=" + b);
      assertEquals(expMax, SimulateMain.readPin(state, "MAX"), "MAX A=" + a + " B=" + b);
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
