package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / PHASE1 — 인회로 엣지추출 쓰기루프 end-to-end 검증.
 *
 * <p>ROM(8×8 수직엣지) → 정렬 line_buffer → sobel_kernel → 임계(>T) → edge_RAM[scan−중심지연].
 * run=1로 0..73 스캔하며 이진 엣지를 edge_RAM에 굽고 → rb=1·rb_addr로 readback해
 * 내부 픽셀(x,y∈[1,6]) 엣지가 numpy Sobel+임계와 일치하는지 확인(경계는 윈도우 무효라 제외).
 * line_buffer 기하는 LineBuffer8, sobel은 SobelKernelTest로 각각 검증됨 — 여기선 통합+지연보정 주소.
 *
 * <p>기대 SSOT: {@code hough_ref.py --phase1}. 회로: {@code examples/cv/d_phase1.json}.
 */
public final class D_Phase1Test {
  private static final String JSON_PATH = "examples/cv/d_phase1.json";
  private static final int SCAN_TICKS = 74;
  /** {addr, expected_edge_bin} — 내부 36픽셀. hough_ref.py --phase1 오라클 (수직엣지 x=3,4). */
  private static final int[][] RB = {
      {9, 0}, {10, 0}, {11, 1}, {12, 1}, {13, 0}, {14, 0},
      {17, 0}, {18, 0}, {19, 1}, {20, 1}, {21, 0}, {22, 0},
      {25, 0}, {26, 0}, {27, 1}, {28, 1}, {29, 0}, {30, 0},
      {33, 0}, {34, 0}, {35, 1}, {36, 1}, {37, 0}, {38, 0},
      {41, 0}, {42, 0}, {43, 1}, {44, 1}, {45, 0}, {46, 0},
      {49, 0}, {50, 0}, {51, 1}, {52, 1}, {53, 0}, {54, 0},
  };

  private D_Phase1Test() {}

  /** 본체 — 리셋 → 엣지맵 스캔/굽기 → readback 내부픽셀 == numpy → PASS. */
  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 리셋
    CircuitState st = setupAndReset();
    // 2. run=1로 스캔하며 edge_RAM에 엣지 굽기
    SimulateMain.setPin(st, "run", 1);
    SimulateMain.setPin(st, "rb", 0);
    pulseN(st, SCAN_TICKS);
    // 3. rb=1로 내부 픽셀 readback == 오라클
    int n = verifyReadback(st);
    System.out.println("PASS - PHASE1 인회로 엣지: " + SCAN_TICKS + " 스캔틱, readback " + n + " 내부픽셀 == numpy Sobel+임계(수직엣지)");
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

  private static int verifyReadback(CircuitState st) {
    SimulateMain.setPin(st, "run", 0);
    SimulateMain.setPin(st, "rb", 1);
    for (int[] t : RB) {
      SimulateMain.setPin(st, "rb_addr", t[0]);
      SimulateMain.propagate(st);
      assertEquals(t[1], SimulateMain.readPin(st, "edge_dout"), "edge @addr=" + t[0]);
    }
    return RB.length;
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
