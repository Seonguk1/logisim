package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * RGB → grayscale 커널 단위 테스트 (정식 luminance 가중합).
 *
 * <p>의도 고정: 24-bit RGB888 픽셀 (bits[23:16]=R, [15:8]=G, [7:0]=B) 입력 →
 * ITU-R BT.601 근사 luminance 8비트 고정소수점:
 * <pre>
 *   gray = (77*R + 150*G + 29*B) &gt;&gt; 8
 *   out  = (gray&lt;&lt;16) | (gray&lt;&lt;8) | gray
 * </pre>
 * 정수 가중치 77/150/29는 0.299/0.587/0.114를 256 스케일한 값. 합 = 256이라
 * R=G=B=255면 결과 정확히 255. 회색 입력 시 동일 회색 출력 (identity 보장).
 *
 * <p>구현: 3 Multiplier + Splitter(Out+Cout→16비트 product) + 2 Adder + Shifter
 * + BitSelector — Logisim 부품 적극 활용. 부동소수점 불필요(고정소수점만).
 *
 * <p>회로: {@code examples/cv/rgb_to_gray_kernel.json}.
 */
public final class RgbToGrayKernelTest {
  private static final String JSON_PATH = "examples/cv/rgb_to_gray_kernel.json";
  private static final String CIRCUIT_NAME = "rgb_to_gray_kernel";

  /** {pix(24-bit RGB), expected out(24-bit luminance grayscale)}. */
  private static final int[][] CASES = {
      {0x000000, 0x000000},          // 검정 → 0
      {0xFFFFFF, 0xFFFFFF},          // 흰색 → 255 (가중치 합이 정확히 256이라 손실 없음)
      {0xFF0000, 0x4C4C4C},          // 순수 빨강: 77*255=19635 >>8=76=0x4C
      {0x00FF00, 0x959595},          // 순수 초록: 150*255=38250 >>8=149=0x95
      {0x0000FF, 0x1C1C1C},          // 순수 파랑: 29*255=7395 >>8=28=0x1C
      {0x808080, 0x808080},          // 회색 입력 → identity (R=G=B=128 → 256*128>>8=128)
      {0xC86432, 0x7C7C7C},          // R=200,G=100,B=50: 15400+15000+1450=31850 >>8=124=0x7C
      {0x123456, 0x2D2D2D},          // R=18,G=52,B=86: 1386+7800+2494=11680 >>8=45=0x2D
  };

  private RgbToGrayKernelTest() {}

  /** 본체 — 빌드 → CASES 전부 검증 → PASS 보고. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비 (재사용)
    CircuitState state = setup();
    // 2. 모든 케이스 검증 — 픽셀 주입 → propagate → 출력 확인
    verifyAllCases(state);
    // 3. PASS 보고
    System.out.println("PASS - " + CASES.length + " rgb_to_gray cases (luminance 77/150/29)");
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
      int pix = row[0], exp = row[1];
      SimulateMain.setPin(state, "pix", pix);
      SimulateMain.propagate(state);
      int got = SimulateMain.readPin(state, "out");
      assertEquals(exp, got, hex24(pix));
    }
  }

  private static String hex24(int v) {
    return String.format("0x%06X", v & 0xFFFFFF);
  }

  private static void assertEquals(int expected, int actual, String msg) {
    if (expected != actual) {
      throw new AssertionError("FAIL [pix=" + msg + "] expected="
          + hex24(expected) + " got=" + hex24(actual));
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
