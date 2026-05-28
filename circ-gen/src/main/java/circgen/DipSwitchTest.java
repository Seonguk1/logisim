package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * DipSwitch 단위 테스트 — N비트 토글 스위치, 헤드리스 시뮬에서 default 값.
 *
 * <p>의도 고정: ATTR_SIZE(=width)=N → N개 1비트 OUTPUT (Out0..Out{N-1}). 동적 포트.
 * 시뮬 중 클릭으로 토글하는 인터랙티브 부품 — 헤드리스에서는 default 상태만 검증
 * (wiring + propagate 통과). 출력 값 검증은 GUI 필요.
 *
 * <p>회로: {@code examples/test_dipswitch_basic.json}.
 */
public final class DipSwitchTest {
  private static final String JSON_PATH = "examples/test_dipswitch_basic.json";
  private static final String CIRCUIT_NAME = "main";
  private static final String[] OUT_PINS = {"O0","O1","O2","O3","O4","O5","O6","O7"};

  private DipSwitchTest() {}

  /** 테스트 본체 — 빌드+propagate → 8개 출력 핀 readPin 성공 확인. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비 + 초기 propagate (동적 포트 N개 와이어 검증)
    CircuitState state = buildAndPropagate();

    // 2. 8 출력 핀 모두 readPin 성공 — pin 매핑 검증
    readAllOutputs(state);

    System.out.println("PASS - DipSwitch width=8 wired+propagated (" + OUT_PINS.length + " outputs)");
    return 0;
  }

  // === 헬퍼 ===

  private static CircuitState buildAndPropagate() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    CircuitState state = SimulateMain.newState(lf, circuit);
    SimulateMain.propagate(state);
    return state;
  }

  private static void readAllOutputs(CircuitState state) {
    for (String pin : OUT_PINS) {
      SimulateMain.readPin(state, pin);   // -1 (UNKNOWN) 도 정상 — wiring 검증이 목적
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
