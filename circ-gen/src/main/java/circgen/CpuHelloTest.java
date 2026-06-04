package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

import java.nio.file.Path;

/**
 * "Hello, World!" end-to-end 테스트 (P6) — 고급코드 → MMIO 터미널 출력.
 *
 * <p>cc.py가 hello.c({@code print("Hello, World!\n");})를 컴파일한 hello.mem을 CPU에 적재하고
 * clk/rst만으로 자율 실행한다. 매 사이클 TTY 버스(tty_we·tty_data)를 캡처해, CPU가 회로의
 * MMIO 포트로 내보낸 바이트열이 정확히 "Hello, World!\n"인지 확인한다. (GUI에선 이 바이트가
 * TTY 화면에 글자로 떠 — 그 픽셀 렌더링만 앱 전용, 바이트열은 여기서 검증.)
 *
 * <p>회로: {@code examples/cpu/cpu.json}. 프로그램: {@code examples/cpu/hello.mem}(컴파일 산출물).
 */
public final class CpuHelloTest {
  private static final String JSON_PATH = "examples/cpu/cpu.json";
  private static final String MEM_PATH = "examples/cpu/hello.mem";
  private static final String CPU = "cpu";
  private static final String DATAPATH = "datapath";
  private static final int HALT = 1;
  private static final String EXPECTED = "Hello, World!\n";

  private CpuHelloTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + 컴파일된 hello.mem 적재
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRomFromMem(lf, DATAPATH, Path.of(MEM_PATH));
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CPU));
    // 2. 자율 실행하며 TTY 버스 캡처
    reset(s);
    String got = executeCapturingTty(s);
    // 3. 출력 바이트열 대조
    if (!EXPECTED.equals(got)) {
      throw new AssertionError("FAIL tty out\n  exp=" + escape(EXPECTED) + "\n  got=" + escape(got));
    }

    System.out.println("PASS - hello (P6 hello.c→회로 MMIO 출력 = " + escape(got) + ")");
    return 0;
  }

  private static void reset(CircuitState s) {
    SimulateMain.setPin(s, "rst", 1);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "rst", 0);
    SimulateMain.propagate(s);
  }

  /** HALT까지 1틱 1명령 실행. 각 사이클 tty_we=1이면 tty_data를 출력으로 수집. */
  private static String executeCapturingTty(CircuitState s) {
    StringBuilder sb = new StringBuilder();
    for (int steps = 1; steps <= 50000; steps++) {
      SimulateMain.propagate(s);
      int op = SimulateMain.readPin(s, "opcode");
      if (SimulateMain.readPin(s, "tty_we") == 1) {       // 이 명령이 MMIO 쓰기
        sb.append((char) SimulateMain.readPin(s, "tty_data"));
      }
      tick(s);
      if (op == HALT) return sb.toString();
    }
    throw new AssertionError("FAIL - HALT 못 만남");
  }

  private static void tick(CircuitState s) {
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "clk", 1);
    SimulateMain.propagate(s);
  }

  private static String escape(String s) {
    return "\"" + s.replace("\n", "\\n") + "\"";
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
