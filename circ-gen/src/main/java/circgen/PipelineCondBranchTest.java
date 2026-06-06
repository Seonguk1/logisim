package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 파이프라인 조건분기 테스트 (PP3b) — 플래그 레지스터 + 플래그 해저드.
 *
 * <p>의도 고정: CMP가 쓴 플래그를 JZ가 읽어 분기. 플래그도 데이터처럼 WB에서 써지므로,
 * JZ는 CMP의 플래그가 써질 때까지 stall(플래그 해저드)한 뒤 디코드 → 조건 성립이면 redirect.
 * 처리 없으면 오래된 플래그로 잘못 분기. 프로그램: LI R0,0 / LI R1,1 / CMP R0,R0(Z=1) /
 * JZ taken / (SUB R1,R1 건너뜀) / taken: HALT → R1=1 (taken이면 SUB 스킵). 안 타면 R1=0.
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 main 회로(5단계가 보이는 데모 = 단일 소스). 오라클: isa_sim과 동일.
 */
public final class PipelineCondBranchTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "main";

  /** CMP가 Z=1 만들고 JZ taken이면 SUB R1,R1을 건너뜀. JZ@5 → target 8(HALT). */
  private static final long[] PROGRAM = {
    6144, 0,      // 0: LI R0, 0
    6656, 1,      // 2: LI R1, 1
    22528,        // 4: CMP R0, R0   → Z=1
    30720, 8,     // 5: JZ 8
    14976,        // 7: SUB R1, R1   (taken이면 건너뜀 → R1=1 유지, 아니면 R1=0)
    2048          // 8: HALT
  };

  private PipelineCondBranchTest() {}

  public static int run(String[] args) throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRom(lf, "if_stage", PROGRAM, "IMEM");
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
    reset(s);
    for (int i = 0; i < 25; i++) tick(s);
    SimulateMain.propagate(s);
    eq("R0", 0, SimulateMain.readPin(s, "r0"));
    eq("R1(taken→SUB스킵)", 1, SimulateMain.readPin(s, "r1"));

    System.out.println("PASS - pipeline 조건분기 (PP3b CMP→JZ 플래그 해저드+redirect ↔ 오라클)");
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
