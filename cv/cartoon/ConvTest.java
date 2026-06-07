package circgen;

import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.file.LogisimFile;

/** C2 검증: 컬러 conv_core 두 커널 == numpy. blur=1 → R/G/B 채널별 3×3 box(wrap,//9), blur=0 → 원본 컬러. */
public final class ConvTest {
  private static final String JSON = "../cv/cartoon/conv_core.json";
  private static final int N = 8;

  private ConvTest() {}

  public static int run(String[] args) throws Exception {
    // 1. 합성 24bit 컬러 이미지 + 두 모드 오라클
    long[] img = new long[N * N];
    for (int i = 0; i < N * N; i++) {
      int r = (i * 7 + 13) & 0xFF, g = (i * 11 + 5) & 0xFF, b = (i * 5 + 99) & 0xFF;
      img[i] = ((long) r << 16) | (g << 8) | b;
    }
    long[] expBox = colorBoxBlur(img);
    long[] expPost = posterize(img);
    long[] expEdge = edge(img, 8);
    long[] expEdge40 = edge(img, 40);  // 문턱값 외부주입 검증: C 키우면 외곽선 줄어듦
    // identity = 원본 그대로
    // 2. 다섯 모드 실행·비교 (blur, identity, posterize, edge C=8, edge C=40)
    int rBox = runMode(img, 1, 0, 0, 0, expBox, "BLUR(color box)");
    int rId = runMode(img, 0, 0, 0, 0, img, "IDENTITY(원본 컬러)");
    int rPost = runMode(img, 0, 1, 0, 0, expPost, "POSTERIZE(상위3비트)");
    int rEdge = runMode(img, 0, 0, 1, 8, expEdge, "EDGE(adaptiveThreshold C=8)");
    int rEdge40 = runMode(img, 0, 0, 1, 40, expEdge40, "EDGE(문턱 C=40, thrC 외부주입)");
    // 3. 판정
    if (rBox == 0 && rId == 0 && rPost == 0 && rEdge == 0 && rEdge40 == 0) {
      System.out.println("CONV TEST PASS — box & identity & posterize & edge(C=8,40) 모두 == numpy 비트일치");
      return 0;
    }
    System.out.println("CONV TEST FAILED");
    return 1;
  }

  /** 한 모드 실행: blur/post/edge/thrC 핀 세팅 → start 펄스 → ovalid마다 opix(24bit) 수집 → exp와 비교. */
  private static int runMode(long[] img, int blur, int post, int edge, int thrC, long[] exp, String tag) throws Exception {
    LogisimFile lf = SimulateMain.buildFromJson(JSON);
    SimulateMain.loadRom(lf, "main", img, "IMG");
    CircuitState st = SimulateMain.newState(lf, lf.getCircuit("main"));
    SimulateMain.setPin(st, "blur", blur);
    SimulateMain.setPin(st, "post", post);
    SimulateMain.setPin(st, "edge", edge);
    SimulateMain.setPin(st, "thrC", thrC);
    SimulateMain.setPin(st, "clk", 0); SimulateMain.setPin(st, "start", 1); SimulateMain.propagate(st);
    SimulateMain.setPin(st, "clk", 1); SimulateMain.propagate(st);
    SimulateMain.setPin(st, "start", 0); SimulateMain.setPin(st, "clk", 0); SimulateMain.propagate(st);
    long[] got = new long[N * N];
    int idx = 0;
    int maxTicks = N * N * 9 + 50;
    for (int t = 0; t < maxTicks && idx < N * N; t++) {
      SimulateMain.setPin(st, "clk", 1); SimulateMain.propagate(st);
      SimulateMain.setPin(st, "clk", 0); SimulateMain.propagate(st);
      if (SimulateMain.readPin(st, "ovalid") == 1) got[idx++] = SimulateMain.readPin(st, "opix") & 0xFFFFFFL;
    }
    int fails = 0;
    for (int i = 0; i < N * N && i < idx; i++) {
      if (got[i] != exp[i]) {
        if (fails < 6) {
          System.out.printf("  [%s] FAIL p=%d exp=%06x got=%06x%n", tag, i, exp[i], got[i]);
        }
        fails++;
      }
    }
    System.out.printf("[%s] collected %d/%d fails=%d%n", tag, idx, N * N, fails);
    return (idx == N * N && fails == 0) ? 0 : 1;
  }

  /** R/G/B 채널별 3×3 박스블러, wrap 경계, 정수 //9 — 회로 오라클. */
  private static long[] colorBoxBlur(long[] img) {
    long[] out = new long[N * N];
    for (int oy = 0; oy < N; oy++) {
      for (int ox = 0; ox < N; ox++) {
        int sr = 0, sg = 0, sb = 0;
        for (int dy = -1; dy <= 1; dy++) {
          for (int dx = -1; dx <= 1; dx++) {
            int nx = ((ox + dx) % N + N) % N;
            int ny = ((oy + dy) % N + N) % N;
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

  /** 채널별 상위3비트 마스크 + 복제(밝기보존): (c&0xE0) | ((c&0xE0)>>3) — 회로 오라클. */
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

  /** EDGE adaptiveThreshold(녹색 프록시): 중앙 녹색이 박스블러 녹색보다 C 어두우면 검은선, 아니면 유지. */
  private static long[] edge(long[] img, int c) {
    long[] mean = colorBoxBlur(img);
    long[] out = new long[N * N];
    for (int i = 0; i < N * N; i++) {
      int meanG = (int) ((mean[i] >> 8) & 0xFF);
      int cenG = (int) ((img[i] >> 8) & 0xFF);
      out[i] = (meanG > cenG + c) ? 0L : img[i];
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
