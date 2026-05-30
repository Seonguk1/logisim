package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / 통합 STEP A — EDGE→VOTE 2페이즈 end-to-end 검증.
 *
 * <p>phase_fsm 자동 전환: phase0=EDGE(ROM→line_buffer→sobel→임계→edge_RAM 굽기),
 * phase1=VOTE(edge_RAM 스캔, interior 게이트로 경계 garbage 무시, rho_datapath→acc_RAM 투표),
 * phase2=DONE. 클럭만 돌리면 edge_done(escan carry)→VOTE, vote_done(vpix carry)→DONE 자동.
 * 완료 후 rb=1·rb_addr로 acc_RAM readback → numpy Hough(내부 엣지)와 대조.
 *
 * <p>검증 의도: edge_RAM 다리(EDGE 쓰기→VOTE 읽기) + interior 게이트 + 페이즈 자동 전환이
 * 통합되어 올바른 누적공간을 만드는가. 기대 SSOT: {@code hough_ref.py --edgevote}.
 * 회로: {@code examples/cv/d_edge_vote.json}.
 */
public final class EdgeVoteTest {
  private static final String JSON_PATH = "examples/cv/d_edge_vote.json";
  private static final int MAX_TICKS = 3000;   // EDGE 74 + VOTE ~2212 여유
  private static final int DONE_PHASE = 2;
  /** {flat_addr, expected_count} — peak / θ=0 / empty. hough_ref.py --edgevote 오라클. */
  private static final int[][] RB = {{171132, 7}, {130, 6}, {0, 0}};

  private EdgeVoteTest() {}

  /** 본체 — 리셋 → 클럭으로 EDGE→VOTE 자동 진행 → acc readback 대조 → PASS. */
  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 리셋
    CircuitState st = setupAndReset();
    // 2. DONE 페이즈까지 클럭 (FSM 자동 EDGE→VOTE→DONE)
    int ticks = runToDone(st);
    // 3. rb readback으로 누적 셀 == 오라클
    int n = verifyReadback(st);
    System.out.println("PASS - STEP A EDGE→VOTE: " + ticks + "틱에 DONE 도달, readback " + n + " 셀 == numpy Hough(내부엣지, peak=7)");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setupAndReset() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit("main"));
    SimulateMain.setPin(st, "rb", 0);
    SimulateMain.setPin(st, "rb_addr", 0);
    SimulateMain.setPin(st, "rst", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "rst", 0);
    SimulateMain.propagate(st);
    return st;
  }

  private static int runToDone(CircuitState st) {
    for (int k = 1; k <= MAX_TICKS; k++) {
      pulse(st);
      if (SimulateMain.readPin(st, "phase") == DONE_PHASE) return k;
    }
    throw new AssertionError("FAIL: DONE 미도달 (" + MAX_TICKS + "틱), phase=" + SimulateMain.readPin(st, "phase"));
  }

  private static int verifyReadback(CircuitState st) {
    SimulateMain.setPin(st, "rb", 1);
    for (int[] t : RB) {
      SimulateMain.setPin(st, "rb_addr", t[0]);
      SimulateMain.propagate(st);
      assertEquals(t[1], SimulateMain.readPin(st, "dout"), "acc flat=" + t[0]);
    }
    return RB.length;
  }

  private static void pulse(CircuitState st) {
    SimulateMain.setPin(st, "tick", 0);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "tick", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "tick", 0);
    SimulateMain.propagate(st);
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
