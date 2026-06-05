package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * ID 단계 테스트 (PP1b) — 디코드: 필드추출 + 레지스터파일 읽기 + 마이크로코드 디코더.
 *
 * <p>의도 고정: instr에서 opcode·rd·rs 추출, 레지스터파일에서 R[rd]·R[rs] 읽기,
 * {opcode,zf,cf}로 마이크로코드 ROM 조회해 제어워드(ctrl_word) 생성. WB 쓰기포트로 들어온
 * 값이 레지스터에 반영됨. 단일사이클의 regfile·ucode를 그대로 재사용.
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 id_stage. ucode: 단일사이클과 동일.
 */
public final class IdStageTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "id_stage";

  private IdStageTest() {}

  public static int run(String[] args) throws Exception {
    CircuitState s = setup();
    reset(s);
    // 1. WB 포트로 R1 ← 5 쓰기
    writeReg(s, 1, 5);
    // 2. ADD R0, R1 디코드 (opcode=6, rd=0, rs=1)
    SimulateMain.setPin(s, "wb_we", 0);
    SimulateMain.setPin(s, "instr", 12416);
    SimulateMain.setPin(s, "zf", 0);
    SimulateMain.setPin(s, "cf", 0);
    SimulateMain.propagate(s);
    // 3. 필드추출 + 레지스터읽기 + 제어워드 확인
    eq("opcode", 6, SimulateMain.readPin(s, "opcode"));
    eq("rd", 0, SimulateMain.readPin(s, "rd"));
    eq("v_rd(R0)", 0, SimulateMain.readPin(s, "v_rd"));
    eq("v_rs(R1)", 5, SimulateMain.readPin(s, "v_rs"));
    eq("ctrl_word(ADD)", 65, SimulateMain.readPin(s, "ctrl_word"));
    eq("R1 표시", 5, SimulateMain.readPin(s, "r1"));

    System.out.println("PASS - id_stage (필드추출 + 레지스터읽기 + 마이크로코드 디코드)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static void reset(CircuitState s) {
    SimulateMain.setPin(s, "wb_we", 0);
    SimulateMain.setPin(s, "instr", 0);
    SimulateMain.setPin(s, "zf", 0);
    SimulateMain.setPin(s, "cf", 0);
    SimulateMain.setPin(s, "rst", 1);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "rst", 0);
    SimulateMain.propagate(s);
  }

  private static void writeReg(CircuitState s, int rd, int val) {
    SimulateMain.setPin(s, "wb_we", 1);
    SimulateMain.setPin(s, "wb_rd", rd);
    SimulateMain.setPin(s, "wb_val", val);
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
