package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D 완성 — 3페이즈 image→Hough 직선검출 단일 회로 end-to-end 검증.
 *
 * <p>phase_fsm 자동 전환: EDGE(0, ROM→sobel→edge_RAM) → VOTE(1, interior 게이트 투표→acc_RAM)
 * → SCAN(2, acc 스캔 argmax) → DONE(3). 클럭만 돌리면 image에서 직선이 검출돼 det_theta/det_rho 출력.
 * 검출값이 numpy 오라클(인회로 Sobel 엣지 → Hough → 동일 스캔순서 argmax)과 일치하는지 확인.
 *
 * <p>★순수 게이트만으로 image→edge→vote→scan→직선(θ,ρ) 전 과정. 기대 SSOT: {@code hough_ref.py --full}.
 * 회로: {@code examples/cv/d_hough.json}.
 */
public final class FullHoughTest {
  private static final String JSON_PATH = "examples/cv/d_hough.json";
  private static final int MAX_TICKS = 6000;   // EDGE 74 + VOTE ~2212 + SCAN 2160 여유
  private static final int DONE_PHASE = 3;
  private static final int DET_THETA = 167;
  private static final int DET_RHO = 124;
  private static final int MAX_VAL = 7;

  private FullHoughTest() {}

  /** 본체 — 리셋 → 클럭으로 EDGE→VOTE→SCAN→DONE 자동 진행 → 검출(θ,ρ) 대조 → PASS. */
  public static int run(String[] args) throws Exception {
    // 0. 회로 경로 (기본 d_hough; D5 viz 회로 회귀에 args[0]=d_hough_viz.json 전달 가능)
    String path = args.length > 0 ? args[0] : JSON_PATH;
    // 1. 빌드 + 리셋
    CircuitState st = setupAndReset(path);
    // 2. DONE까지 클럭 (image → 검출 전 과정 자동)
    int ticks = runToDone(st);
    // 3. 검출 (theta, rho, max) == 오라클
    assertEquals(DET_THETA, SimulateMain.readPin(st, "det_theta"), "det_theta");
    assertEquals(DET_RHO, SimulateMain.readPin(st, "det_rho"), "det_rho");
    assertEquals(MAX_VAL, SimulateMain.readPin(st, "max_val"), "max_val");
    System.out.println("PASS - " + path + ": " + ticks + "틱에 image→검출 (theta=" + DET_THETA + ", rho=" + DET_RHO + "), votes=" + MAX_VAL + " (순수 게이트 Hough)");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setupAndReset(String jsonPath) throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(jsonPath);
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
