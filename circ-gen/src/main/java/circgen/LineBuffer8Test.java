package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / PHASE1 — 축정렬 3×3 라인버퍼(W=8) 기하 검증.
 *
 * <p>pix=k 선형 스트림을 흘린 뒤, 9탭이 <b>축정렬 3×3 윈도우</b> 관계를 만족하는지 독립 검증:
 * 행 내부는 값 차 1(t0-t1=1, t1-t2=1 등), 행 사이는 값 차 W=8(t0-t3=8, t3-t6=8 등).
 * 이 관계는 절대 지연 오프셋과 무관하게 "행 stride가 정확히 W인 정렬된 3×3"임을 보장한다
 * (기존 line_buffer_3x3의 W+2 비스듬 함정 회피 확인). pix 폭 8 → 값 0..40 wrap 없음.
 *
 * <p>회로: {@code examples/cv/line_buffer_3x3_w8.json}.
 */
public final class LineBuffer8Test {
  private static final String JSON_PATH = "examples/cv/line_buffer_3x3_w8.json";
  private static final int W = 8;
  private static final int N_FEED = 41;  // 모든 탭(최대 지연 19)이 선형값으로 채워지도록 충분히

  private LineBuffer8Test() {}

  /** 본체 — 리셋 → pix=k 선형 주입 → 9탭 축정렬 3×3 관계 검증 → PASS. */
  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 리셋(en=1)
    CircuitState st = setupAndReset();
    // 2. pix=k 선형 스트림 주입
    feedLinear(st);
    // 3. 9탭이 축정렬 3×3(행내 ±1, 행간 ±W) 만족하는지 검증
    int[] t = readTaps(st);
    verifyWindow(t);
    System.out.println("PASS - line_buffer_3x3_w8: 9탭 축정렬 3×3 (행내 Δ1, 행간 ΔW=" + W + "), 중심 t4=" + t[4]);
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setupAndReset() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit("line_buffer_3x3_w8"));
    SimulateMain.setPin(st, "en", 1);
    SimulateMain.setPin(st, "pix", 0);
    SimulateMain.setPin(st, "rst", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "rst", 0);
    SimulateMain.propagate(st);
    return st;
  }

  private static void feedLinear(CircuitState st) {
    for (int k = 0; k < N_FEED; k++) {
      SimulateMain.setPin(st, "pix", k);
      pulse(st);
    }
  }

  private static int[] readTaps(CircuitState st) {
    int[] t = new int[9];
    for (int i = 0; i < 9; i++) t[i] = SimulateMain.readPin(st, "t" + i);
    return t;
  }

  private static void verifyWindow(int[] t) {
    // 행 내부: 인접 탭 값 차 1 (더 최근 탭이 +1 큼)
    assertEq(1, t[0] - t[1], "row0 t0-t1");
    assertEq(1, t[1] - t[2], "row0 t1-t2");
    assertEq(1, t[3] - t[4], "row1 t3-t4");
    assertEq(1, t[4] - t[5], "row1 t4-t5");
    assertEq(1, t[6] - t[7], "row2 t6-t7");
    assertEq(1, t[7] - t[8], "row2 t7-t8");
    // 행 사이: 같은 열 탭 값 차 W (위 행이 W 작음)
    assertEq(W, t[0] - t[3], "col0 row0-row1");
    assertEq(W, t[1] - t[4], "col1 row0-row1");
    assertEq(W, t[2] - t[5], "col2 row0-row1");
    assertEq(W, t[3] - t[6], "col0 row1-row2");
    assertEq(W, t[4] - t[7], "col1 row1-row2");
    assertEq(W, t[5] - t[8], "col2 row1-row2");
  }

  private static void pulse(CircuitState st) {
    SimulateMain.setPin(st, "tick", 0);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "tick", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "tick", 0);
    SimulateMain.propagate(st);
  }

  private static void assertEq(int expected, int actual, String msg) {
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
