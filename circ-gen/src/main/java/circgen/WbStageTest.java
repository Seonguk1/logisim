package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * WB 단계 테스트 (PP1d) — 되쓰기: 제어워드로 쓸 값 선택 + 쓰기포트 생성.
 *
 * <p>의도 고정: ctrl_word의 reg_we(비트0)·win_sel(비트1~2)로 → we(쓰기여부),
 * wsel(=rd), wdata(=ALU결과/RAM/즉치/R[rs] 중 win_sel 선택)를 만든다. 이게 ID의
 * 레지스터파일 쓰기포트로 되돌아가 레지스터를 갱신. 조합회로.
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 wb_stage.
 */
public final class WbStageTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "wb_stage";
  private static final int LI = 133, ADD = 65, CMP = 72;   // 제어워드(ucode)

  private WbStageTest() {}

  public static int run(String[] args) throws Exception {
    CircuitState s = setup();
    // 1. LI: win_sel=즉치 → wdata=imm, we=1
    check(s, LI, /*alu*/99, /*ram*/0, /*imm*/5, /*vrs*/0, /*we*/1, /*wdata*/5);
    // 2. ADD: win_sel=ALU → wdata=alu_result
    check(s, ADD, 13, 0, 99, 0, 1, 13);
    // 3. CMP: reg_we=0 → 쓰기 안 함
    check(s, CMP, 7, 0, 0, 0, 0, 7);

    System.out.println("PASS - wb_stage (제어워드→쓸값 선택 + 쓰기포트)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static void check(CircuitState s, int ctrl, int alu, int ram, int imm,
                            int vrs, int expWe, int expWdata) {
    SimulateMain.setPin(s, "ctrl_word", ctrl);
    SimulateMain.setPin(s, "alu_result", alu);
    SimulateMain.setPin(s, "ram_dout", ram);
    SimulateMain.setPin(s, "imm", imm);
    SimulateMain.setPin(s, "v_rs", vrs);
    SimulateMain.propagate(s);
    eq("we", expWe, SimulateMain.readPin(s, "we"));
    eq("wdata", expWdata, SimulateMain.readPin(s, "wdata"));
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
