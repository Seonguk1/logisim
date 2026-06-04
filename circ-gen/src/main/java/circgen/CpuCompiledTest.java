package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

import java.nio.file.Path;

/**
 * 컴파일러 end-to-end 테스트 (P5) — 고수준 C 소스가 회로에서 실행된다.
 *
 * <p>cc.py가 fib.c를 컴파일해 만든 fib.mem(고수준→어셈블리→기계어)을 CPU에 적재하고
 * clk/rst만으로 자율 실행한다. 재귀 fib(10)=55가 나오면 컴파일러·어셈블러·CPU가 하나의
 * 툴체인으로 닫힌 것: <b>C 소스 → cc.py → asm.py → .mem → 회로 실행</b>. 오라클과 일치.
 *
 * <p>회로: {@code examples/cpu/cpu.json}. 프로그램: {@code examples/cpu/fib.mem}(컴파일 산출물).
 */
public final class CpuCompiledTest {
  private static final String JSON_PATH = "examples/cpu/cpu.json";
  private static final String MEM_PATH = "examples/cpu/fib.mem";
  private static final String CPU = "cpu";
  private static final String DATAPATH = "datapath";
  private static final int HALT = 1;

  private CpuCompiledTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 컴파일된 fib.mem 적재
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRomFromMem(lf, DATAPATH, Path.of(MEM_PATH));
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CPU));
    // 2. 자율 실행
    reset(s);
    int steps = execute(s);
    // 3. 오라클 대조 (fib(10)=55)
    eq("R0(fib10)", 55, SimulateMain.readPin(s, "r0"));

    System.out.println("PASS - compiled e2e (P5 fib.c→cc→asm→하드웨어 fib(10)=55, steps=" + steps + ")");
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
    for (int steps = 1; steps <= 50000; steps++) {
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
