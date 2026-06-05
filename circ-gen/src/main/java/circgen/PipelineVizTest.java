package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/**
 * 파이프라인 시각화 데이터 테스트 (PP5) — 데모(main)가 보여줄 viz 신호가 의미있는지 고정.
 *
 * <p>의도 고정: PP5에서 pipeline_core가 단계별 pc(if_pc..wb_pc)와 stall을 노출하게 했다.
 * 데모 회로 main은 이 코어를 Clock+Button으로 구동하고, pc 출력을 DotMatrix 격자에,
 * r0..r3를 핀에, stall을 LED에 연결한다. main 자체는 Clock 부품이라 헤드리스 틱이 안 되므로,
 * 데모가 감싸는 바로 그 pipeline_core를 핀으로 구동해 viz 데이터가 진짜인지 검증한다:
 * (1) 파이프라인이 꽉 찬 사이클에 pc가 단계별로 엄격히 감소하는 대각선을 만든다(격자가 대각선을 그림),
 * (2) 동시에 코어가 프로그램을 정확히 실행해 r0..r3 = 5,6,7,8 (오라클 일치).
 *
 * <p>회로: {@code examples/cpu/pipeline.json}의 pipeline_core. 프로그램: 독립 LI 4개 + HALT.
 */
public final class PipelineVizTest {
  private static final String JSON_PATH = "examples/cpu/pipeline.json";
  private static final String CIRCUIT = "pipeline_core";

  /** LI R0,5 / LI R1,6 / LI R2,7 / LI R3,8 / HALT — 의존성 없는 4개. */
  private static final long[] PROGRAM = {6144, 5, 6656, 6, 7168, 7, 7680, 8, 2048};

  private PipelineVizTest() {}

  public static int run(String[] args) throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    SimulateMain.loadRom(lf, "if_stage", PROGRAM, "IMEM");
    CircuitState s = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
    reset(s);

    // 11틱: 파이프라인이 꽉 차 다섯 단계 모두 유효한 명령을 담은 상태.
    for (int i = 0; i < 11; i++) tick(s);
    SimulateMain.propagate(s);

    long ifpc = SimulateMain.readPin(s, "if_pc");
    long idpc = SimulateMain.readPin(s, "id_pc");
    long expc = SimulateMain.readPin(s, "ex_pc");
    long mempc = SimulateMain.readPin(s, "mem_pc");
    long wbpc = SimulateMain.readPin(s, "wb_pc");

    // (1) 단계별 pc가 엄격히 감소 = 파이프라인 대각선 (IF 최신 → WB 최오래). 격자가 대각선을 그림.
    boolean diagonal = ifpc > idpc && idpc > expc && expc > mempc && mempc > wbpc;
    if (!diagonal) {
      throw new AssertionError(
          "FAIL pc 대각선 아님 IF=" + ifpc + " ID=" + idpc + " EX=" + expc
          + " MEM=" + mempc + " WB=" + wbpc);
    }

    // (2) 코어가 프로그램을 정확히 실행 — viz가 진짜 실행을 비춤.
    eq("R0", 5, SimulateMain.readPin(s, "r0"));
    eq("R1", 6, SimulateMain.readPin(s, "r1"));
    eq("R2", 7, SimulateMain.readPin(s, "r2"));
    eq("R3", 8, SimulateMain.readPin(s, "r3"));

    System.out.println("PASS - pipeline viz (PP5 단계별 pc 대각선 "
        + ifpc + ">" + idpc + ">" + expc + ">" + mempc + ">" + wbpc
        + " + r0..r3=5,6,7,8 실행 일치)");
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
