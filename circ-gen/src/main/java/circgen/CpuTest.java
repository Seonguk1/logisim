package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * CPU 자율 실행 테스트 (P2) — 마이크로코드 제어까지 묶인 완성 CPU.
 *
 * <p>P1.5(DatapathTest)는 Java가 제어신호를 구동했지만, 여기선 외부 입력이 clk/rst뿐이다.
 * opcode/플래그 → 마이크로코드 ROM → 제어워드 → datapath까지 전부 회로 내부에서 자율로
 * 흐른다. ROM에 박힌 프로그램을 클럭만 줘서 끝까지 돌리고 최종 상태를 P0 오라클과 대조.
 *
 * <p>회로: {@code examples/cpu/cpu.json}. 오라클: {@code isa_sim.py}.
 */
public final class CpuTest {
  private static final String JSON_PATH = "examples/cpu/cpu.json";
  private static final String CIRCUIT = "cpu";
  private static final int HALT = 1;

  private CpuTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 리셋
    CircuitState s = setup();
    reset(s);
    // 2. 클럭만 줘서 HALT까지 자율 실행
    int steps = execute(s);
    // 3. 최종 상태를 오라클 결과와 대조 (DatapathTest와 동일 프로그램·기대값)
    checkFinalState(s, steps);

    System.out.println("PASS - cpu (P2 마이크로코드 자율 실행 ↔ 오라클 일치, steps=" + steps + ")");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static void reset(CircuitState s) {
    SimulateMain.setPin(s, "rst", 1);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "rst", 0);
    SimulateMain.propagate(s);
  }

  /** opcode==HALT까지 1틱 1명령 자율 실행. 실행 명령 수 반환. */
  private static int execute(CircuitState s) {
    for (int steps = 1; steps <= 1000; steps++) {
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
    eq("R0", 0x0000, SimulateMain.readPin(s, "r0"));
    eq("R1", 0x0008, SimulateMain.readPin(s, "r1"));
    eq("R2", 0x0008, SimulateMain.readPin(s, "r2"));
    eq("R3", 0x0010, SimulateMain.readPin(s, "r3"));
    eq("sp", 0x0000, SimulateMain.readPin(s, "sp"));
    eq("Z", 1, SimulateMain.readPin(s, "zf"));
    eq("C", 0, SimulateMain.readPin(s, "cf"));
    eq("pc", 18, SimulateMain.readPin(s, "pc"));
    eq("steps", 12, steps);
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
