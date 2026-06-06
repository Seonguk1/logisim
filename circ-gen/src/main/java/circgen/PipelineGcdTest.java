package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 파이프라인 실제 프로그램 테스트 (PP4a) — gcd 루프가 파이프라인에서 정확히 실행.
 *
 * <p>의도 고정: while+if+sub로 된 gcd(스택 불필요)가 데이터·제어·플래그 해저드를 모두 거쳐
 * 파이프라인에서 단일사이클과 같은 결과를 낸다. 진짜 멀티명령 프로그램이 도는지 검증.
 * gcd(36,24)=12. (어셈블리는 asm.py로 어셈블한 기계어.)
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 main 회로(5단계가 보이는 데모 = 단일 소스). 오라클: isa_sim과 동일(R0=R1=12).
 */
public final class PipelineGcdTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "main";

  /** gcd(36,24): while(R0!=R1){ if(R0<R1) R1-=R0 else R0-=R1 }. asm.py 어셈블 결과. */
  private static final long[] PROGRAM = {
    6144, 36, 6656, 24, 22656, 30720, 15, 34816, 12,
    14464, 28672, 4, 14848, 28672, 4, 2048
  };

  private PipelineGcdTest() {}

  public static int run(String[] args) throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRom(lf, "if_stage", PROGRAM, "IMEM");
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
    reset(s);
    for (int i = 0; i < 120; i++) tick(s);
    SimulateMain.propagate(s);
    eq("R0(gcd)", 12, SimulateMain.readPin(s, "r0"));
    eq("R1(gcd)", 12, SimulateMain.readPin(s, "r1"));

    System.out.println("PASS - pipeline gcd (PP4a 진짜 루프 프로그램 ↔ 오라클 gcd(36,24)=12)");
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
