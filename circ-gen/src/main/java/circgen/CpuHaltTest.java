package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

import java.nio.file.Path;

/**
 * HALT 정지 테스트 (P6 버그픽스) — HALT을 만나면 CPU가 그 자리에서 멈춰야 한다.
 *
 * <p>의도 고정: HALT 명령을 실행한 뒤 PC가 더 이상 증가하지 않고(=정지), 추가 클럭을 줘도
 * 상태가 고정되어야 한다. 정지가 없으면 PC가 ROM 끝을 지나 한 바퀴 돌아(wrap) 프로그램이
 * 반복 실행된다(터미널에 출력이 반복되는 증상). hello.mem으로 HALT까지 간 뒤 100틱을 더 줘서
 * PC가 고정되고 추가 출력(tty_we)이 없음을 확인.
 *
 * <p>회로: {@code examples/cpu/cpu.json}. 프로그램: {@code examples/cpu/hello.mem}.
 */
public final class CpuHaltTest {
  private static final String JSON_PATH = "examples/cpu/cpu.json";
  private static final String MEM_PATH = "examples/cpu/hello.mem";
  private static final String CPU = "cpu";
  private static final String DATAPATH = "datapath";
  private static final int HALT = 1;

  private CpuHaltTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 빌드 + hello 적재 + 리셋
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRomFromMem(lf, DATAPATH, Path.of(MEM_PATH));
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CPU));
    reset(s);
    // 2. HALT까지 실행
    runToHalt(s);
    int pcAtHalt = SimulateMain.readPin(s, "pc");
    // 3. 추가 클럭 100틱 — PC가 고정되고 추가 출력이 없어야 함
    for (int i = 0; i < 100; i++) {
      tick(s);
      SimulateMain.propagate(s);
      int pc = SimulateMain.readPin(s, "pc");
      if (pc != pcAtHalt) {
        throw new AssertionError("FAIL - HALT 후 PC가 움직임 (정지 안 함): "
            + pcAtHalt + " → " + pc + " (i=" + i + ")");
      }
      if (SimulateMain.readPin(s, "tty_we") == 1) {
        throw new AssertionError("FAIL - HALT 후 추가 출력 발생 (i=" + i + ")");
      }
    }

    System.out.println("PASS - halt (HALT 후 PC 고정 @" + pcAtHalt + ", 반복 실행 없음)");
    return 0;
  }

  private static void reset(CircuitState s) {
    SimulateMain.setPin(s, "rst", 1);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "rst", 0);
    SimulateMain.propagate(s);
  }

  private static void runToHalt(CircuitState s) {
    for (int steps = 1; steps <= 50000; steps++) {
      SimulateMain.propagate(s);
      int op = SimulateMain.readPin(s, "opcode");
      tick(s);
      if (op == HALT) return;
    }
    throw new AssertionError("FAIL - HALT 못 만남");
  }

  private static void tick(CircuitState s) {
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "clk", 1);
    SimulateMain.propagate(s);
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
