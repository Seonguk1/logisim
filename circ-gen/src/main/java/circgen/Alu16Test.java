package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * ALU16 단위 테스트 (P1.1) — CPU의 16비트 연산 부품.
 *
 * <p>의도 고정: op(0=add,1=sub,2=and,3=or,4=xor,5=shl,6=shr,7=passA), A, B → S, Z, C.
 * 기대값은 ISA 오라클({@code examples/cpu/isa_sim.py})의 ALU 의미를 그대로 옮긴 것:
 * ADD C=자리올림 / SUB C=빌림(A&lt;B) / 논리 C=0 / SHL C=A[15] / SHR C=A[0], Z=(S==0).
 *
 * <p>회로: {@code examples/cpu/alu16.json}.
 */
public final class Alu16Test {
  private static final String JSON_PATH = "examples/cpu/alu16.json";
  private static final String CIRCUIT = "alu16";

  // {op, A, B, expS, expZ, expC}  (A,B,S는 16비트 unsigned 0..65535)
  private static final int[][] CASES = {
      {0, 5, 3, 8, 0, 0},            // add
      {0, 0xFFFF, 1, 0, 1, 1},       // add 자리올림 → 0, C=1
      {0, 0, 0, 0, 1, 0},
      {1, 5, 5, 0, 1, 0},            // sub → 0
      {1, 3, 5, 0xFFFE, 0, 1},       // sub 빌림(3-5) → 65534, C=1
      {1, 5, 3, 2, 0, 0},
      {2, 0xF0F0, 0x0FF0, 0x00F0, 0, 0},  // and
      {2, 0xFFFF, 0, 0, 1, 0},
      {3, 0xF000, 0x000F, 0xF00F, 0, 0},  // or
      {4, 0xFFFF, 0x0F0F, 0xF0F0, 0, 0},  // xor
      {4, 0x1234, 0x1234, 0, 1, 0},
      {5, 0x8001, 0, 0x0002, 0, 1},  // shl: <<1, C=A[15]=1
      {5, 0x4000, 0, 0x8000, 0, 0},
      {6, 0x0001, 0, 0, 1, 1},       // shr: >>1, C=A[0]=1
      {6, 0x0002, 0, 1, 0, 0},
      {7, 0x1234, 0, 0x1234, 0, 0},  // passA
      {7, 0, 0, 0, 1, 0},
  };

  private Alu16Test() {}

  public static int run(String[] args) throws Exception {
    // 1. 회로 빌드 + 시뮬 상태
    CircuitState state = setup();
    // 2. 케이스별 op/A/B 주입 → S/Z/C 비교
    verify(state);
    System.out.println("PASS - " + CASES.length + " ALU16 cases");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static void verify(CircuitState state) {
    for (int[] c : CASES) {
      int op = c[0], a = c[1], b = c[2];
      SimulateMain.setPin(state, "op", op);
      SimulateMain.setPin(state, "A", a);
      SimulateMain.setPin(state, "B", b);
      SimulateMain.propagate(state);
      check("S", c[3], SimulateMain.readPin(state, "S"), op, a, b);
      check("Z", c[4], SimulateMain.readPin(state, "Z"), op, a, b);
      check("C", c[5], SimulateMain.readPin(state, "C"), op, a, b);
    }
  }

  private static void check(String name, int exp, int got, int op, int a, int b) {
    if (exp != got) {
      throw new AssertionError(
          "FAIL " + name + " op=" + op + " A=" + a + " B=" + b + " exp=" + exp + " got=" + got);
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
