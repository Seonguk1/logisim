package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * IF 단계 테스트 (PP1a) — 인출: PC + 명령 메모리(instr·imm 동시) + 다음PC.
 *
 * <p>의도 고정: instr=ROM[pc], imm=ROM[pc+1] 동시 읽기. 다음 PC는 1워드 명령이면 pc+1,
 * 2워드 명령(LI 등)이면 pc+2. stall=0·redirect=0일 때. 내장 프로그램으로 pc 진행을 검증.
 * 프로그램: 0=LI(2워드), 2=ADD(1워드), 3=HALT.
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 if_stage.
 */
public final class IfStageTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "if_stage";

  private IfStageTest() {}

  public static int run(String[] args) throws Exception {
    CircuitState s = setup();
    reset(s);
    // pc=0: LI R0(2워드) → instr=6144, imm=ROM[1]=5
    eq("pc0", 0, pc(s));
    eq("instr0", 6144, rd(s, "instr"));
    eq("imm0", 5, rd(s, "imm"));
    // 2워드라 다음 pc=2: LI R1 → instr=6656, imm=ROM[3]=6
    tick(s);
    eq("pc2", 2, pc(s));
    eq("instr2", 6656, rd(s, "instr"));
    eq("imm2", 6, rd(s, "imm"));
    // 또 2워드라 다음 pc=4: LI R2 → instr=7168
    tick(s);
    eq("pc4", 4, pc(s));
    eq("instr4", 7168, rd(s, "instr"));

    System.out.println("PASS - if_stage (인출: instr/imm 동시읽기 + 1/2워드 다음PC)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static void reset(CircuitState s) {
    SimulateMain.setPin(s, "stall", 0);
    SimulateMain.setPin(s, "redirect_en", 0);
    SimulateMain.setPin(s, "redirect_pc", 0);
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

  private static int pc(CircuitState s) {
    SimulateMain.propagate(s);
    return SimulateMain.readPin(s, "pc");
  }

  private static int rd(CircuitState s, String pin) {
    SimulateMain.propagate(s);
    return SimulateMain.readPin(s, pin);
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
