package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 파이프라인 단계별 opcode 스레딩 테스트 (PP6a) — 라이브 명령어 표시의 데이터 기반.
 *
 * <p>의도 고정: 각 단계가 "지금 처리 중인 명령"을 글자로 보여주려면, 그 단계의 opcode가
 * 단계별로 정확히 흘러야 한다. 검증:
 * (1) IF/ID 단계의 opcode = 그 단계 pc가 가리키는 명령의 상위5비트(instr[15:11]) — opcode가
 *     각 단계의 명령을 따라간다,
 * (2) stall이 걸린 다음 사이클의 EX opcode = 0(NOP 거품) — 거품이 글자판에 NOP으로 보인다.
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 main 회로. 프로그램: 독립 LI 4개 + HALT.
 */
public final class PipelineOpcodeTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "main";

  /** LI R0,5 / LI R1,6 / LI R2,7 / LI R3,8 / HALT — pc(워드): 0,2,4,6=LI(3), 8=HALT(1). */
  private static final long[] PROGRAM = {6144, 5, 6656, 6, 7168, 7, 7680, 8, 2048};

  private PipelineOpcodeTest() {}

  public static int run(String[] args) throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRom(lf, "if_stage", PROGRAM, "IMEM");
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
    reset(s);

    int prevStall = 0;
    boolean sawBubble = false;
    for (int cyc = 1; cyc <= 14; cyc++) {
      tick(s);
      SimulateMain.propagate(s);

      // (1) IF/ID opcode가 그 단계 pc의 명령을 따라간다.
      eq("if_op@" + cyc, opOf(SimulateMain.readPin(s, "if_pc")), SimulateMain.readPin(s, "if_op"));
      eq("id_op@" + cyc, opOf(SimulateMain.readPin(s, "id_pc")), SimulateMain.readPin(s, "id_op"));

      // (2) stall 다음 사이클의 EX는 NOP 거품(op=0).
      if (prevStall == 1) {
        eq("ex_op(거품)@" + cyc, 0, SimulateMain.readPin(s, "ex_op"));
        sawBubble = true;
      }
      prevStall = SimulateMain.readPin(s, "stall");
    }
    if (!sawBubble) throw new AssertionError("FAIL stall 거품을 한 번도 못 봄 (테스트 무의미)");

    System.out.println("PASS - pipeline opcode 스레딩 (PP6a IF/ID opcode=instr[15:11] 추적 + EX 거품=NOP)");
    return 0;
  }

  /** pc가 가리키는 명령의 opcode(상위5비트). 프로그램 범위 밖은 0(NOP). */
  private static int opOf(long pc) {
    if (pc < 0 || pc >= PROGRAM.length) return 0;
    return (int) ((PROGRAM[(int) pc] >> 11) & 0x1F);
  }

  private static void reset(CircuitState s) {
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
