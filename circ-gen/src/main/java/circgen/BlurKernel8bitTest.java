package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 8-bit 3×3 박스 블러 커널 단위 테스트 (Stage B per-channel).
 *
 * <p>의도 고정: 4-bit box_blur_kernel과 동일한 (sum / 8 + sat clamp) 패턴을 8-bit
 * 폭으로 확장. 9*255=2295 → 12-bit 누적 → &gt;&gt;3 → 최대 286 → 255 saturate.
 *
 * <p>RGB 컬러 데모에서 R/G/B 각 채널에 3 인스턴스화. line_buffer가 24-bit
 * 윈도우를 공급하면 각 채널을 split해서 따로 블러 적용.
 *
 * <p>회로: {@code examples/cv/box_blur_kernel_8bit.json}.
 */
public final class BlurKernel8bitTest {
  private static final String JSON_PATH = "examples/cv/box_blur_kernel_8bit.json";
  private static final String CIRCUIT_NAME = "box_blur_kernel_8bit";
  private static final String[] PIN_NAMES = {
      "p0","p1","p2","p3","p4","p5","p6","p7","p8"
  };

  /** {p0..p8, expected_pblur}. */
  private static final int[][] CASES = {
      // 균일: out = pix * 9 / 8
      {  0,  0,  0,  0,  0,  0,  0,  0,  0,    0},
      {255,255,255,255,255,255,255,255,255,  255}, // 9*255/8=286 → sat 255
      {128,128,128,128,128,128,128,128,128,  144}, // 9*128/8=144
      {100,100,100,100,100,100,100,100,100,  112}, // 9*100/8=112.5→112
      {200,200,200,200,200,200,200,200,200,  225}, // 1800/8=225
      {240,240,240,240,240,240,240,240,240,  255}, // 9*240/8=270 → sat 255

      // 단일 픽셀 — 나머지 0
      {255,  0,  0,  0,  0,  0,  0,  0,  0,   31}, // 255/8=31
      {  0,  0,  0,  0,  0,  0,  0,  0,255,   31},

      // 8개 max + 1개 작은 값 → 경계: 255와 254 사이
      {255,255,255,255,255,255,255,255,  0,  255}, // 8*255/8=255 정확
      {255,255,255,255,255,255,255,255,  1,  255}, // (8*255+1)/8 = 2041/8 = 255 (정확히 안 맞고 사실은 255.125→255)
  };

  private BlurKernel8bitTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();
    // 2. CASES 전부 검증
    verifyAllCases(state);
    // 3. PASS 보고
    System.out.println("PASS - " + CASES.length + " blur_8bit cases");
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
      drivePixels(state, row);
      SimulateMain.propagate(state);
      int exp = row[9];
      int got = SimulateMain.readPin(state, "pblur");
      assertEquals(exp, got, describe(row));
    }
  }

  private static void drivePixels(CircuitState state, int[] row) {
    for (int i = 0; i < PIN_NAMES.length; i++) {
      SimulateMain.setPin(state, PIN_NAMES[i], row[i]);
    }
  }

  private static String describe(int[] row) {
    StringBuilder sb = new StringBuilder("window=[");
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
