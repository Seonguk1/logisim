package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * RGB → grayscale 커널 단위 테스트 (MVP G-only 근사).
 *
 * <p>의도 고정: 24-bit RGB888 픽셀 (bits[23:16]=R, [15:8]=G, [7:0]=B) 입력 →
 * 24-bit RGB 출력에 G 채널을 R/G/B 세 칸에 복제 → out = (G&lt;&lt;16)|(G&lt;&lt;8)|G.
 *
 * <p>왜 G 채널만? 시연용 MVP. 사람 눈의 luminance 응답에서 G 비중이 약 0.59로
 * 가장 크기 때문에 G-only 근사가 그럴듯해 보임. 정식 0.299R+0.587G+0.114B
 * 가중합은 Stage B에서 Multiplier 도입과 함께. 회로 2 Splitter로 끝나는 게
 * 핵심 이득 — [[feedback-logisim-builtins-first]].
 *
 * <p>회로: {@code examples/cv/rgb_to_gray_kernel.json}.
 */
public final class RgbToGrayKernelTest {
  private static final String JSON_PATH = "examples/cv/rgb_to_gray_kernel.json";
  private static final String CIRCUIT_NAME = "rgb_to_gray_kernel";

  /** {pix(24-bit RGB), expected out(24-bit, G replicated)}. */
  private static final int[][] CASES = {
      {0x000000, 0x000000},          // 모두 0
      {0xFFFFFF, 0xFFFFFF},          // 흰색
      {0xFF0000, 0x000000},          // 순수 빨강 → G=0
      {0x00FF00, 0xFFFFFF},          // 순수 초록 → G=255
      {0x0000FF, 0x000000},          // 순수 파랑 → G=0
      {0x808080, 0x808080},          // 회색 입력 → 회색 출력 (identity)
      {0xC86432, 0x646464},          // R=200,G=100,B=50 → G=100=0x64
      {0x123456, 0x343434},          // R=0x12,G=0x34,B=0x56 → G=0x34
  };

  private RgbToGrayKernelTest() {}

  /** 본체 — 빌드 → CASES 전부 검증 → PASS 보고. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비 (재사용)
    CircuitState state = setup();
    // 2. 모든 케이스 검증 — 픽셀 주입 → propagate → 출력 확인
    verifyAllCases(state);
    // 3. PASS 보고
    System.out.println("PASS - " + CASES.length + " rgb_to_gray cases (G-only approx)");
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
