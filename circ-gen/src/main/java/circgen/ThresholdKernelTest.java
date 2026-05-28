package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * A1 임계처리 커널 단위 테스트.
 *
 * <p>회로: {@code examples/cv/threshold_kernel.json}. 픽셀 {@code pix}와 임계 {@code T}에
 * 대해 {@code out = (pix > T) ? 15 : 0} 동작을 16개 케이스로 핀(strict >)·범위·엣지를 모두 확인.
 *
 * <p>Comparator unsigned 모드 → 픽셀 0..15 전 범위에서 부호 비트 함정 없음 보장.
 */
public final class ThresholdKernelTest {
  private static final String JSON_PATH = "examples/cv/threshold_kernel.json";
  private static final String CIRCUIT_NAME = "threshold_kernel";

  /** 케이스: {pix, T, expectedOut}. expectedOut = (pix > T) ? 15 : 0. */
  private static final int[][] CASES = {
      // strict > (equal 은 false)
      {0,  0,  0},
      {0,  8,  0},
      {8,  8,  0},
      {15, 15, 0},
      // 일반 케이스
      {1,  0,  15},
      {9,  8,  15},
      {15, 0,  15},
      {15, 14, 15},
      // 임계 아래
      {5,  8,  0},
      {7,  8,  0},
      // unsigned 보장 — signed로 해석하면 결과가 뒤집힐 케이스들
      {10, 5,  15}, // signed: -6 > 5? false. unsigned: 10 > 5? true → 15
      {15, 7,  15}, // signed: -1 > 7? false. unsigned: 15 > 7? true → 15
      {8,  7,  15}, // signed: -8 > 7? false. unsigned: 8 > 7? true → 15
      {4,  8,  0},  // signed: 4 > -8? true. unsigned: 4 > 8? false → 0
      {7,  15, 0},  // signed: 7 > -1? true. unsigned: 7 > 15? false → 0
      {0,  15, 0},
  };

  private ThresholdKernelTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 커널 회로 1회 빌드 + 상태 준비 (재사용)
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    CircuitState state = SimulateMain.newState(lf, circuit);
    // 2. 모든 케이스 검증 — pin set/propagate/read 사이클 반복
    verifyAllCases(state);
    System.out.println("PASS - " + CASES.length + " threshold cases");
    return 0;
  }

  // === 헬퍼 ===

  private static void verifyAllCases(CircuitState state) {
    for (int[] row : CASES) {
      int pix = row[0], t = row[1], exp = row[2];
      SimulateMain.setPin(state, "pix", pix);
      SimulateMain.setPin(state, "T", t);
      SimulateMain.propagate(state);
      int got = SimulateMain.readPin(state, "out");
      assertEquals(exp, got, "pix=" + pix + " T=" + t);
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
