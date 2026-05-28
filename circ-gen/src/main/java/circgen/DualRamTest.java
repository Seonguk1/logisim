package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * DualRAM 단위 테스트 — 듀얼포트 RAM, 헤드리스에서 wiring + propagate 통과 검증.
 *
 * <p>의도 고정: addr_bits/data_bits로 size 결정, A/B 양 포트가 독립적인 Addr/Din/Dout/W/Clk
 * (각 5포트, 총 10포트). DualRamAppearance의 동적 포트 인덱싱이 정확히 매핑되는지가 핵심.
 * 헤드리스에서 RAM 내용 검증은 어려워 wiring + propagate + readPin 성공만 확인.
 *
 * <p>회로: {@code examples/test_dualram_basic.json}.
 */
public final class DualRamTest {
  private static final String JSON_PATH = "examples/test_dualram_basic.json";
  private static final String CIRCUIT_NAME = "main";
  private static final String[] OUT_PINS = {"DoutA", "DoutB"};

  private DualRamTest() {}

  /** 테스트 본체 — 빌드+propagate → 양 포트 출력 readPin 성공 확인. */
  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태 준비 + 초기 propagate (10포트 와이어 검증)
    CircuitState state = buildAndPropagate();

    // 2. 양 포트 출력(DoutA, DoutB) readPin 성공 — pin 매핑 검증
    readAllOutputs(state);

    System.out.println("PASS - DualRAM 4x8 wired+propagated (10 ports, A+B)");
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
      SimulateMain.readPin(state, pin);  // -1(UNKNOWN)도 정상 — wiring 검증이 목적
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
