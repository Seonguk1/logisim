package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * Stage D / D4a — argmax running-max 추적기 검증 (분리).
 *
 * <p>(cur_val, cur_addr) 스트림을 흘리며 최댓값 셀(max_val, max_addr)을 추적하는지 확인.
 * 규칙: cur_val > max_val이면 갱신(strict > → tie 시 먼저 본 셀 유지). rst로 max_val=0 초기화.
 * 검증 의도: 최댓값 추적 / tie 처리 / 값 0·하강은 무시 / running-max UNKNOWN-init 죽음 없음(적대적검증 #5).
 * 전수 스캔 통합(acc_RAM 연결)은 D4b. 회로: {@code examples/cv/d4_argmax.json}.
 */
public final class D4aArgmaxTest {
  private static final String JSON_PATH = "examples/cv/d4_argmax.json";
  /** 입력 스트림 {value, addr}. 기대: max_val=5, max_addr=200 (첫 5, tie는 먼저). */
  private static final int[][] STREAM = {
      {2, 100}, {5, 200}, {3, 300}, {5, 400}, {1, 500}, {0, 600}, {4, 700},
  };
  private static final int EXP_VAL = 5;
  private static final int EXP_ADDR = 200;

  private D4aArgmaxTest() {}

  /** 본체 — 리셋 → 스트림 주입 → 최종 max 확인 → PASS. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 리셋(max_val=0, max_addr=0)
    CircuitState state = setupAndReset();
    // 2. 값 스트림 주입 (each: 값 세팅 → propagate → pulse)
    feedStream(state);
    // 3. 최종 최댓값 셀 == 기대 확인
    assertEquals(EXP_VAL, SimulateMain.readPin(state, "max_val"), "max_val");
    assertEquals(EXP_ADDR, SimulateMain.readPin(state, "max_addr"), "max_addr");
    System.out.println("PASS - D4a argmax: max_val=" + EXP_VAL + " @addr=" + EXP_ADDR + " (running-max, tie=first)");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setupAndReset() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit("main"));
    SimulateMain.setPin(st, "cur_val", 0);
    SimulateMain.setPin(st, "cur_addr", 0);
    SimulateMain.setPin(st, "rst", 1);
    SimulateMain.propagate(st);
    SimulateMain.setPin(st, "rst", 0);
    SimulateMain.propagate(st);
    assertEquals(0, SimulateMain.readPin(st, "max_val"), "init max_val");  // UNKNOWN-init 회피 확인
    return st;
  }

  private static void feedStream(CircuitState st) {
    for (int[] pair : STREAM) {
      SimulateMain.setPin(st, "cur_val", pair[0]);
      SimulateMain.setPin(st, "cur_addr", pair[1]);
      SimulateMain.propagate(st);  // gt 계산
      pulse(st);                   // gt면 max 갱신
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
