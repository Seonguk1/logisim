package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 파이프라인 제어 해저드 테스트 (PP3) — 분기 시 PC 리다이렉트 + flush.
 *
 * <p>의도 고정: JMP가 PC를 바꾸면, 그 뒤에 잘못 인출된 명령을 flush(NOP)하고 목표로 인출.
 * 처리 없으면 분기 뒤 명령이 실행돼 틀린다. 프로그램: LI R0,1 / JMP skip / (LI R0,99 건너뜀)
 * / skip: LI R1,5 / HALT → R0=1, R1=5.
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 main 회로(5단계가 보이는 데모 = 단일 소스). 오라클: isa_sim과 동일.
 */
public final class PipelineBranchTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "main";

  /** JMP가 LI R0,99를 건너뛰는 프로그램. 주소(워드): JMP@2 → target 6. */
  private static final long[] PROGRAM = {
    6144, 1,      // 0: LI R0, 1
    28672, 6,     // 2: JMP 6
    6144, 99,     // 4: LI R0, 99   (건너뜀)
    6656, 5,      // 6: LI R1, 5     (target)
    2048          // 8: HALT
  };

  private PipelineBranchTest() {}

  public static int run(String[] args) throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRom(lf, "if_stage", PROGRAM, "IMEM");
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
    reset(s);
    for (int i = 0; i < 20; i++) tick(s);
    SimulateMain.propagate(s);
    eq("R0(건너뜀)", 1, SimulateMain.readPin(s, "r0"));
    eq("R1(target)", 5, SimulateMain.readPin(s, "r1"));

    System.out.println("PASS - pipeline 분기 (PP3 JMP redirect+flush ↔ 오라클)");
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
