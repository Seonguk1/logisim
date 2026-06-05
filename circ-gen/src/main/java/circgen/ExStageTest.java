package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * EX 단계 테스트 (PP1c) — 실행: 제어워드에서 alu_op 추출 + ALU 연산.
 *
 * <p>의도 고정: ctrl_word(비트3~5)에서 alu_op를 뽑아 ALU(A=R[rd], B=R[rs])를 구동.
 * 결과 alu_result + 플래그(Z,C). 단일사이클 alu16 그대로 재사용. 조합회로(상태 없음).
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 ex_stage. alu16: 단일사이클과 동일.
 */
public final class ExStageTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "ex_stage";
  private static final int ADD = 65, SUB = 73;   // 해당 명령의 제어워드(ucode)

  private ExStageTest() {}

  public static int run(String[] args) throws Exception {
    CircuitState s = setup();
    // 1. ADD: 8 + 5 = 13
    check(s, ADD, 8, 5, 13, 0, 0);
    // 2. SUB: 8 - 5 = 3 (borrow 없음 → C=0)
    check(s, SUB, 8, 5, 3, 0, 0);
    // 3. SUB: 5 - 5 = 0 → Z=1
    check(s, SUB, 5, 5, 0, 1, 0);

    System.out.println("PASS - ex_stage (제어워드→alu_op 추출 + ALU 연산 + 플래그)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static void check(CircuitState s, int ctrl, int a, int b,
                            int expRes, int expZ, int expC) {
    SimulateMain.setPin(s, "ctrl_word", ctrl);
    SimulateMain.setPin(s, "v_rd", a);
    SimulateMain.setPin(s, "v_rs", b);
    SimulateMain.propagate(s);
    eq("result", expRes, SimulateMain.readPin(s, "alu_result"));
    eq("Z", expZ, SimulateMain.readPin(s, "alu_z"));
    eq("C", expC, SimulateMain.readPin(s, "alu_c"));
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
