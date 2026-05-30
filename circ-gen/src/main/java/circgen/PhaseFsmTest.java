package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / 페이즈 자동 FSM 검증 (분리).
 *
 * <p>EDGE(0)→VOTE(1)→SCAN(2)→DONE(3) 자동 전환: 현재 페이즈의 done 신호가 뜰 때만 advance.
 * 검증 의도: 순서대로 전환 / done 없으면 조기 전환 안 함 / DONE에서 정지(In3=0).
 * 통합 시 done은 각 단계 카운터 Carry에 연결. 회로: {@code examples/cv/phase_fsm.json}.
 */
public final class PhaseFsmTest {
  private static final String JSON_PATH = "examples/cv/phase_fsm.json";

  private PhaseFsmTest() {}

  /** 본체 — 리셋 → done 신호로 페이즈 전환·정지·비조기 검증 → PASS. */
  public static int run(String[] args) throws Exception {
    CircuitState st = setupAndReset();
    // 시작: EDGE(0)
    assertPhase(st, 0, "init");
    // done 안 뜨면 머무름 (조기 전환 없음)
    step(st, 0, 0, 0);
    assertPhase(st, 0, "EDGE 대기");
    // edge_done → VOTE(1)
    step(st, 1, 0, 0);
    assertPhase(st, 1, "→VOTE");
    // VOTE 대기
    step(st, 0, 0, 0);
    assertPhase(st, 1, "VOTE 대기");
    // vote_done → SCAN(2)
    step(st, 0, 1, 0);
    assertPhase(st, 2, "→SCAN");
    // scan_done → DONE(3)
    step(st, 0, 0, 1);
    assertPhase(st, 3, "→DONE");
    // DONE 정지 (모든 done=1이어도 머무름)
    step(st, 1, 1, 1);
    assertPhase(st, 3, "DONE 정지");
    System.out.println("PASS - phase FSM: EDGE→VOTE→SCAN→DONE 자동 전환 + 비조기 + 정지");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setupAndReset() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit("phase_fsm"));
    driveDone(st, 0, 0, 0);
    SimulateMain.setPin(st, "rst", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "rst", 0);
    SimulateMain.propagate(st);
    return st;
  }

  /** done 신호 세팅 후 한 틱. */
  private static void step(CircuitState st, int edge, int vote, int scan) {
    driveDone(st, edge, vote, scan);
    SimulateMain.propagate(st);
    pulse(st);
  }

  private static void driveDone(CircuitState st, int edge, int vote, int scan) {
    SimulateMain.setPin(st, "edge_done", edge);
    SimulateMain.setPin(st, "vote_done", vote);
    SimulateMain.setPin(st, "scan_done", scan);
  }

  private static void pulse(CircuitState st) {
    SimulateMain.setPin(st, "tick", 0);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "tick", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "tick", 0);
    SimulateMain.propagate(st);
  }

  private static void assertPhase(CircuitState st, int expected, String msg) {
    int got = SimulateMain.readPin(st, "phase");
    if (got != expected) {
      throw new AssertionError("FAIL [" + msg + "] phase expected=" + expected + " got=" + got);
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
