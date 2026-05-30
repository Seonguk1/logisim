package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / D3a — 이중 루프 + 엣지 skip 제어 FSM 검증.
 *
 * <p>독립 참조 FSM(이 클래스)과 회로(d3_control.json)를 매 틱 lockstep 대조.
 * 규칙(run=1): is_edge=EDGE[pix]; acc_w=is_edge; θ는 엣지일 때만 0..179 카운트(En=is_edge),
 * 비엣지면 0 리셋(Reset=¬is_edge); pix는 비엣지면 매 틱, 엣지면 θ=179(th_carry)에서 advance.
 * 연속 엣지(7,8)는 θ가 179→0 자연 wrap. 한 픽셀 스윕=180틱, skip=1틱.
 *
 * <p>검증 의도: skip 1틱 / 엣지 180θ 스윕 / θ-리셋(¬is_edge) / θ-wrap→pix-advance /
 * 연속 엣지 자연 wrap. (조합루프 회피: θ.Reset이 th_carry 비의존.)
 * 누적 정확성은 D2(1틱 RMW)에서 검증됨 — D3a는 제어만.
 */
public final class D3ControlTest {
  private static final String JSON_PATH = "examples/cv/d3_control.json";
  private static final int N_PIX = 16;
  private static final int N_THETA = 180;
  private static final int[] EDGE = {1, 0, 0, 1, 0, 0, 0, 1, 1, 0, 0, 0, 0, 0, 0, 0}; // edges at 0,3,7,8

  private D3ControlTest() {}

  /** 본체 — 리셋 → 한 픽셀 패스(pix 0..15) lockstep 대조 → PASS 보고. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 리셋(pix=0, theta=0, run=1)
    CircuitState state = setupAndReset();
    // 2. 한 픽셀 패스만큼 틱 수 계산 + 매 틱 FSM과 lockstep 대조
    int ticks = totalTicksForOnePass();
    lockstepVerify(state, ticks);
    // 3. PASS 보고
    System.out.println("PASS - D3 control FSM: " + ticks + " ticks lockstep (skip/sweep/wrap/consecutive)");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setupAndReset() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit("main"));
    SimulateMain.setPin(st, "run", 0);
    SimulateMain.setPin(st, "rst", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "rst", 0);
    SimulateMain.setPin(st, "run", 1);
    SimulateMain.propagate(st);
    return st;
  }

  private static int totalTicksForOnePass() {
    int t = 0;
    for (int p = 0; p < N_PIX; p++) t += (EDGE[p] == 1) ? N_THETA : 1;
    return t;
  }

  private static void lockstepVerify(CircuitState st, int ticks) {
    int pix = 0;
    int theta = 0;
    for (int k = 0; k < ticks; k++) {
      int isEdge = EDGE[pix];
      int accW = isEdge;                 // run=1
      // 회로 상태 = 참조 FSM 상태 (투표 전)
      assertEquals(pix, SimulateMain.readPin(st, "pix"), "pix @k=" + k);
      assertEquals(theta, SimulateMain.readPin(st, "theta"), "theta @k=" + k);
      assertEquals(isEdge, SimulateMain.readPin(st, "is_edge"), "is_edge @k=" + k);
      assertEquals(accW, SimulateMain.readPin(st, "acc_w"), "acc_w @k=" + k);
      pulse(st);
      // 참조 FSM 다음 상태
      boolean thCarry = (theta == N_THETA - 1);
      boolean pixAdv = (isEdge == 1) ? thCarry : true;
      theta = (isEdge == 1) ? (theta + 1) % N_THETA : 0;
      pix = pixAdv ? (pix + 1) % N_PIX : pix;
    }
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
