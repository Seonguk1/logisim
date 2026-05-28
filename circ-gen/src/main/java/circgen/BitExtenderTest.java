package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * BitExtender 단위 테스트 (4-bit → 8-bit, zero/sign extension 동시).
 *
 * <p>의도 고정: 한 회로에 BitExtender 2개 (type=zero / type=sign)를 두고 동일 IN을
 * 양쪽에 보내, zero-extend 와 sign-extend 결과를 한 번에 비교. MSB(bit3)가 0이면
 * 둘 다 같지만, MSB=1이면 sign extend가 상위 4비트를 1로 채움 → 8비트 두 자리수 차이.
 *
 * <p>type="input" (외부 1-bit 핀이 extend 비트 결정)은 3-port 동적 부품 → MVP 비범위.
 *
 * <p>회로: {@code examples/test_bit_extender_basic.json}.
 */
public final class BitExtenderTest {
  private static final String JSON_PATH = "examples/test_bit_extender_basic.json";
  private static final String CIRCUIT_NAME = "main";

  /** 케이스 = {IN(4bit), OUT_Z(8bit zero-extend), OUT_S(8bit sign-extend)}. */
  private static final int[][] CASES = {
      // MSB=0 — 두 모드 동일
      { 0,   0,   0},
      { 1,   1,   1},
      { 5,   5,   5},
      { 7,   7,   7},
      // MSB=1 — sign extend 가 상위 4비트를 1로 채움
      { 8,   8, 248},   // 0b1000 → zero: 0x08, sign: 0xF8 (-8)
      { 9,   9, 249},   // 0xF9 (-7)
      {10,  10, 250},   // 0xFA (-6)
      {12,  12, 252},   // 0xFC (-4)
      {15,  15, 255},   // 0xFF (-1)
  };

  private BitExtenderTest() {}

  /** 테스트 본체 — 빌드 → 케이스별 zero/sign 확장 결과 동시 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비 (BitExtender 2개 인스턴스 자동 와이어)
    CircuitState state = setup();

    // 2. 모든 케이스 검증 — IN 셋팅 + propagate + OUT_Z/OUT_S 비교
    verifyAllCases(state);

    System.out.println("PASS - " + CASES.length + " bit_extender cases (zero+sign)");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  private static void verifyAllCases(CircuitState state) {
    for (int[] row : CASES) {
      int in = row[0], expZ = row[1], expS = row[2];
      SimulateMain.setPin(state, "IN", in);
      SimulateMain.propagate(state);
      assertEquals(expZ, SimulateMain.readPin(state, "OUT_Z"), "OUT_Z IN=" + in);
      assertEquals(expS, SimulateMain.readPin(state, "OUT_S"), "OUT_S IN=" + in);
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
