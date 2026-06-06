package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.FileReader;

/**
 * 숫자 인식기 코어 헤드리스 테스트 (순차, 클럭 구동) — 의도 고정.
 *
 * <p>oracle({@code digit_data.json})의 각 16x16 이진 이미지를 ROM "IMG"에 loadRom으로 주입하고,
 * rst 토글 후 256클럭 누산하면 score0..9 가 oracle 정수 점수와 일치하고 digit이 argmax와 일치.
 * MAC 누산 + argmax 전 과정을 회로가 정확히(비트일치) 수행함을 검증. 회로: {@code ../cv/digit_core.json}.
 */
public final class DigitTest {
  private static final String JSON_PATH = "../cv/digit_core.json";
  private static final String DATA_PATH = "../cv/digit_data.json";
  private static final String CIRCUIT = "main";
  private static final int N = 256;
  private static final int K = 10;

  private DigitTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 회로(JSON) 빌드 — 이미지 ROM은 케이스별 주입하므로 lf 한 번만 빌드
    LogisimFile lf = SimulateMain.buildFromJson(JSON_PATH);
    JsonArray oracle =
        JsonParser.parseReader(new FileReader(DATA_PATH)).getAsJsonObject().getAsJsonArray("oracle");
    // 2. oracle 케이스별: 이미지 주입 → 새 상태 → 256클럭 → score/digit 대조
    int n = 0;
    for (JsonElement el : oracle) {
      JsonObject o = el.getAsJsonObject();
      SimulateMain.loadRom(lf, CIRCUIT, packImage(o.getAsJsonArray("input")), "IMG");
      CircuitState state = SimulateMain.newState(lf, lf.getCircuit(CIRCUIT));
      classify(state);
      JsonArray sc = o.getAsJsonArray("scores");
      for (int c = 0; c < K; c++) {
        int got = signed16(SimulateMain.readPin(state, "score" + c));
        int exp = sc.get(c).getAsInt();
        if (got != exp) throw new AssertionError("FAIL case" + n + " score" + c + " exp=" + exp + " got=" + got);
      }
      int gotD = SimulateMain.readPin(state, "digit");
      int expD = o.get("argmax").getAsInt();
      if (gotD != expD) throw new AssertionError("FAIL case" + n + " digit exp=" + expD + " got=" + gotD);
      n++;
    }
    System.out.println("PASS - " + n + " digit cases (scores + digit)");
    return 0;
  }

  /** 256픽셀 이진 이미지 → ROM "IMG" 워드열(픽셀당 1워드, 0/1). */
  private static long[] packImage(JsonArray input) {
    long[] img = new long[N];
    for (int k = 0; k < N; k++) img[k] = input.get(k).getAsInt() != 0 ? 1 : 0;
    return img;
  }

  /** rst 토글로 카운터·누산기 0 → 256클럭 누산. */
  private static void classify(CircuitState state) {
    SimulateMain.setPin(state, "rst", 1);
    SimulateMain.setPin(state, "clk", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "rst", 0);
    SimulateMain.propagate(state);
    for (int t = 0; t < N; t++) tick(state);
  }

  private static void tick(CircuitState state) {
    SimulateMain.setPin(state, "clk", 0);
    SimulateMain.propagate(state);
    SimulateMain.setPin(state, "clk", 1);
    SimulateMain.propagate(state);
  }

  private static int signed16(int v) {
    return v >= 32768 ? v - 65536 : v;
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
