package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 8-bit ALU 동작 검증 (HW#08). 의도 고정용 test-first 스펙.
 *
 * <p>회로: {@code examples/alu_8bit.json}, top circuit {@code ALU}.
 * 핀: 입력 A(8), B(8), OPCODE(4); 출력 Y(8), OVERFLOW(1).
 *
 * <p>OPCODE = OP3 OP2 OP1 OP0 (MSB first). 명세(12_practice.pdf p.4):
 * <pre>
 *   OP3=0 → 가감산기: OP0=0 덧셈(A+B), OP0=1 뺄셈(A-B, 2의 보수)
 *   OP3=1 → 비교기:   결과비트 = (AEBO·OP0) | (ALBO·OP1) | (AGBO·OP2),
 *                      AEBO=(A==B), ALBO=(A<B), AGBO=(A>B) — unsigned magnitude.
 *                      1비트 결과를 8비트로 zero-extend.
 *   OVERFLOW = 가감산기의 최상위 캐리아웃 (SUBTRACT=OP0 기준, MUX와 무관하게 직결).
 * </pre>
 *
 * <p>in-scope opcode (논리연산 !A/A&amp;B/A|B 는 명세상 취소선이라 제외):
 * 0000 A+B, 0001 A-B, 1000 0, 1001 A==B, 1010 A&lt;B, 1011 A&lt;=B,
 * 1100 A&gt;B, 1101 A&gt;=B, 1110 A!=B, 1111 1.
 */
public final class AluTest {
  private static final String JSON_PATH = "examples/alu_8bit.json";
  private static final String CIRCUIT_NAME = "main";

  /** 검증할 opcode 집합 (in-scope). */
  private static final int[] OPCODES = {
      0b0000, // A+B
      0b0001, // A-B
      0b1000, // 0
      0b1001, // A==B
      0b1010, // A<B
      0b1011, // A<=B
      0b1100, // A>B
      0b1101, // A>=B
      0b1110, // A!=B
      0b1111, // 1
  };

  /** 경계값 + unsigned/signed 구분 케이스를 포함한 피연산자 그리드. */
  private static final int[] VALS = {
      0, 1, 2, 15, 64, 100, 127, 128, 129, 200, 254, 255,
  };

  private AluTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 회로 1회 빌드 + 시뮬 상태 준비
    CircuitState state = setup();
    // 2. in-scope opcode x 피연산자 그리드 전수 검증
    int checks = verifyAll(state);
    // 3. PASS 보고
    System.out.println("PASS - " + checks + " ALU checks ("
        + OPCODES.length + " opcodes x " + (VALS.length * VALS.length) + " operand pairs)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    Circuit circuit = lf.getCircuit(CIRCUIT_NAME);
    if (circuit == null) {
      throw new AssertionError("circuit '" + CIRCUIT_NAME + "' not found in " + JSON_PATH);
    }
    return SimulateMain.newState(lf, circuit);
  }

  private static int verifyAll(CircuitState state) {
    int checks = 0;
    for (int op : OPCODES) {
      for (int a : VALS) {
        for (int b : VALS) {
          SimulateMain.setPin(state, "A", a);
          SimulateMain.setPin(state, "B", b);
          SimulateMain.setPin(state, "OPCODE", op);
          SimulateMain.propagate(state);

          int y = SimulateMain.readPin(state, "Y");
          int ovf = SimulateMain.readPin(state, "OVERFLOW");

          assertEquals(expectedY(a, b, op), y, "Y", a, b, op);
          assertEquals(expectedOvf(a, b, op), ovf, "OVERFLOW", a, b, op);
          checks += 2;
        }
      }
    }
    return checks;
  }

  // === 레퍼런스 모델 (명세를 코드로 고정) ===

  static int expectedY(int a, int b, int op) {
    int op0 = op & 1, op1 = (op >> 1) & 1, op2 = (op >> 2) & 1, op3 = (op >> 3) & 1;
    if (op3 == 1) {
      int eq = (a == b) ? 1 : 0;
      int lt = (a < b) ? 1 : 0;   // a,b 는 0..255 → unsigned 비교
      int gt = (a > b) ? 1 : 0;
      int bit = (eq & op0) | (lt & op1) | (gt & op2);
      return bit & 0xFF;          // 1비트 결과 → zero-extend
    }
    return adderResult(a, b, op0) & 0xFF;
  }

  static int expectedOvf(int a, int b, int op) {
    int op0 = op & 1;
    return (adderResult(a, b, op0) >> 8) & 1;   // MSB 캐리아웃
  }

  /** A + (sub? ~B : B) + sub. 9비트 결과(캐리 포함) 반환. */
  private static int adderResult(int a, int b, int sub) {
    int addB = (sub == 1) ? ((~b) & 0xFF) : b;
    return a + addB + sub;
  }

  // === assertion ===

  private static void assertEquals(int expected, int actual, String pin, int a, int b, int op) {
    if (expected != actual) {
      throw new AssertionError(String.format(
          "FAIL [%s] A=%d B=%d OPCODE=%s : expected=%d got=%d",
          pin, a, b, bin4(op), expected, actual));
    }
  }

  private static String bin4(int op) {
    return String.format("%4s", Integer.toBinaryString(op)).replace(' ', '0');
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
