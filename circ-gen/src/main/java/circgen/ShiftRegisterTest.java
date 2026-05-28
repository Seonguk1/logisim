package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * ShiftRegister 모듈 단위 테스트 (length=4, width=4, serial-only).
 *
 * <p>의도 고정: {@code attrs.length="N"} 으로 stage 수 지정, {@code parallel=false} 는
 * builder가 강제. 5 포트(IN/SH/CK/CLR/OUT)만 노출되고, 직렬 시프트 동작이 다음 둘을
 * 만족:
 * <ol>
 *   <li>CLR=1 → 모든 stage 0으로 클리어, OUT=0.</li>
 *   <li>SH=1 로 N개 입력을 쌍 클럭(0→1→0) N번에 걸쳐 밀어넣으면, N번째 사이클부터
 *       OUT이 *첫* 입력값과 같음 (FIFO 직렬 시프트).</li>
 * </ol>
 *
 * <p>회로: {@code examples/test_shift_register_basic.json}.
 */
public final class ShiftRegisterTest {
  private static final String JSON_PATH = "examples/test_shift_register_basic.json";
  private static final String CIRCUIT_NAME = "main";
  private static final int LENGTH = 4;
  /** 5개 입력값 시퀀스. SEQ[0..LENGTH-1] 푸시 후 OUT=SEQ[0], SEQ[LENGTH] 추가 후 OUT=SEQ[1]. */
  private static final int[] SEQ = {3, 7, 11, 15, 6};

  private ShiftRegisterTest() {}

  /** 테스트 본체 — 빌드 → 리셋 검증 → 직렬 시프트 검증 → FIFO 이동 검증. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비
    CircuitState state = setup();

    // 2. 리셋 후 OUT=0 확인 (UNKNOWN-init 함정 차단)
    reset(state);
    assertOut(state, 0, "after reset");

    // 3. SEQ[0..LENGTH-1] 푸시 → LENGTH 사이클 후 OUT=SEQ[0] (FIFO 정의)
    pushRange(state, 0, LENGTH);
    assertOut(state, SEQ[0], "after " + LENGTH + " pushes");

    // 4. SEQ[LENGTH] 추가 푸시 → OUT 이 SEQ[1] 으로 한 칸 이동
    pushOne(state, SEQ[LENGTH]);
    assertOut(state, SEQ[1], "after push #" + (LENGTH + 1));

    System.out.println("PASS - shift register length=" + LENGTH + " serial behavior");
    return 0;
  }

  // === 헬퍼 ===

  /** JSON → LogisimFile → CircuitState 한 번에. */
  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    return SimulateMain.newState(lf, circuit);
  }

  /** CLR 한 사이클 펄스. 종료 후 CLR=0, SH=1, IN=0 으로 정착. */
  private static void reset(CircuitState state) {
    SimulateMain.setPin(state, "CLR", 1);
    SimulateMain.setPin(state, "CK", 0);
    SimulateMain.setPin(state, "SH", 1);
    SimulateMain.setPin(state, "IN", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "CLR", 0);
    SimulateMain.propagate(state);
  }

  /** SEQ[from..toExclusive) 를 차례로 푸시. */
  private static void pushRange(CircuitState state, int from, int toExclusive) {
    for (int i = from; i < toExclusive; i++) {
      pushOne(state, SEQ[i]);
    }
  }

  /** SH=1 상태에서 IN=value 셋팅 + CK 상승엣지 1회. */
  private static void pushOne(CircuitState state, int value) {
    SimulateMain.setPin(state, "IN", value);
    SimulateMain.setPin(state, "CK", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "CK", 1);
    SimulateMain.propagate(state);
  }

  /** OUT 핀이 expected 인지 확인. */
  private static void assertOut(CircuitState state, int expected, String msg) {
    int got = SimulateMain.readPin(state, "OUT");
    if (expected != got) {
      throw new AssertionError("FAIL [" + msg + "] expected=" + expected + " got=" + got);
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
