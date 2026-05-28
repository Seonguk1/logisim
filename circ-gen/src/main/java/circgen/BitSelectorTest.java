package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * BitSelector 단위 테스트 (data=8bit, group=1).
 *
 * <p>의도 고정: data 8비트에서 Sel(3비트)이 지정한 위치 1개 비트 추출 → Out(1비트).
 * data 폭은 {@code StdAttr.WIDTH=8}, group 폭은 {@code attrs.group="1"} 로 명시.
 * Sel 폭은 Logisim이 자동 계산 (= ceil(log2(8/1)) = 3).
 *
 * <p>회로: {@code examples/test_bit_selector_basic.json}.
 */
public final class BitSelectorTest {
  private static final String JSON_PATH = "examples/test_bit_selector_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 검증 데이터 — 8비트. 비트 0(LSB)..7(MSB). */
  private static final int DATA = 0b10110010;   // bit0=0,1=1,2=0,3=0,4=1,5=1,6=0,7=1

  /** 케이스 = {Sel, OutExpected}. data=DATA 고정, sel 0..7 → 해당 비트. */
  private static final int[][] CASES = {
      {0, 0},  // bit 0
      {1, 1},
      {2, 0},
      {3, 0},
      {4, 1},
      {5, 1},
      {6, 0},
      {7, 1},  // bit 7 (MSB)
  };

  private BitSelectorTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 비트 추출 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. DATA 고정 후 Sel 0..7 회전하며 OUT이 data[sel] 인지 확인
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " bit_selector cases (data=0x"
                       + Integer.toHexString(DATA) + ")");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  private static void verifyAllCases(CircuitState state) {
    SimulateMain.setPin(state, "DATA", DATA);
    for (int[] row : CASES) {
      int sel = row[0], expOut = row[1];
      SimulateMain.setPin(state, "SEL", sel);
      SimulateMain.propagate(state);
      assertEquals(expOut, SimulateMain.readPin(state, "OUT"), "OUT sel=" + sel);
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
