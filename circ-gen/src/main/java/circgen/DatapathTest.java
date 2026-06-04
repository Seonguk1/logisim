package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 데이터패스 테스트 (P1.5) — 단일사이클 CPU 코어 결선 검증.
 *
 * <p>전략: Java가 "소프트웨어 제어기"가 되어 datapath의 opcode/zf/cf 출력을 읽고
 * {@link #decode}로 제어신호 9개를 구동, 1틱씩 명령을 실행한다. ROM에 박힌 검증
 * 프로그램을 끝까지 돌린 뒤 최종 상태(R0~R3·sp·플래그·pc)를 P0 오라클 결과와 대조.
 * 이 decode 표가 곧 P2 회로 디코더의 명세가 된다.
 *
 * <p>회로: {@code examples/cpu/datapath.json} (프로그램 내장). 오라클: {@code isa_sim.py}.
 */
public final class DatapathTest {
  private static final String JSON_PATH = "examples/cpu/datapath.json";
  private static final String CIRCUIT = "datapath";

  // opcode (isa_sim.py와 동일 순서)
  private static final int NOP = 0, HALT = 1, MOV = 2, LI = 3, LD = 4, ST = 5,
      ADD = 6, SUB = 7, AND = 8, OR = 9, XOR = 10, CMP = 11, SHL = 12, SHR = 13,
      JMP = 14, JZ = 15, JNZ = 16, JC = 17, JNC = 18, PUSH = 19, POP = 20,
      CALL = 21, RET = 22;

  // ALU op 선택값
  private static final int A_ADD = 0, A_SUB = 1, A_AND = 2, A_OR = 3,
      A_XOR = 4, A_SHL = 5, A_SHR = 6;

  /** 제어신호 핀 이름 (decode 반환 배열과 같은 순서). */
  private static final String[] CTRL = {
    "reg_we", "win_sel", "alu_op", "flag_we", "pc_src", "sp_src",
    "mem_w", "addr_sel", "din_sel"
  };

  private DatapathTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 리셋
    CircuitState s = setup();
    reset(s);
    // 2. HALT까지 프로그램 실행 (Java 제어기가 opcode→제어신호 구동)
    int steps = execute(s);
    // 3. 최종 상태를 오라클 결과와 대조
    checkFinalState(s, steps);

    System.out.println("PASS - datapath (P1.5 프로그램 ↔ 오라클 일치, steps=" + steps + ")");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  /** rst로 pc·sp·플래그를 0 초기화. 제어신호는 전부 0으로 둔다. */
  private static void reset(CircuitState s) {
    for (String c : CTRL) SimulateMain.setPin(s, c, 0);
    SimulateMain.setPin(s, "rst", 1);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "rst", 0);
    SimulateMain.propagate(s);
  }

  /** opcode==HALT를 만날 때까지 1틱 1명령 실행. 실행한 명령 수 반환. */
  private static int execute(CircuitState s) {
    for (int steps = 1; steps <= 1000; steps++) {
      SimulateMain.propagate(s);
      int op = SimulateMain.readPin(s, "opcode");
      int zf = SimulateMain.readPin(s, "zf");
      int cf = SimulateMain.readPin(s, "cf");
      setControls(s, decode(op, zf, cf));
      tick(s);
      if (op == HALT) return steps;
    }
    throw new AssertionError("FAIL - HALT 못 만남 (무한 루프?)");
  }

  /**
   * 단일사이클 디코더 — opcode(+플래그)로 제어신호 9개 산출.
   * 반환 순서 = {@link #CTRL}: {reg_we, win_sel, alu_op, flag_we, pc_src, sp_src, mem_w, addr_sel, din_sel}.
   *
   * <p>win_sel 0=ALU/1=RAM/2=imm/3=R[rs] · pc_src 0=pc+1/1=pc+2/2=imm/3=RAM
   * · sp_src 0=hold/1=sp-1/2=sp+1 · addr_sel 0=R[rd]/1=R[rs]/2=sp/3=sp-1 · din_sel 0=R[rs]/1=R[rd]/2=pc+2.
   */
  private static int[] decode(int op, int zf, int cf) {
    int[] c = new int[9];  // 전부 0 기본 (NOP/HALT 포함)
    switch (op) {
      case MOV -> { c[0] = 1; c[1] = 3; }
      case LI  -> { c[0] = 1; c[1] = 2; c[4] = 1; }
      case LD  -> { c[0] = 1; c[1] = 1; c[7] = 1; }
      case ST  -> { c[6] = 1; c[7] = 0; c[8] = 0; }
      case ADD -> aluOp(c, A_ADD);
      case SUB -> aluOp(c, A_SUB);
      case AND -> aluOp(c, A_AND);
      case OR  -> aluOp(c, A_OR);
      case XOR -> aluOp(c, A_XOR);
      case SHL -> aluOp(c, A_SHL);
      case SHR -> aluOp(c, A_SHR);
      case CMP -> { c[2] = A_SUB; c[3] = 1; }            // 쓰기 없이 플래그만
      case JMP -> c[4] = 2;
      case JZ  -> c[4] = (zf == 1) ? 2 : 1;
      case JNZ -> c[4] = (zf == 1) ? 1 : 2;
      case JC  -> c[4] = (cf == 1) ? 2 : 1;
      case JNC -> c[4] = (cf == 1) ? 1 : 2;
      case PUSH -> { c[6] = 1; c[7] = 3; c[8] = 1; c[5] = 1; }
      case POP  -> { c[0] = 1; c[1] = 1; c[7] = 2; c[5] = 2; }
      case CALL -> { c[6] = 1; c[7] = 3; c[8] = 2; c[5] = 1; c[4] = 2; }
      case RET  -> { c[4] = 3; c[7] = 2; c[5] = 2; }
      default -> { }                                     // NOP/HALT → pc+1
    }
    return c;
  }

  /** ALU형(rd←ALU(rd,rs), 플래그 갱신) 공통 제어. */
  private static void aluOp(int[] c, int aluSel) {
    c[0] = 1; c[1] = 0; c[2] = aluSel; c[3] = 1;
  }

  private static void setControls(CircuitState s, int[] c) {
    for (int i = 0; i < CTRL.length; i++) SimulateMain.setPin(s, CTRL[i], c[i]);
  }

  private static void tick(CircuitState s) {
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "clk", 1);
    SimulateMain.propagate(s);
  }

  /** P0 오라클(isa_sim.py)이 같은 프로그램에서 낸 최종 상태. */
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
