package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 레지스터 파일 테스트 (P1.2) — R0–R3 (16비트), 읽기 2포트 + 쓰기 1포트.
 *
 * <p>의도 고정: rst로 0 초기화 / we=1·wsel=i·win 후 클럭이면 R_i←win / 평시 hold /
 * rsel_a·rsel_b로 두 레지스터 동시 읽기. 클럭 구동이라 쓰기→틱→읽기로 검증.
 *
 * <p>회로: {@code examples/cpu/regfile.json}.
 */
public final class RegfileTest {
  private static final String JSON_PATH = "examples/cpu/regfile.json";
  private static final String CIRCUIT = "regfile";

  private RegfileTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 리셋
    CircuitState s = setup();
    reset(s);
    // 2. 리셋 후 전부 0
    for (int i = 0; i < 4; i++) eq("reset R" + i, 0, readA(s, i));
    // 3. 각 레지스터에 다른 값 쓰고 양 포트로 읽기
    int[] vals = {0x1111, 0x2222, 0x3333, 0x4444};
    for (int i = 0; i < 4; i++) write(s, i, vals[i]);
    for (int i = 0; i < 4; i++) {
      eq("portA R" + i, vals[i], readA(s, i));
      eq("portB R" + i, vals[i], readB(s, i));
    }
    // 4. 덮어쓰기
    write(s, 2, 0xABCD);
    eq("overwrite R2", 0xABCD, readA(s, 2));
    // 5. we=0이면 클럭이 와도 안 바뀜
    SimulateMain.setPin(s, "we", 0);
    SimulateMain.setPin(s, "wsel", 0);
    SimulateMain.setPin(s, "win", 0xFFFF);
    tick(s);
    eq("we=0 no-write R0", vals[0], readA(s, 0));

    System.out.println("PASS - regfile (reset/write/2-port read/overwrite/we-gate)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static void reset(CircuitState s) {
    SimulateMain.setPin(s, "we", 0);
    SimulateMain.setPin(s, "rst", 1);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "rst", 0);
    SimulateMain.propagate(s);
  }

  private static void write(CircuitState s, int sel, int val) {
    SimulateMain.setPin(s, "we", 1);
    SimulateMain.setPin(s, "wsel", sel);
    SimulateMain.setPin(s, "win", val);
    tick(s);
  }

  private static void tick(CircuitState s) {
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "clk", 1);
    SimulateMain.propagate(s);
  }

  private static int readA(CircuitState s, int sel) {
    SimulateMain.setPin(s, "rsel_a", sel);
    SimulateMain.propagate(s);
    return SimulateMain.readPin(s, "rout_a");
  }

  private static int readB(CircuitState s, int sel) {
    SimulateMain.setPin(s, "rsel_b", sel);
    SimulateMain.propagate(s);
    return SimulateMain.readPin(s, "rout_b");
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
