package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * SimulateMain의 멀티비트 핀 I/O 테스트.
 *
 * <p>현재 {@link SimulateMain#setPin}/{@link SimulateMain#readPin}은 1비트 전제(value
 * 0/1 → Value.FALSE/TRUE)였음. 멀티비트 픽셀(4/8비트) 단위 테스트에 필요해서 일반화 →
 * 이 테스트로 행동 고정.
 *
 * <p>회로: examples/test_loopback_4bit.json — 4비트 X → Buffer → 4비트 Y. 입력값을
 * 그대로 출력으로 보내야 함. 0..15 전 범위 확인.
 */
public final class MultibitPinTest {
  private static final String JSON_PATH = "examples/test_loopback_4bit.json";
  private static final String CIRCUIT_NAME = "main";

  private MultibitPinTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 4-bit loopback 회로 빌드 + 상태 준비
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    CircuitState state = SimulateMain.newState(lf, circuit);
    // 2. 0..15 전 범위 입력 → 출력이 동일한지 확인
    verifyAllNibbles(state);
    System.out.println("PASS - 16 multibit nibble loopback");
    return 0;
  }

  // === 헬퍼 ===

  /** 0..15 모든 4비트 값을 X에 주입 → propagate → Y가 같아야 함. */
  private static void verifyAllNibbles(CircuitState state) {
    for (int v = 0; v <= 15; v++) {
      SimulateMain.setPin(state, "X", v);
      SimulateMain.propagate(state);
      int got = SimulateMain.readPin(state, "Y");
      assertEquals(v, got, "loopback X=" + v);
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
