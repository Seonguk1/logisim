package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / D4b — vote→scan→argmax 통합 검출 end-to-end 검증.
 *
 * <p>외부 mode로 페이즈 전환: mode=0 투표(D3b) → 카운터/argmax만 rst(acc_RAM 유지) → mode=1 스캔.
 * 스캔이 (theta_s, rho_s+rho_min) 누적공간을 훑어 running-max로 peak를 찾고 max_addr를 Splitter로
 * det_theta/det_rho로 분해. 검출값이 numpy 오라클(동일 스캔순서 running-max)과 일치하는지 확인.
 *
 * <p>기대 SSOT: {@code hough_ref.py --detect "2,3;3,3;4,3;5,3" --img 8}.
 * 회로: {@code examples/cv/d4_detect.json}. (rst가 acc_RAM은 안 지움 — Reset 미배선이라 투표 결과 유지.)
 */
public final class D4bDetectTest {
  private static final String JSON_PATH = "examples/cv/d4_detect.json";
  private static final int VOTE_TICKS = 780;
  private static final int SCAN_TICKS = 1980;
  private static final int DET_THETA = 78;
  private static final int DET_RHO = 130;
  private static final int MAX_VAL = 4;

  private D4bDetectTest() {}

  /** 본체 — 리셋 → 투표(mode0) → 카운터 리셋 → 스캔(mode1) → 검출값 대조 → PASS. */
  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 초기 리셋
    CircuitState st = setup();
    resetCounters(st, /*mode*/ 0);
    // 2. 투표 페이즈 (mode=0): edge_ROM → acc_RAM 누적
    SimulateMain.setPin(st, "mode", 0);
    pulseN(st, VOTE_TICKS);
    // 3. 카운터·argmax 리셋(acc_RAM 유지) 후 스캔 페이즈 (mode=1): 누적공간 argmax
    resetCounters(st, /*mode*/ 0);
    SimulateMain.setPin(st, "mode", 1);
    SimulateMain.propagate(st);
    pulseN(st, SCAN_TICKS);
    // 4. 검출 (theta, rho, max) == 오라클
    assertEquals(DET_THETA, SimulateMain.readPin(st, "det_theta"), "det_theta");
    assertEquals(DET_RHO, SimulateMain.readPin(st, "det_rho"), "det_rho");
    assertEquals(MAX_VAL, SimulateMain.readPin(st, "max_val"), "max_val");
    System.out.println("PASS - D4b vote→scan→argmax: 검출 (theta=" + DET_THETA + ", rho=" + DET_RHO + "), votes=" + MAX_VAL);
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit("main"));
  }

  private static void resetCounters(CircuitState st, int mode) {
    SimulateMain.setPin(st, "mode", mode);
    SimulateMain.setPin(st, "rst", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "rst", 0);
    SimulateMain.propagate(st);
  }

  private static void pulseN(CircuitState st, int n) {
    for (int k = 0; k < n; k++) {
      SimulateMain.setPin(st, "tick", 0);
      SimulateMain.propagate(st);
      SimulateMain.setPin(st, "tick", 1);
      SimulateMain.propagate(st);
      SimulateMain.setPin(st, "tick", 0);
      SimulateMain.propagate(st);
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
