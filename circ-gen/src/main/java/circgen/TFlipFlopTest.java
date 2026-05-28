package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * TFlipFlop 단위 테스트 — T=0 유지, T=1 토글 (rising edge).
 *
 * <p>의도 고정: 6포트 정적(T/Clk/Q/Qn/Reset/Preset). DFF와 동일 인덱스 패턴, D 대신 T.
 * 시퀀스: Reset 펄스 → 초기 Q=0 → T값 셋팅 → Clk 0→1 펄스 → Q 변화 검증. Qn은 ~Q.
 *
 * <p>회로: {@code examples/test_tff_basic.json}.
 */
public final class TFlipFlopTest {
  private static final String JSON_PATH = "examples/test_tff_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 각 펄스 케이스 = {T, expected Q after pulse}. 초기 Q=0 (reset 후). */
  private static final int[][] PULSES = {
      {0, 0},   // T=0 → 유지(Q=0)
      {0, 0},   // 다시 0 → 유지
      {1, 1},   // T=1 → 토글(0→1)
      {0, 1},   // T=0 → 유지(Q=1)
      {1, 0},   // T=1 → 토글(1→0)
      {1, 1},   // T=1 → 토글(0→1)
      {1, 0},   // T=1 → 토글(1→0)
  };

  private TFlipFlopTest() {}

  /** 테스트 본체 — 빌드 → 리셋 → 펄스별 Q/Qn 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. Reset 펄스 → 초기 Q=0 (UNKNOWN-init 함정 차단)
    reset(state);
    assertQ(state, 0, "after reset");

    // 3. 각 펄스 시퀀스 검증 — T 셋팅 + Clk 펄스 + Q/Qn 비교
    verifyAllPulses(state);

    System.out.println("PASS - " + PULSES.length + " tff pulses");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  /** RST 한 사이클 펄스 → Q=0 초기화 (UNKNOWN-init 함정 차단). */
  private static void reset(CircuitState state) {
    SimulateMain.setPin(state, "T", 0);
    SimulateMain.setPin(state, "CLK", 0);
    SimulateMain.setPin(state, "RST", 1);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "RST", 0);
    SimulateMain.propagate(state);
  }

  private static void verifyAllPulses(CircuitState state) {
    for (int i = 0; i < PULSES.length; i++) {
      int t = PULSES[i][0], expQ = PULSES[i][1];
      pulse(state, t);
      assertQ(state, expQ, "pulse #" + i + " T=" + t);
    }
  }

  /** Q == expQ AND Qn == ~expQ 동시 검증. */
  private static void assertQ(CircuitState state, int expQ, String msg) {
    assertEquals(expQ,     SimulateMain.readPin(state, "Q"),  "Q  " + msg);
    assertEquals(1 - expQ, SimulateMain.readPin(state, "QN"), "QN " + msg);
  }

  /** T 셋팅 + Clk 0→1 rising edge 1회. */
  private static void pulse(CircuitState state, int t) {
    SimulateMain.setPin(state, "T", t);
    SimulateMain.setPin(state, "CLK", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "CLK", 1);
    SimulateMain.propagate(state);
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
