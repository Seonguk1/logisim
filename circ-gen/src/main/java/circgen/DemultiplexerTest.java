package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Demultiplexer 단위 테스트 (select=2, n=4 outputs, data width=4).
 *
 * <p>의도 고정: In의 값이 Sel이 지정한 Out{Sel}에만 그대로 전달되고, 나머지 출력은
 * 0(DISABLED_ZERO 기본). select_bits attr 따라 output port 수 동적 (Mux 반대 방향).
 * ATTR_ENABLE은 builder가 false 강제 — En 포트 비활성으로 정적 포트 매핑 유지.
 *
 * <p>회로: {@code examples/test_demultiplexer_basic.json}.
 */
public final class DemultiplexerTest {
  private static final String JSON_PATH = "examples/test_demultiplexer_basic.json";
  private static final String CIRCUIT_NAME = "main";
  private static final String[] OUT_PINS = {"O0", "O1", "O2", "O3"};

  /** 케이스 = {Sel, In, expected Out0..Out3}. */
  private static final int[][] CASES = {
      // 각 Sel 위치 — 해당 Out 만 In 값, 나머지 0
      {0,  5,    5, 0, 0, 0},
      {1, 10,    0, 10, 0, 0},
      {2, 15,    0, 0, 15, 0},
      {3,  7,    0, 0, 0, 7},
      // 0 입력 — 모든 출력 0
      {0,  0,    0, 0, 0, 0},
      {2,  0,    0, 0, 0, 0},
      // 단일 비트값
      {1,  1,    0, 1, 0, 0},
      {3, 12,    0, 0, 0, 12},
  };

  private DemultiplexerTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 Sel/In 라우팅 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — Sel/In 셋팅 + propagate + O0..O3 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " demultiplexer cases (select=2)");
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
      int sel = row[0], in = row[1];
      SimulateMain.setPin(state, "SEL", sel);
      SimulateMain.setPin(state, "IN", in);
      SimulateMain.propagate(state);
      for (int i = 0; i < OUT_PINS.length; i++) {
        int exp = row[2 + i];
        int got = SimulateMain.readPin(state, OUT_PINS[i]);
        assertEquals(exp, got, OUT_PINS[i] + " Sel=" + sel + " In=" + in);
      }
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
