package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * JKFlipFlop 단위 테스트 — JK 진리표 (rising edge).
 *
 * <p>의도 고정: 00:hold, 01:reset(Q=0), 10:set(Q=1), 11:toggle. 7포트 정적
 * (J/K/Clk/Q/Qn/Reset/Preset), 전부 1비트. AbstractFlipFlop의 numInputs=2 패턴이라
 * Clk가 인덱스 2로 밀린 게 핵심 (DFF/TFF의 Clk=1과 다름).
 *
 * <p>회로: {@code examples/test_jkff_basic.json}.
 */
public final class JKFlipFlopTest {
  private static final String JSON_PATH = "examples/test_jkff_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 펄스 케이스 = {J, K, expected Q after pulse}. 초기 Q=0. */
  private static final int[][] PULSES = {
      {0, 0, 0},   // hold (Q=0)
      {1, 0, 1},   // set
      {0, 0, 1},   // hold (Q=1)
      {0, 1, 0},   // reset
      {1, 1, 1},   // toggle (0→1)
      {1, 1, 0},   // toggle (1→0)
      {1, 0, 1},   // set
      {0, 1, 0},   // reset
      {1, 1, 1},   // toggle
      {0, 0, 1},   // hold (Q=1)
  };

  private JKFlipFlopTest() {}

  /** 테스트 본체 — 빌드 → 리셋 → JK 진리표 펄스 시퀀스 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. Reset 펄스 → 초기 Q=0 (UNKNOWN-init 함정 차단)
    reset(state);
    assertQ(state, 0, "after reset");

    // 3. JK 진리표 펄스 시퀀스 검증
    verifyAllPulses(state);

    System.out.println("PASS - " + PULSES.length + " jkff pulses");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  private static void reset(CircuitState state) {
    SimulateMain.setPin(state, "J", 0);
    SimulateMain.setPin(state, "K", 0);
    SimulateMain.setPin(state, "CLK", 0);
    SimulateMain.setPin(state, "RST", 1);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "RST", 0);
    SimulateMain.propagate(state);
  }

  private static void verifyAllPulses(CircuitState state) {
    for (int i = 0; i < PULSES.length; i++) {
      int j = PULSES[i][0], k = PULSES[i][1], expQ = PULSES[i][2];
      pulse(state, j, k);
      assertQ(state, expQ, "pulse #" + i + " J=" + j + " K=" + k);
    }
  }

  /** J/K 셋팅 + Clk 0→1 rising edge 1회. */
  private static void pulse(CircuitState state, int j, int k) {
    SimulateMain.setPin(state, "J", j);
    SimulateMain.setPin(state, "K", k);
    SimulateMain.setPin(state, "CLK", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "CLK", 1);
    SimulateMain.propagate(state);
  }

  /** Q == expQ AND Qn == ~expQ 동시 검증. */
  private static void assertQ(CircuitState state, int expQ, String msg) {
    assertEquals(expQ,     SimulateMain.readPin(state, "Q"),  "Q  " + msg);
    assertEquals(1 - expQ, SimulateMain.readPin(state, "QN"), "QN " + msg);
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
