package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * MEM 단계 테스트 (PP1d) — 메모리 접근: 제어워드의 mem_w로 데이터 RAM 읽기/쓰기.
 *
 * <p>의도 고정: ctrl_word의 mem_w(비트11)=1·clk↑이면 RAM[addr]←store_data(ST),
 * 평시 ram_dout=RAM[addr](LD, 비동기 읽기). 단일사이클 data_ram 재사용.
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 mem_stage.
 */
public final class MemStageTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "mem_stage";
  private static final int ST = 2048;   // ST 제어워드(mem_w=1)

  private MemStageTest() {}

  public static int run(String[] args) throws Exception {
    CircuitState s = setup();
    // 1. ST: RAM[0x10] ← 42 (mem_w=1, 클럭)
    SimulateMain.setPin(s, "ctrl_word", ST);
    SimulateMain.setPin(s, "addr", 0x10);
    SimulateMain.setPin(s, "store_data", 42);
    tick(s);
    // 2. LD: ram_dout = RAM[0x10] = 42 (mem_w=0, 비동기)
    SimulateMain.setPin(s, "ctrl_word", 0);
    SimulateMain.setPin(s, "addr", 0x10);
    SimulateMain.propagate(s);
    eq("ld @0x10", 42, SimulateMain.readPin(s, "ram_dout"));

    System.out.println("PASS - mem_stage (제어워드 mem_w로 데이터RAM 쓰기/읽기)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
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
