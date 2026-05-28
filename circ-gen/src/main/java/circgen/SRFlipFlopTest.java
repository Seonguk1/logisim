package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * SRFlipFlop 단위 테스트 — SR 진리표 (rising edge).
 *
 * <p>의도 고정: 00:hold, 01:reset(Q=0), 10:set(Q=1). S=R=1(invalid)은 Logisim 구현 의존이라
 * 테스트에서 제외. 7포트 정적 (S/R/Clk/Q/Qn/Reset/Preset), 전부 1비트. JK와 동일 패턴
 * (numInputs=2 → Clk=2).
 *
 * <p>회로: {@code examples/test_srff_basic.json}.
 */
public final class SRFlipFlopTest {
  private static final String JSON_PATH = "examples/test_srff_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 펄스 케이스 = {S, R, expected Q after pulse}. 초기 Q=0. S=R=1 (invalid) 제외. */
  private static final int[][] PULSES = {
      {0, 0, 0},   // hold (Q=0)
      {1, 0, 1},   // set
      {0, 0, 1},   // hold (Q=1)
      {0, 1, 0},   // reset
      {0, 0, 0},   // hold (Q=0)
      {1, 0, 1},   // set
      {0, 1, 0},   // reset
      {1, 0, 1},   // set
      {0, 1, 0},   // reset
  };

  private SRFlipFlopTest() {}

  /** 테스트 본체 — 빌드 → 리셋 → SR 진리표 펄스 시퀀스 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. Reset 펄스 → 초기 Q=0 (UNKNOWN-init 함정 차단)
    reset(state);
    assertQ(state, 0, "after reset");

    // 3. SR 진리표 펄스 시퀀스 검증
    verifyAllPulses(state);

    System.out.println("PASS - " + PULSES.length + " srff pulses");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  private static void reset(CircuitState state) {
    SimulateMain.setPin(state, "S", 0);
    SimulateMain.setPin(state, "R", 0);
    SimulateMain.setPin(state, "CLK", 0);
    SimulateMain.setPin(state, "RST", 1);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "RST", 0);
    SimulateMain.propagate(state);
  }

  private static void verifyAllPulses(CircuitState state) {
    for (int i = 0; i < PULSES.length; i++) {
      int s = PULSES[i][0], r = PULSES[i][1], expQ = PULSES[i][2];
      pulse(state, s, r);
      assertQ(state, expQ, "pulse #" + i + " S=" + s + " R=" + r);
    }
  }

  /** S/R 셋팅 + Clk 0→1 rising edge 1회. */
  private static void pulse(CircuitState state, int s, int r) {
    SimulateMain.setPin(state, "S", s);
    SimulateMain.setPin(state, "R", r);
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
