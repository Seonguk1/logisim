package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / D3b — 제어(D3a) + 투표 데이터패스(D1 rho_datapath + D2 acc_RAM) 통합 end-to-end 검증.
 *
 * <p>8×8 edge_ROM(엣지 4점 collinear y=3)을 한 패스 투표(run=1,rb=0, TOTAL_TICKS) →
 * readback(run=0,rb=1)으로 rb_addr 직접 주소해 dout(셀 카운트)을 읽어 numpy Hough와 대조.
 * 검증: peak 셀(count=4, 4점 공선) / θ=0 셀(count=1) / 미투표 셀(count=0).
 * 제어 정확성은 D3a(lockstep), 누적은 D2(1틱 RMW)에서 각각 검증됨 — 여기선 둘의 통합.
 *
 * <p>기대값 SSOT: {@code hough_ref.py --edges "2,3;3,3;4,3;5,3" --img 8} 오라클.
 * 회로: {@code examples/cv/d3_vote.json}.
 */
public final class D3bVoteTest {
  private static final String JSON_PATH = "examples/cv/d3_vote.json";
  private static final int TOTAL_TICKS = 780;
  /** {flat_addr, expected_count} — peak / θ=0 / empty. hough_ref.py 오라클. */
  private static final int[][] RB = {{80002, 4}, {129, 1}, {0, 0}};

  private D3bVoteTest() {}

  /** 본체 — 리셋 → 한 패스 투표 → readback으로 누적 셀 대조 → PASS. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 리셋
    CircuitState state = setupAndReset();
    // 2. 한 패스 투표 (run=1, rb=0)
    votePass(state);
    // 3. readback(run=0, rb=1)으로 누적 셀 == 오라클 검증
    int n = verifyReadback(state);
    // 4. PASS 보고
    System.out.println("PASS - D3b 통합 투표: " + TOTAL_TICKS + " ticks, readback " + n + " cells == numpy Hough (peak=4)");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setupAndReset() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit("main"));
    SimulateMain.setPin(st, "run", 0);
    SimulateMain.setPin(st, "rb", 0);
    SimulateMain.setPin(st, "rb_addr", 0);
    SimulateMain.setPin(st, "rst", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "rst", 0);
    SimulateMain.propagate(st);
    return st;
  }

  private static void votePass(CircuitState st) {
    SimulateMain.setPin(st, "run", 1);
    SimulateMain.setPin(st, "rb", 0);
    for (int k = 0; k < TOTAL_TICKS; k++) {
      pulse(st);
    }
  }

  private static int verifyReadback(CircuitState st) {
    SimulateMain.setPin(st, "run", 0);   // 투표 중단(쓰기 금지) + 카운터 동결
    SimulateMain.setPin(st, "rb", 1);    // acc_addr = rb_addr
    for (int[] t : RB) {
      SimulateMain.setPin(st, "rb_addr", t[0]);
      SimulateMain.propagate(st);        // async read — 클럭 불필요
      assertEquals(t[1], SimulateMain.readPin(st, "dout"), "cell flat=" + t[0]);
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
