package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * A2 3x3 박스 블러 커널 단위 테스트.
 *
 * <p>회로: {@code examples/cv/box_blur_kernel.json}. 9개 4-bit 픽셀 입력의 합을 8로 나누고
 * (>>3), 16 이상이면 15로 saturate, 아니면 low 4bit. 합 ≥ 128에서 saturate 켜짐.
 *
 * <p>입력 케이스는 합 산수와 클램프 경계를 모두 커버. SimulateMain 멀티비트 setPin에 의존.
 */
public final class BlurKernelTest {
  private static final String JSON_PATH = "examples/cv/box_blur_kernel.json";
  private static final String CIRCUIT_NAME = "box_blur_kernel";

  /**
   * 케이스 = {p0..p8 → expectedOut}. 마지막 원소가 기대값.
   * 식: sum = Σp_i ;  if sum ≥ 128 → 15  else → sum >> 3.
   */
  private static final int[][] CASES = {
      // 균질 입력
      { 0, 0, 0, 0, 0, 0, 0, 0, 0,    0},   // sum 0
      {15,15,15,15,15,15,15,15,15,   15},   // sum 135 → /8=16 sat→15
      // 한 픽셀만
      { 0, 0, 0, 0,15, 0, 0, 0, 0,    1},   // sum 15 → 1
      { 0, 0, 0, 0, 0, 0, 0, 0, 8,    1},   // sum 8 → 1
      // 4개 15 (sum=60 → 7)
      {15,15,15,15, 0, 0, 0, 0, 0,    7},
      // 8개 15 + 0 (sum=120 → 15, sat 미발동)
      {15,15,15,15,15,15,15,15, 0,   15},
      // sat 경계: sum=127 → 15 / sum=128 → sat → 15
      {15,15,15,15,15,15,15,15, 7,   15},   // sum 127 → 15 (정상)
      {15,15,15,15,15,15,15,15, 8,   15},   // sum 128 → sat → 15
      // 부분합
      { 8, 8, 8, 8, 8, 8, 8, 8, 8,    9},   // sum 72 → 9
      { 1, 2, 3, 4, 5, 6, 7, 8, 9,    5},   // sum 45 → 5
  };

  private BlurKernelTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 커널 회로 1회 빌드 + 상태 재사용
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    CircuitState state = SimulateMain.newState(lf, circuit);
    // 2. 모든 케이스 검증
    verifyAllCases(state);
    System.out.println("PASS - " + CASES.length + " blur kernel cases");
    return 0;
  }

  // === 헬퍼 ===

  private static void verifyAllCases(CircuitState state) {
    for (int[] row : CASES) {
      int expected = row[9];
      for (int i = 0; i < 9; i++) {
        SimulateMain.setPin(state, "p" + i, row[i]);
      }
      SimulateMain.propagate(state);
      int got = SimulateMain.readPin(state, "pblur");
      assertEquals(expected, got, describe(row));
    }
  }

  private static String describe(int[] row) {
    StringBuilder sb = new StringBuilder("p=[");
    for (int i = 0; i < 9; i++) {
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
