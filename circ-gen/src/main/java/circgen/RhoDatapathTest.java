package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / D1 — Hough rho 데이터패스 단위 테스트.
 *
 * <p>의도 고정 — (ex, ey, theta) 입력 위에 고정소수점 Hough rho 인덱스 계산:
 * <pre>
 *   rho_scaled = ex*cos_q[theta] + ey*sin_q[theta]   [signed 곱+합, cos/sin은 PLA LUT, scale 2^K]
 *   rho_pix    = rho_scaled &gt;&gt; K                     [산술 우시프트 = floor]
 *   rho_idx    = rho_pix + offset                     [비음수 주소화]
 * </pre>
 *
 * <p>개발 스펙 R=128 / theta=180 / K=8: offset=+127, N_RHO=307, rho_idx 9-bit.
 * 기대값의 SSOT는 {@code examples/cv/hough_ref.py}의 numpy 오라클 (이 CASES는 그 출력 붙여넣기).
 * 경계 커버: rho=0(원점→127), max rho(306), min(0), 음수 rho_scaled(theta&gt;90, cos&lt;0).
 *
 * <p>회로: {@code examples/cv/rho_datapath.json} (hough_ref.py 생성). PLA(trig LUT) +
 * Multiplier×2(twosComplement) + Adder + Shifter(ar) + BitSelector — rgb_to_gray_kernel
 * 패턴(Out+Cout→Splitter 2W product) 차용([[feedback-logisim-builtins-first]]).
 */
public final class RhoDatapathTest {
  private static final String JSON_PATH = "examples/cv/rho_datapath.json";
  private static final String CIRCUIT_NAME = "rho_datapath";
  private static final String[] PIN_NAMES = {"ex", "ey", "theta"};

  /** {ex, ey, theta, expected_rho_idx}. 30 케이스 — hough_ref.py 오라클 출력. */
  private static final int[][] CASES = {
      {0, 0, 0, 127}, {0, 0, 45, 127}, {0, 0, 90, 127}, {0, 0, 135, 127}, {0, 0, 179, 127},
      {127, 0, 0, 254}, {127, 0, 45, 216}, {127, 0, 90, 127}, {127, 0, 135, 37}, {127, 0, 179, 0},
      {0, 127, 0, 127}, {0, 127, 45, 216}, {0, 127, 90, 254}, {0, 127, 135, 216}, {0, 127, 179, 128},
      {127, 127, 0, 254}, {127, 127, 45, 306}, {127, 127, 90, 254}, {127, 127, 135, 127}, {127, 127, 179, 1},
      {63, 63, 0, 190}, {63, 63, 45, 216}, {63, 63, 90, 190}, {63, 63, 135, 127}, {63, 63, 179, 64},
      {32, 96, 0, 159}, {32, 96, 45, 217}, {32, 96, 90, 223}, {32, 96, 135, 172}, {32, 96, 179, 96},
  };

  private RhoDatapathTest() {}

  /** 본체 — 빌드 → CASES 전부 검증 → PASS 보고. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();
    // 2. 모든 케이스 검증 — (ex,ey,theta) 주입 → propagate → rho_idx 확인
    verifyAllCases(state);
    // 3. PASS 보고
    System.out.println("PASS - " + CASES.length + " rho_datapath cases (ex*cos+ey*sin >>K +offset)");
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
      driveInputs(state, row);
      SimulateMain.propagate(state);
      int exp = row[3];
      int got = SimulateMain.readPin(state, "rho_idx");
      assertEquals(exp, got, describe(row));
    }
  }

  private static void driveInputs(CircuitState state, int[] row) {
    for (int i = 0; i < PIN_NAMES.length; i++) {
      SimulateMain.setPin(state, PIN_NAMES[i], row[i]);
    }
  }

  private static String describe(int[] row) {
    return "ex=" + row[0] + " ey=" + row[1] + " theta=" + row[2];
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
