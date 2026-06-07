package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/** C4 버그격리: GUI 제어경로(버튼→latch_control)를 핀으로 구동. RST 무반응이 제어 버그인지 확인.
 *  버튼 누름 = 핀 1 몇 클럭(래치 set + 카운터 reset 유지) → 0(떼기, 스캔). RST/BLUR/POST == numpy 기대. */
public final class GuiTest {
  private static final String JSON = "../cv/cartoon/conv_gui.json";
  private static int N = 8;

  private GuiTest() {}

  public static int run(String[] args) throws Exception {
    if (args.length > 0) N = Integer.parseInt(args[0]);
    long[] img = new long[N * N];
    for (int i = 0; i < N * N; i++) {
      int r = (i * 7 + 13) & 0xFF, g = (i * 11 + 5) & 0xFF, b = (i * 5 + 99) & 0xFF;
      img[i] = ((long) r << 16) | (g << 8) | b;
    }
    long[] blur1 = colorBoxBlur(img);
    long[] postBlur = posterize(blur1);
    long[] cartoon = edge(postBlur, 48);
    LogisimFile lf = SimulateMain.buildFromJson(JSON);
    SimulateMain.loadRom(lf, "main", img, "IMG");
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit("main"));
    SimulateMain.setPin(st, "rst", 0); SimulateMain.setPin(st, "blurb", 0);
    SimulateMain.setPin(st, "postb", 0); SimulateMain.setPin(st, "edgeb", 0);
    SimulateMain.setPin(st, "thrC", 48);  // 기본 문턱값 (GUI는 EDGE_BASE+Slider; 헤드리스는 핀 고정)
    SimulateMain.setPin(st, "clk", 0); SimulateMain.propagate(st);
    int fails = 0;
    fails += check(press(st, "rst"), img, "RST  (원본)");
    fails += check(press(st, "blurb"), blur1, "BLUR (블러)");
    fails += check(press(st, "postb"), postBlur, "POST (블러 위 포스터화)");
    fails += check(press(st, "edgeb"), cartoon, "EDGE (그 위 외곽선=카툰)");
    if (fails == 0) {
      System.out.println("GUI CTRL TEST PASS — 버튼래치 경로 RST/BLUR/POST/EDGE == numpy 비트일치");
      return 0;
    }
    System.out.println("GUI CTRL TEST FAILED");
    return 1;
  }

  /** 버튼 누름 시뮬: btn=1 몇 클럭(래치 set, start=reset 유지) → btn=0(떼기) → 스캔 opix 수집. */
  private static long[] press(CircuitState st, String btn) {
    SimulateMain.setPin(st, btn, 1);
    for (int i = 0; i < 4; i++) tick(st);
    SimulateMain.setPin(st, btn, 0);
    long[] got = new long[N * N];
    int idx = 0;
    int maxTicks = N * N * 9 + 50;
    for (int t = 0; t < maxTicks && idx < N * N; t++) {
      tick(st);
      if (SimulateMain.readPin(st, "ovalid") == 1) got[idx++] = SimulateMain.readPin(st, "opix") & 0xFFFFFFL;
    }
    for (int t = 0; t < 12; t++) tick(st);
    return got;
  }

  private static void tick(CircuitState st) {
    SimulateMain.setPin(st, "clk", 1); SimulateMain.propagate(st);
    SimulateMain.setPin(st, "clk", 0); SimulateMain.propagate(st);
  }

  private static int check(long[] got, long[] exp, String tag) {
    int fails = 0;
    for (int i = 0; i < N * N; i++) {
      if (got[i] != exp[i]) {
        if (fails < 5) System.out.printf("  [%s] FAIL p=%d exp=%06x got=%06x%n", tag, i, exp[i], got[i]);
        fails++;
      }
    }
    System.out.printf("[%s] fails=%d%n", tag, fails);
    return fails;
  }

  private static long[] colorBoxBlur(long[] img) {
    long[] out = new long[N * N];
    for (int oy = 0; oy < N; oy++) {
      for (int ox = 0; ox < N; ox++) {
        int sr = 0, sg = 0, sb = 0;
        for (int dy = -1; dy <= 1; dy++) {
          for (int dx = -1; dx <= 1; dx++) {
            int nx = ((ox + dx) % N + N) % N, ny = ((oy + dy) % N + N) % N;
            long px = img[ny * N + nx];
            sr += (int) ((px >> 16) & 0xFF);
            sg += (int) ((px >> 8) & 0xFF);
            sb += (int) (px & 0xFF);
          }
        }
        out[oy * N + ox] = ((long) (sr / 9) << 16) | ((sg / 9) << 8) | (sb / 9);
      }
    }
    return out;
  }

  private static long[] posterize(long[] img) {
    long[] out = new long[N * N];
    for (int i = 0; i < N * N; i++) {
      int r = pz((int) ((img[i] >> 16) & 0xFF));
      int g = pz((int) ((img[i] >> 8) & 0xFF));
      int b = pz((int) (img[i] & 0xFF));
      out[i] = ((long) r << 16) | (g << 8) | b;
    }
    return out;
  }

  private static int pz(int c) {
    int m = c & 0xE0;
    return m | (m >> 3);
  }

  private static long[] edge(long[] in, int c) {
    long[] out = new long[N * N];
    for (int oy = 0; oy < N; oy++) {
      for (int ox = 0; ox < N; ox++) {
        int mn = 255, mx = 0;
        for (int dy = -1; dy <= 1; dy++) {
          for (int dx = -1; dx <= 1; dx++) {
            int nx = ((ox + dx) % N + N) % N, ny = ((oy + dy) % N + N) % N;
            int gg = (int) ((in[ny * N + nx] >> 8) & 0xFF);
            if (gg < mn) mn = gg;
            if (gg > mx) mx = gg;
          }
        }
        out[oy * N + ox] = ((mx - mn) > c) ? 0L : in[oy * N + ox];
      }
    }
    return out;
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
