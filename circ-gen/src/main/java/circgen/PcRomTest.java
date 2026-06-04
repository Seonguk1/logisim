package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * PC + 명령 ROM 테스트 (P1.3) — 명령 인출 경로.
 *
 * <p>의도 고정: rst→pc=0 / pc_inc면 클럭마다 pc+1 / pc_load면 pc←pc_in(점프) / 둘 다 0이면 hold.
 * ROM[pc]가 instr로 나옴(조합). 테스트 프로그램을 ROM에 박고 pc 이동에 따라 instr 확인.
 *
 * <p>회로: {@code examples/cpu/pc_rom.json}.
 */
public final class PcRomTest {
  private static final String JSON_PATH = "examples/cpu/pc_rom.json";
  private static final String CIRCUIT = "main";

  private PcRomTest() {}

  public static int run(String[] args) throws Exception {
    CircuitState s = setup();
    // 1. 리셋 → pc=0, instr=ROM[0]
    reset(s);
    eq("reset pc", 0, pc(s));
    eq("reset instr", 0xAAAA, instr(s));
    // 2. 증가 → pc=1,2 / instr 추적
    step(s, 1, 0, 0); eq("inc pc1", 1, pc(s)); eq("instr1", 0xBBBB, instr(s));
    step(s, 1, 0, 0); eq("inc pc2", 2, pc(s)); eq("instr2", 0xCCCC, instr(s));
    // 3. 로드(점프) → pc=5
    step(s, 0, 1, 5); eq("load pc5", 5, pc(s)); eq("instr5", 0x5555, instr(s));
    // 4. 빈 곳 → instr=0
    step(s, 1, 0, 0); eq("inc pc6", 6, pc(s)); eq("instr6", 0, instr(s));
    // 5. hold
    step(s, 0, 0, 0); eq("hold pc6", 6, pc(s));

    System.out.println("PASS - pc+rom (reset/inc/load/hold + ROM fetch)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static void reset(CircuitState s) {
    SimulateMain.setPin(s, "pc_inc", 0);
    SimulateMain.setPin(s, "pc_load", 0);
    SimulateMain.setPin(s, "pc_in", 0);
    SimulateMain.setPin(s, "rst", 1);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "rst", 0);
    SimulateMain.propagate(s);
  }

  private static void step(CircuitState s, int inc, int load, int pcIn) {
    SimulateMain.setPin(s, "pc_inc", inc);
    SimulateMain.setPin(s, "pc_load", load);
    SimulateMain.setPin(s, "pc_in", pcIn);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "clk", 1);
    SimulateMain.propagate(s);
  }

  private static int pc(CircuitState s) {
    SimulateMain.propagate(s);
    return SimulateMain.readPin(s, "pc");
  }

  private static int instr(CircuitState s) {
    SimulateMain.propagate(s);
    return SimulateMain.readPin(s, "instr");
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
