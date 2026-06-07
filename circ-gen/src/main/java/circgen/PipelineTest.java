package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 파이프라인 통합 테스트 (PP1e) — 5단계 + 파이프라인 레지스터 + WB 되쓰기.
 *
 * <p>의도 고정: 의존성 없는 프로그램(서로 다른 레지스터에 즉치 적재)이 파이프라인을 타고
 * 자율 실행돼, 모두 드레인된 뒤 레지스터가 오라클과 일치한다. 파이프라인이 처음으로 "도는" 검증.
 * 프로그램: LI R0,5 / LI R1,6 / LI R2,7 / LI R3,8 / HALT (해저드 없음).
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 main 회로(5단계가 보이는 데모 = 단일 소스). 오라클: isa_sim과 동일 결과.
 */
public final class PipelineTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "main";
  /** 의존성 없는 프로그램(서로 다른 레지스터에 LI): LI R0,5 / LI R1,6 / LI R2,7 / LI R3,8 / HALT. */
  private static final long[] PROGRAM = {6144, 5, 6656, 6, 7168, 7, 7680, 8, 2048};

  private PipelineTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 의존성 없는 LI 프로그램 주입(IMEM) — baked 데모는 PipelineDemoTest가 검증.
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRom(lf, "if_stage", PROGRAM, "IMEM");
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
    // 2. 리셋 + 파이프라인이 드레인될 때까지 클럭
    reset(s);
    for (int i = 0; i < 15; i++) tick(s);
    // 3. 레지스터가 오라클과 일치 (LI 즉치들)
    SimulateMain.propagate(s);
    eq("R0", 5, SimulateMain.readPin(s, "r0"));
    eq("R1", 6, SimulateMain.readPin(s, "r1"));
    eq("R2", 7, SimulateMain.readPin(s, "r2"));
    eq("R3", 8, SimulateMain.readPin(s, "r3"));

    System.out.println("PASS - pipeline (PP1e 의존성없는 LI 프로그램 자율실행 ↔ 오라클)");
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
