package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * PriorityEncoder 단위 테스트 (select=2, n=4 inputs).
 *
 * <p>의도 고정: enabled 상태에서 In0..In3 중 가장 높은 인덱스의 TRUE 입력 → Out=index,
 * GS=1, EnOut=0. 모두 0이면 OUT=unknown(테스트 제외), GS=0, EnOut=1 (enable propagate).
 * disabled (EnIn=0) 시 DISABLED_ZERO 기본 → OUT=0, GS=0, EnOut=0.
 *
 * <p>C 단계 argmax 구현의 핵심 부품. 동적 포트 (select_bits attr에 따라 n=2^select 입력).
 *
 * <p>회로: {@code examples/test_pri_enc_basic.json}.
 */
public final class PriorityEncoderTest {
  private static final String JSON_PATH = "examples/test_pri_enc_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {EnIn, In0, In1, In2, In3 → Out, GS, EnOut}. 최소 1개 input=1 인 경우만 (OUT 명확). */
  private static final int[][] CASES = {
      // EnIn=1, 단일 input set — index가 Out
      {1, 1, 0, 0, 0,   0, 1, 0},
      {1, 0, 1, 0, 0,   1, 1, 0},
      {1, 0, 0, 1, 0,   2, 1, 0},
      {1, 0, 0, 0, 1,   3, 1, 0},
      // 다중 set — highest index wins (priority)
      {1, 1, 1, 0, 0,   1, 1, 0},
      {1, 1, 0, 1, 0,   2, 1, 0},
      {1, 1, 0, 0, 1,   3, 1, 0},
      {1, 1, 1, 1, 1,   3, 1, 0},
      {1, 0, 1, 0, 1,   3, 1, 0},
      {1, 1, 1, 1, 0,   2, 1, 0},
      // disabled — Out=0(DISABLED_ZERO), GS=0, EnOut=0
      {0, 1, 1, 1, 1,   0, 0, 0},
      {0, 0, 0, 0, 0,   0, 0, 0},
  };

  private PriorityEncoderTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 argmax 결과 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — 5핀 셋팅 + propagate + OUT/GS/EnOut 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " priority encoder cases (select=2)");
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
      int enIn = row[0];
      int[] ins = {row[1], row[2], row[3], row[4]};
      int expOut = row[5], expGs = row[6], expEnOut = row[7];
      SimulateMain.setPin(state, "EnIn", enIn);
      for (int i = 0; i < 4; i++) SimulateMain.setPin(state, "In" + i, ins[i]);
      SimulateMain.propagate(state);
      String desc = "EnIn=" + enIn + " In=[" + ins[0] + ins[1] + ins[2] + ins[3] + "]";
      assertEquals(expOut,   SimulateMain.readPin(state, "OUT"),   "OUT "   + desc);
      assertEquals(expGs,    SimulateMain.readPin(state, "GS"),    "GS "    + desc);
      assertEquals(expEnOut, SimulateMain.readPin(state, "EnOut"), "EnOut " + desc);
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
