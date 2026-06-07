package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 파이프라인 데모 프로그램 테스트 (PP8) — 출시될 .circ에 구워진 프로그램 자체가 6×7=42를 낸다.
 *
 * <p>의도 고정: 시연용 pipeline.circ를 Logisim에서 열어 클럭만 주면(loadRom 주입 없이) 구워진
 * IMEM 프로그램이 그대로 실행돼야 한다. 프로그램(multiply.asm): 7을 6번 더해 곱한다 —
 * LI R0,0 / LI R1,7 / LI R2,6 / LI R3,1 / loop: ADD R0,R1 / SUB R2,R3 / JNZ loop / HALT.
 * 루프라 분기 redirect/flush + 데이터 해저드 stall이 발생하고, R0이 0→7→…→42로 누적돼
 * HexDigit에 표시된다. 다른 테스트는 loadRom으로 자기 프로그램을 주입하므로 이 테스트만이
 * "구워진 데모"를 검증한다(데모=테스트 단일 소스).
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 main 회로(구워진 IMEM). 오라클: isa_sim과 동일(R0=42,R2=0).
 */
public final class PipelineDemoTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "main";

  private PipelineDemoTest() {}

  public static int run(String[] args) throws Exception {
    // 주입 없이 — 구워진 IMEM 그대로 실행.
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
    reset(s);

    boolean sawStall = false;
    for (int i = 0; i < 250; i++) {       // 루프 6회 + 분기/stall로 길어 넉넉히
      tick(s);
      if (SimulateMain.readPin(s, "stall") == 1) sawStall = true;
    }
    SimulateMain.propagate(s);

    eq("R0(6x7)", 42, SimulateMain.readPin(s, "r0"));
    eq("R1(addend)", 7, SimulateMain.readPin(s, "r1"));
    eq("R2(count)", 0, SimulateMain.readPin(s, "r2"));
    if (!sawStall) {
      throw new AssertionError("FAIL stall 미발생 — 루프 의존성/분기에 거품이 있어야 함");
    }

    System.out.println("PASS - pipeline 데모 (PP8 구워진 6×7=42 반복덧셈 루프, 분기flush+stall 시연)");
    return 0;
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
