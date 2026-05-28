package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * A3 Sobel 엣지 검출 커널 단위 테스트.
 *
 * <p>의도 고정 — 3×3 윈도우(p0..p8, row-major: p0=좌상, p4=중앙, p8=우하) 위에
 * Sobel 연산:
 * <pre>
 *   Gx = (p2 + 2*p5 + p8) - (p0 + 2*p3 + p6)   [우측 - 좌측 컬럼]
 *   Gy = (p6 + 2*p7 + p8) - (p0 + 2*p1 + p2)   [하단 - 상단 행]
 *   out = (|Gx| + |Gy|) &gt;&gt; 3                  [4-bit grayscale, 자연 saturate]
 * </pre>
 *
 * <p>4-bit 입력(0..15) 기준 최대 |Gx|=|Gy|=60, sum 최대 120 → &gt;&gt;3 = 15 정확. 클램프 불필요.
 * 중요한 관찰: <b>중심 픽셀 p4는 Sobel 결과에 영향 없음</b> (case_center_only로 검증).
 *
 * <p>회로: {@code examples/cv/sobel_kernel.json}. 부품 준비 완료: BitExtender(4→7),
 * Adder 체인, MinMax+Subtractor로 |Gx|/|Gy|, Shifter, Splitter — 직접 D-FF·OR
 * 트리 만들지 않음([[feedback-logisim-builtins-first]]).
 */
public final class SobelKernelTest {
  private static final String JSON_PATH = "examples/cv/sobel_kernel.json";
  private static final String CIRCUIT_NAME = "sobel_kernel";
  private static final String[] PIN_NAMES = {
      "p0","p1","p2","p3","p4","p5","p6","p7","p8"
  };

  /** {p0..p8, expected_out}. 10 케이스 — 균일/엣지/대각/단일픽셀/중심 무관. */
  private static final int[][] CASES = {
      // 균일 — 그래디언트 없음
      { 0, 0, 0,  0, 0, 0,  0, 0, 0,   0},
      {15,15,15, 15,15,15, 15,15,15,   0},
      // 수평 엣지: 상단 0, 하단 15 → |Gy|=60, |Gx|=0, sum=60, >>3=7
      { 0, 0, 0,  0, 0, 0, 15,15,15,   7},
      // 수직 엣지: 좌측 0, 우측 15 → |Gx|=60, |Gy|=0, sum=60, >>3=7
      { 0, 0,15,  0, 0,15,  0, 0,15,   7},
      // 대각 (좌상 어두움, 우하 밝음): A=53,B=8,|Gx|=45 / D=53,C=8,|Gy|=45 / sum=90 >>3=11
      { 0, 0, 8,  0, 8,15,  8,15,15,  11},
      // 링 15, 중심 0 — A=B=60, C=D=60, sum=0 (중심은 무관, 외곽 균일이라 그래디언트 0)
      {15,15,15, 15, 0,15, 15,15,15,   0},
      // 단일 코너 픽셀 — 우하 p8=15만: A=15,B=0,|Gx|=15 / D=15,C=0,|Gy|=15 / sum=30 >>3=3
      { 0, 0, 0,  0, 0, 0,  0, 0,15,   3},
      // 단일 코너 픽셀 — 좌상 p0=15만: A=0,B=15 / C=15,D=0 / sum=30 >>3=3
      {15, 0, 0,  0, 0, 0,  0, 0, 0,   3},
      // 중심만 15 — Sobel 공식에 p4가 없음, 출력=0
      { 0, 0, 0,  0,15, 0,  0, 0, 0,   0},
      // 우상 코너 p2=15만: A=15,B=0,|Gx|=15 / C=15,D=0,|Gy|=15 / sum=30 >>3=3
      { 0, 0,15,  0, 0, 0,  0, 0, 0,   3},
  };

  private SobelKernelTest() {}

  /** 본체 — 빌드 → CASES 전부 검증 → PASS 보고. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비 (재사용)
    CircuitState state = setup();
    // 2. 모든 케이스 검증 — 9 픽셀 주입 → propagate → 출력 확인
    verifyAllCases(state);
    // 3. PASS 보고
    System.out.println("PASS - " + CASES.length + " sobel cases (|Gx|+|Gy|, >>3)");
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
      int got = SimulateMain.readPin(state, "out");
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
