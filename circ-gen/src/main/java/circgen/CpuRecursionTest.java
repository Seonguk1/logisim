package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * CPU 재귀 실행 테스트 (P3) — call/ret + 스택 깊이 검증.
 *
 * <p>재귀 합 f(n)=n+f(n-1), f(0)=0 을 기계어로 직접 작성해 ROM에 런타임 주입({@link
 * SimulateMain#loadRom})하고 clk/rst만으로 자율 실행한다. f(5)=15가 나오고 스택(SP)이
 * 균형 복귀(sp=0)하면 CALL/RET가 5단계 깊이로 정확히 push/pop된 것. P0 오라클과 대조.
 *
 * <p>회로: {@code examples/cpu/cpu.json}(프로그램은 주입으로 교체). 오라클: {@code isa_sim.py}.
 */
public final class CpuRecursionTest {
  private static final String JSON_PATH = "examples/cpu/cpu.json";
  private static final String CPU = "cpu";
  private static final String DATAPATH = "datapath";  // ROM이 있는 회로
  private static final int HALT = 1;

  /**
   * 재귀 합 프로그램 (기계어). main: R2=1,R3=0,R0=5, call f, halt.
   * f(9): cmp R0,R3; jnz recurse; ret.  recurse(13): push R0; sub R0,R2; call f; pop R1; add R0,R1; ret.
   */
  private static final long[] PROGRAM = {
    7168, 1,      // 0  LI R2,1
    7680, 0,      // 2  LI R3,0
    6144, 5,      // 4  LI R0,5
    43008, 9,     // 6  CALL f(9)
    2048,         // 8  HALT
    22912,        // 9  f: CMP R0,R3   (Z = n==0)
    32768, 13,    // 10 JNZ recurse(13)
    45056,        // 12 RET            (n==0 → R0=0 반환)
    38912,        // 13 recurse: PUSH R0   (n 저장)
    14592,        // 14 SUB R0,R2          (R0 = n-1)
    43008, 9,     // 15 CALL f(9)
    41472,        // 17 POP R1             (저장한 n 복원)
    12416,        // 18 ADD R0,R1          (R0 = f(n-1)+n)
    45056         // 19 RET
  };

  private CpuRecursionTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 재귀 프로그램 ROM 주입
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRom(lf, DATAPATH, PROGRAM);
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CPU));
    // 2. 리셋 + 클럭만으로 자율 실행
    reset(s);
    int steps = execute(s);
    // 3. 오라클 대조 — f(5)=15, 스택 균형 복귀(sp=0)
    checkFinalState(s, steps);

    System.out.println("PASS - cpu 재귀 (P3 call/ret 깊이5, f(5)=15 ↔ 오라클, steps=" + steps + ")");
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
    throw new AssertionError("FAIL - HALT 못 만남 (무한 루프?)");
  }

  private static void tick(CircuitState s) {
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "clk", 1);
    SimulateMain.propagate(s);
  }

  private static void checkFinalState(CircuitState s, int steps) {
    SimulateMain.propagate(s);
    eq("R0(sum)", 15, SimulateMain.readPin(s, "r0"));
    eq("R1", 5, SimulateMain.readPin(s, "r1"));
    eq("R2", 1, SimulateMain.readPin(s, "r2"));
    eq("R3", 0, SimulateMain.readPin(s, "r3"));
    eq("sp(균형복귀)", 0, SimulateMain.readPin(s, "sp"));
    eq("Z", 0, SimulateMain.readPin(s, "zf"));
    eq("C", 0, SimulateMain.readPin(s, "cf"));
    eq("pc", 9, SimulateMain.readPin(s, "pc"));
    eq("steps", 48, steps);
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
