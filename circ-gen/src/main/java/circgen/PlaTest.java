package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * PLA 단위 테스트 — 임의 진리표(2-bit 인버터로 검증).
 *
 * <p>의도 고정: {@code table} attr (PlaTable compact 포맷)으로 진리표 정의 → 입력 인덱스
 * 가 출력 매핑. 포트는 정적 2개(In/Out)지만 폭은 {@code in_width}/{@code out_width}
 * attr (StdAttr.WIDTH 없음 — BitExtender 패턴). table 적용 시 in/out size 자동 도출.
 *
 * <p>회로: {@code examples/test_pla_basic.json}.
 */
public final class PlaTest {
  private static final String JSON_PATH = "examples/test_pla_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {In, expected Out}. 2-bit 인버터 진리표 (table = 00→11, 01→10, 10→01, 11→00). */
  private static final int[][] CASES = {
      {0, 3},   // 0b00 → 0b11
      {1, 2},   // 0b01 → 0b10
      {2, 1},   // 0b10 → 0b01
      {3, 0},   // 0b11 → 0b00
  };

  private PlaTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 진리표 lookup 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — IN 셋팅 + propagate + OUT 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " pla cases (2-bit inverter)");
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
      int in = row[0], expOut = row[1];
      SimulateMain.setPin(state, "IN", in);
      SimulateMain.propagate(state);
      assertEquals(expOut, SimulateMain.readPin(state, "OUT"), "OUT IN=" + in);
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
