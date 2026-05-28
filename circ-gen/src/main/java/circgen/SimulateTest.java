package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

import java.util.Arrays;

/**
 * Step 9 PoC 테스트 — full_adder 진리표 + 성능 측정.
 *
 * <p>검증 항목 3가지:
 * <ol>
 *   <li>headless에서 Logisim 엔진 호출 가능 (GUI/AWT 의존 없음 — 실행 자체로 검증)</li>
 *   <li>회로 1회 빌드 + 입력 8회 inject/propagate/read 사이클 동작</li>
 *   <li>시뮬 1회 호출 &lt; {@link #SIM_BUDGET_MS}ms (라이브 AR 가능성)</li>
 * </ol>
 *
 * <p>JUnit 미사용 — main 안에서 assertion 헬퍼로 직접 throw. PASS면 "PASS — ..." 출력 후 exit 0.
 * 한 assertion이라도 실패하면 stderr로 출력 후 exit 1.
 */
public final class SimulateTest {
  /** 시뮬 1회 호출 허용 시간 (다른 에이전트 합의 — daemon 모드 가능성 임계). */
  private static final long SIM_BUDGET_MS = 50L;

  /** full_adder 진리표: {A, B, Cin, Sum, Cout}. */
  private static final int[][] TRUTH_TABLE = {
      {0, 0, 0, 0, 0},
      {0, 0, 1, 1, 0},
      {0, 1, 0, 1, 0},
      {0, 1, 1, 0, 1},
      {1, 0, 0, 1, 0},
      {1, 0, 1, 0, 1},
      {1, 1, 0, 0, 1},
      {1, 1, 1, 1, 1},
  };

  private static final String JSON_PATH = "examples/full_adder.json";
  private static final String CIRCUIT_NAME = "main";

  private SimulateTest() {}

  /** 테스트 본체 — 빌드 1회 + 시뮬 N회 + 진리표 + 성능 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 1회 빌드 (이게 비싼 부분 — 재사용 검증의 핵심)
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf == null ? null : lf.getCircuit(CIRCUIT_NAME);
    CircuitState state = SimulateMain.newState(lf, circuit);

    // 2. 시뮬 1회 호출 시간 측정 (첫 입력 조합으로)
    long simElapsedMs = measureFirstSim(state);

    // 3. 진리표 8행 검증 — 회로 재사용, 재빌드 X
    verifyTruthTable(state);

    // 4. 성능 임계 검증
    assertWithin(simElapsedMs, SIM_BUDGET_MS, "sim 1회 호출 시간");

    System.out.println("PASS — " + TRUTH_TABLE.length + " rows, sim 1회 = " + simElapsedMs + "ms");
    return 0;
  }

  /** 첫 입력 조합 (0,0,0) 주입 후 propagate 시간 측정. */
  private static long measureFirstSim(CircuitState state) {
    SimulateMain.setPin(state, "A", 0);
    SimulateMain.setPin(state, "B", 0);
    SimulateMain.setPin(state, "Cin", 0);
    long t0 = System.nanoTime();
    SimulateMain.propagate(state);
    return (System.nanoTime() - t0) / 1_000_000L;
  }

  /** 8행 진리표를 회로 재사용 패턴(빌드 1회 + sim N회)으로 검증. */
  private static void verifyTruthTable(CircuitState state) {
    for (int[] row : TRUTH_TABLE) {
      SimulateMain.setPin(state, "A", row[0]);
      SimulateMain.setPin(state, "B", row[1]);
      SimulateMain.setPin(state, "Cin", row[2]);
      SimulateMain.propagate(state);
      int sum = SimulateMain.readPin(state, "Sum");
      int cout = SimulateMain.readPin(state, "Cout");
      assertEquals(row[3], sum, "Sum at " + Arrays.toString(row));
      assertEquals(row[4], cout, "Cout at " + Arrays.toString(row));
    }
  }

  // === assertion 헬퍼 (JUnit 없음) ===

  private static void assertEquals(int expected, int actual, String msg) {
    if (expected != actual) {
      throw new AssertionError("FAIL [" + msg + "] expected=" + expected + " got=" + actual);
    }
  }

  private static void assertWithin(long actualMs, long budgetMs, String msg) {
    if (actualMs >= budgetMs) {
      throw new AssertionError("FAIL [" + msg + "] " + actualMs + "ms >= budget " + budgetMs + "ms");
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
