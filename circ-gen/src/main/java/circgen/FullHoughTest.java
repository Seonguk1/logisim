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
  private static final int MAX_TICKS = 12000;  // R=8: CLEAR(3060)+EDGE 74+VOTE ~2212+SCAN(180×17=3060) 여유
  private static final int DONE_PHASE = 4;      // 5페이즈: 0=CLEAR,1=EDGE,2=VOTE,3=SCAN,4=DONE
  private static final int DET_THETA = 167;
  private static final int DET_RHO = 4;        // R=8: 절대 rho_idx (offset=7, 전체범위 SCAN이라 rho_min=0)
  private static final int MAX_VAL = 7;

  private FullHoughTest() {}

  /**
   * 본체 — 리셋 → 1회 검출 대조 → RST 재실행 → ★재실행도 동일 검출(CLEAR 검증).
   *
   * <p>인자(전부 선택): args[0]=회로 경로, [1]=det_theta, [2]=det_rho, [3]=max_val,
   * [4]=done_phase, [5]=max_ticks. 기본은 w=8/R=8 d_hough. 다른 크기(예: w=128) 검증에
   * {@code d_hough_128.json 0 190 126 4 450000}처럼 전달.
   */
  public static int run(String[] args) throws Exception {
    // 0. 회로 경로 + 기대 검출값(인자로 크기별 오버라이드)
    String path = args.length > 0 ? args[0] : JSON_PATH;
    int theta = args.length > 1 ? Integer.parseInt(args[1]) : DET_THETA;
    int rho = args.length > 2 ? Integer.parseInt(args[2]) : DET_RHO;
    int val = args.length > 3 ? Integer.parseInt(args[3]) : MAX_VAL;
    int done = args.length > 4 ? Integer.parseInt(args[4]) : DONE_PHASE;
    int maxt = args.length > 5 ? Integer.parseInt(args[5]) : MAX_TICKS;
    // 1. 빌드 + 리셋 → 1회차: 클럭으로 CLEAR→EDGE→VOTE→SCAN→DONE 자동 → 검출 대조
    CircuitState st = setupAndReset(path);
    int t1 = runToDone(st, done, maxt);
    assertDetect(st, "run1", theta, rho, val);
    // 2. RST 재실행 → 2회차도 동일 검출 (CLEAR가 누적공간을 비워야 통과; 없으면 표 2배로 FAIL)
    resetPulse(st);
    int t2 = runToDone(st, done, maxt);
    assertDetect(st, "run2", theta, rho, val);
    System.out.println("PASS - " + path + ": 재실행 OK (run1=" + t1 + "틱, run2=" + t2 + "틱, theta=" + theta + ", rho=" + rho + ", votes=" + val + ")");
    return 0;
  }

  // === 헬퍼 ===

  private static void assertDetect(CircuitState st, String label, int theta, int rho, int val) {
    assertEquals(theta, SimulateMain.readPin(st, "det_theta"), label + " det_theta");
    assertEquals(rho, SimulateMain.readPin(st, "det_rho"), label + " det_rho");
    assertEquals(val, SimulateMain.readPin(st, "max_val"), label + " max_val");
  }

  private static void resetPulse(CircuitState st) {
    SimulateMain.setPin(st, "rst", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "rst", 0);
    SimulateMain.propagate(st);
  }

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

  private static int runToDone(CircuitState st, int donePhase, int maxTicks) {
    for (int k = 1; k <= maxTicks; k++) {
      pulse(st);
      if (SimulateMain.readPin(st, "phase") == donePhase) return k;
    }
    throw new AssertionError("FAIL: DONE 미도달 (" + maxTicks + "틱), phase=" + SimulateMain.readPin(st, "phase"));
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
