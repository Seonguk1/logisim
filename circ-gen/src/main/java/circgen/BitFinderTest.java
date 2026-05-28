package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * BitFinder 단위 테스트 (in_width=4, type=low1 — lowest set bit).
 *
 * <p>의도 고정: In 워드에서 type 지정 비트(여기선 '1' 가장 낮은 위치) 검색.
 * Present=1 iff 매치 존재, Index=첫 매치 비트 인덱스. 정적 3-port + StdAttr.WIDTH +
 * type attr (low1/high1/low0/high0).
 *
 * <p>회로: {@code examples/test_bit_finder_basic.json}.
 */
public final class BitFinderTest {
  private static final String JSON_PATH = "examples/test_bit_finder_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {In, expected Present, expected Index}. type=low1. */
  private static final int[][] CASES = {
      // 0 입력 — 매치 없음
      { 0, 0, 0},
      // 단일 비트
      { 1, 1, 0},   // 0b0001 → idx 0
      { 2, 1, 1},   // 0b0010 → idx 1
      { 4, 1, 2},   // 0b0100 → idx 2
      { 8, 1, 3},   // 0b1000 → idx 3
      // 다중 비트 — lowest 우선
      { 6, 1, 1},   // 0b0110 → idx 1
      {10, 1, 1},   // 0b1010 → idx 1
      {12, 1, 2},   // 0b1100 → idx 2
      {15, 1, 0},   // 0b1111 → idx 0
      // MSB만
      { 9, 1, 0},   // 0b1001 → idx 0
  };

  private BitFinderTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 Present/Index 비교. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — IN 셋팅 + propagate + PRES/IDX 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " bit_finder cases (type=low1)");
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
      int in = row[0], expPres = row[1], expIdx = row[2];
      SimulateMain.setPin(state, "IN", in);
      SimulateMain.propagate(state);
      assertEquals(expPres, SimulateMain.readPin(state, "PRES"), "PRES IN=" + in);
      assertEquals(expIdx,  SimulateMain.readPin(state, "IDX"),  "IDX  IN=" + in);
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
