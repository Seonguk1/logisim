package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 8-bit 임계처리 커널 단위 테스트 (Stage B per-channel).
 *
 * <p>의도 고정: 4-bit threshold_kernel과 동일한 로직을 8-bit 폭으로 확장.
 * out = (pix &gt; T) ? 255 : 0. unsigned 비교 — 4-bit 픽셀 대신 RGB 채널의
 * 8-bit 값에 직접 적용 가능 → 컬러 데모에서 R/G/B 각 채널에 인스턴스화.
 *
 * <p>회로: {@code examples/cv/threshold_kernel_8bit.json}.
 */
public final class ThresholdKernel8bitTest {
  private static final String JSON_PATH = "examples/cv/threshold_kernel_8bit.json";
  private static final String CIRCUIT_NAME = "threshold_kernel_8bit";

  /** {pix, T, expected}. */
  private static final int[][] CASES = {
      // strict > (equal은 false)
      {0,   0,   0},
      {128, 128, 0},
      {255, 255, 0},
      // 일반
      {1,   0,   255},
      {129, 128, 255},
      {255, 0,   255},
      {255, 254, 255},
      // 임계 아래
      {50,  100, 0},
      {127, 128, 0},
      // unsigned 보장 — signed라면 음수로 해석되어 결과 뒤집힘
      {200, 100, 255}, // unsigned: 200 > 100. signed: -56 > 100? false
      {255, 127, 255}, // unsigned: 255 > 127. signed: -1 > 127? false
      {128, 127, 255}, // unsigned: 128 > 127. signed: -128 > 127? false
      {127, 128, 0},   // unsigned: 127 > 128? false
  };

  private ThresholdKernel8bitTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();
    // 2. CASES 전부 검증
    verifyAllCases(state);
    // 3. PASS 보고
    System.out.println("PASS - " + CASES.length + " threshold_8bit cases");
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
