package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 파이프라인 데이터 해저드 테스트 (PP2) — 의존성 있는 프로그램이 stall로 정확히 실행.
 *
 * <p>의도 고정: 앞 명령이 쓸 레지스터를 뒤 명령이 읽으면, 해저드 유닛이 stall(거품)을 넣어
 * 값이 되쓰일 때까지 기다린다. 처리 없으면 ADD가 오래된 0을 읽어 틀린다.
 * 프로그램: LI R0,5 / LI R1,3 / ADD R0,R1 (R0·R1 의존) / HALT → R0=8, R1=3.
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 main 회로(5단계가 보이는 데모 = 단일 소스). 오라클: isa_sim과 동일.
 */
public final class PipelineHazardTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "main";

  /** 의존성 있는 프로그램. ADD가 직전 LI들이 쓴 R0·R1을 읽음. */
  private static final long[] PROGRAM = {
    6144, 5,    // LI R0, 5
    6656, 3,    // LI R1, 3
    12416,      // ADD R0, R1   → R0 = 5 + 3 = 8
    2048        // HALT
  };

  private PipelineHazardTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 의존성 프로그램 주입(IMEM)
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRom(lf, "if_stage", PROGRAM, "IMEM");
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
    // 2. 리셋 + 드레인까지 클럭(stall로 늘어날 수 있어 넉넉히)
    reset(s);
    for (int i = 0; i < 20; i++) tick(s);
    // 3. 오라클 일치 (해저드 처리됐으면 R0=8)
    SimulateMain.propagate(s);
    eq("R0", 8, SimulateMain.readPin(s, "r0"));
    eq("R1", 3, SimulateMain.readPin(s, "r1"));

    System.out.println("PASS - pipeline 해저드 (PP2 의존성 프로그램 stall ↔ 오라클)");
    return 0;
  }

  private static void reset(CircuitState s) {
    SimulateMain.setPin(s, "rst", 1);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "rst", 0);
    SimulateMain.propagate(s);
  }

  private static void tick(CircuitState s) {
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "clk", 1);
    SimulateMain.propagate(s);
  }

  private static void eq(String name, int exp, int got) {
    if (exp != got) {
      throw new AssertionError("FAIL " + name + " exp=" + exp + " got=" + got);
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
