package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / D2 — 단일 픽셀 scatter 누적 (1틱 RMW) 검증.
 *
 * <p>RAM read가 ASYNC임을 RamProbe로 실증 → 1틱 RMW(Din=Dout+1, W=run) 채택.
 * 단일 픽셀을 run=1로 계속 투표하면 theta_counter(0..179)가 매 틱 advance하며 각 θ-셀에 +1,
 * 한 바퀴 돌면 같은 셀을 재방문해 누적된다. 따라서 <b>투표 직전 dout = 완료한 스윕 수</b>:
 * <pre>
 *   tick k (run=1): theta = k mod 180,  dout(before vote) = k / 180 (=재방문 횟수)
 * </pre>
 * 스윕0(k 0..179)에선 dout=0, 스윕1(k 180..359)에선 dout=1 → RMW 누적(0→1→2) 확정.
 * acc_RAM 초기값 0은 RamProbe(미기록 셀=0)로 확인됨.
 *
 * <p>기대값 SSOT: {@code examples/cv/hough_ref.py --acc "63,40"} 오라클 (rho_idx 교차검증).
 * 회로: {@code examples/cv/d2_accum.json} (rho_datapath SUBCIRCUIT + acc_addr_pack + acc_RAM).
 */
public final class RhoAccumTest {
  private static final String JSON_PATH = "examples/cv/d2_accum.json";
  private static final String CIRCUIT_NAME = "main";
  private static final int N_THETA = 180;
  private static final int SWEEPS = 2;
  private static final int EX = 63;
  private static final int EY = 40;
  private static final int[] SAMPLE_THETA = {0, 45, 90, 135, 179};

  /** {theta, expected_rho_idx} — hough_ref.py --acc "63,40" 오라클. */
  private static final int[][] RHO_AT = {{0, 190}, {45, 199}, {90, 167}, {135, 110}, {179, 64}};

  private RhoAccumTest() {}

  /** 본체 — 리셋 → 2 스윕 투표하며 매 틱 검증 → PASS 보고. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 상태 + 리셋(theta=0, run=0)
    CircuitState state = setupAndReset();
    // 2. run=1로 SWEEPS 바퀴 투표하며 theta/rho_idx/dout 누적 검증
    int checks = sweepAndVerify(state);
    // 3. PASS 보고
    System.out.println("PASS - D2 1tick-RMW 누적: " + SWEEPS + " sweeps, " + checks + " checks (cell 0->1->2)");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setupAndReset() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT_NAME));
    SimulateMain.setPin(st, "ex", EX);
    SimulateMain.setPin(st, "ey", EY);
    SimulateMain.setPin(st, "run", 0);
    SimulateMain.setPin(st, "rst", 1);   // Counter 비동기 리셋 → theta=0
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "rst", 0);
    SimulateMain.setPin(st, "run", 1);
    SimulateMain.propagate(st);
    return st;
  }

  private static int sweepAndVerify(CircuitState st) {
    int checks = 0;
    for (int k = 0; k < N_THETA * SWEEPS; k++) {
      int theta = SimulateMain.readPin(st, "theta");
      int dout = SimulateMain.readPin(st, "dout");
      // theta는 매 틱 k mod 180
      assertEquals(k % N_THETA, theta, "theta @k=" + k);
      // 샘플 θ에서 dout(투표 전) = 완료 스윕 수 = k/180, 그리고 rho_idx = 오라클
      if (isSample(theta)) {
        assertEquals(k / N_THETA, dout, "dout(누적) @k=" + k + " theta=" + theta);
        assertEquals(expectedRho(theta), SimulateMain.readPin(st, "rho_idx"), "rho_idx @theta=" + theta);
        checks++;
      }
      pulse(st);  // 투표: cell += 1
    }
    return checks;
  }

  private static boolean isSample(int theta) {
    for (int s : SAMPLE_THETA) if (s == theta) return true;
    return false;
  }

  private static int expectedRho(int theta) {
    for (int[] r : RHO_AT) if (r[0] == theta) return r[1];
    throw new AssertionError("no oracle rho for theta=" + theta);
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
