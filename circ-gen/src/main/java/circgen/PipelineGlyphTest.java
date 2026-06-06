package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 글자판 폰트 ROM 테스트 (PP6b) — op_glyph가 opcode를 올바른 mnemonic 비트맵으로 변환.
 *
 * <p>의도 고정: op_glyph는 opcode(5b)를 받아 행 ROM 7개로 mnemonic 글자(5×7 폰트)를
 * DotMatrix 행 패턴으로 출력한다. ROM 주소지정(opcode→행)·내용이 gen_font.py가 만든 폰트와
 * 일치하는지 검증한다(픽셀 배치는 GUI 확인). 대표 opcode 3개(NOP/LI/ADD)의 행0·행6 패턴을 고정.
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 op_glyph. 기대값: gen_font.py 출력.
 */
public final class PipelineGlyphTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "op_glyph";

  /** {opcode, col0 기대, col4 기대} — gen_font.py 열테이블에서. NOP·LI·ADD. col0=글자0 맨왼쪽 열. */
  private static final int[][] CASES = {
    {0, 63, 63},   // NOP — N 좌측 풀열(6비트)
    {3, 63, 1},    // LI  — L 좌측 풀열, L 5번째 열은 바닥만(bit0=아래행 → 1)
    {6, 31, 31},   // ADD — A 양끝 기둥(상하반전 후)
  };

  private PipelineGlyphTest() {}

  public static int run(String[] args) throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));

    for (int[] c : CASES) {
      SimulateMain.setPin(s, "opcode", c[0]);
      SimulateMain.propagate(s);
      eq("op" + c[0] + " col0", c[1], SimulateMain.readPin(s, "col0"));
      eq("op" + c[0] + " col4", c[2], SimulateMain.readPin(s, "col4"));
    }

    System.out.println("PASS - 글자판 폰트 (PP6b op_glyph opcode→mnemonic 비트맵 NOP/LI/ADD 일치)");
    return 0;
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
