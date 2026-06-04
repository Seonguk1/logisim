package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 데이터 RAM 테스트 (P1.4) — ld/st 백킹 스토어.
 *
 * <p>의도 고정: W=1·Clk↑면 RAM[addr]←din(동기 쓰기) / 평시 Dout=RAM[addr](비동기 읽기).
 * 번지별 독립 보존, 덮어쓰기, 주소만 바꿔도 즉시 읽힘(조합)을 검증.
 * 오라클의 st(클럭 쓰기)/ld(조합 읽기) 의미와 일치.
 *
 * <p>회로: {@code examples/cpu/data_ram.json}.
 */
public final class DataRamTest {
  private static final String JSON_PATH = "examples/cpu/data_ram.json";
  private static final String CIRCUIT = "data_ram";

  private DataRamTest() {}

  public static int run(String[] args) throws Exception {
    CircuitState s = setup();
    // 1. 두 번지에 쓰고 되읽기
    store(s, 0x0010, 0xDEAD);
    store(s, 0x0020, 0xBEEF);
    eq("ld @0x10", 0xDEAD, load(s, 0x0010));
    eq("ld @0x20", 0xBEEF, load(s, 0x0020));
    // 2. 번지 독립성 — 0x20 쓰기가 0x10을 안 건드림
    eq("ld @0x10 again", 0xDEAD, load(s, 0x0010));
    // 3. 덮어쓰기
    store(s, 0x0010, 0x1234);
    eq("overwrite @0x10", 0x1234, load(s, 0x0010));
    // 4. 비동기 읽기 — 클럭 없이 주소만 바꿔도 즉시 반영
    SimulateMain.setPin(s, "w", 0);
    SimulateMain.setPin(s, "addr", 0x0020);
    SimulateMain.propagate(s);
    eq("async read @0x20", 0xBEEF, SimulateMain.readPin(s, "dout"));

    System.out.println("PASS - data_ram (sync write / async read / 번지독립 / overwrite)");
    return 0;
  }

  private static CircuitState setup() throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    return SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
  }

  private static void store(CircuitState s, int addr, int val) {
    SimulateMain.setPin(s, "w", 1);
    SimulateMain.setPin(s, "addr", addr);
    SimulateMain.setPin(s, "din", val);
    SimulateMain.setPin(s, "clk", 0);
    SimulateMain.propagate(s);
    SimulateMain.setPin(s, "clk", 1);
    SimulateMain.propagate(s);
  }

  private static int load(CircuitState s, int addr) {
    SimulateMain.setPin(s, "w", 0);
    SimulateMain.setPin(s, "addr", addr);
    SimulateMain.propagate(s);
    return SimulateMain.readPin(s, "dout");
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
