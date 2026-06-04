package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

import java.nio.file.Path;

/**
 * 어셈블러 end-to-end 테스트 (P4) — asm → .mem → ROM 적재 → 하드웨어 실행.
 *
 * <p>asm.py가 recursion.asm을 어셈블해 만든 recursion.mem을 {@link
 * SimulateMain#loadRomFromMem}으로 CPU에 적재하고 clk/rst만으로 자율 실행한다. 이 경로는
 * Logisim GUI의 ROM "Load Image"와 동일 — 전체 툴체인(어셈블러→.mem→회로)이 닫힌다.
 * 결과 f(5)=15가 오라클과 일치.
 *
 * <p>회로: {@code examples/cpu/cpu.json}. 프로그램: {@code examples/cpu/recursion.mem}.
 */
public final class CpuAsmTest {
  private static final String JSON_PATH = "examples/cpu/cpu.json";
  private static final String MEM_PATH = "examples/cpu/recursion.mem";
  private static final String CPU = "cpu";
  private static final String DATAPATH = "datapath";
  private static final int HALT = 1;

  private CpuAsmTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 어셈블된 .mem 적재
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRomFromMem(lf, DATAPATH, Path.of(MEM_PATH));
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CPU));
    // 2. 자율 실행
    reset(s);
    int steps = execute(s);
    // 3. 오라클 대조 (f(5)=15)
    eq("R0(sum)", 15, SimulateMain.readPin(s, "r0"));
    eq("sp(균형복귀)", 0, SimulateMain.readPin(s, "sp"));
    eq("steps", 48, steps);

    System.out.println("PASS - asm e2e (P4 recursion.asm→.mem→하드웨어 f(5)=15, steps=" + steps + ")");
    return 0;
  }

  private static void reset(CircuitState s) {
    SimulateMain.setPin(s, "rst", 1);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "rst", 0);
    SimulateMain.propagate(s);
  }

  private static int execute(CircuitState s) {
    for (int steps = 1; steps <= 10000; steps++) {
      SimulateMain.propagate(s);
      int op = SimulateMain.readPin(s, "opcode");
      tick(s);
      if (op == HALT) return steps;
    }
    throw new AssertionError("FAIL - HALT 못 만남");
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
