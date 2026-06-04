package circgen;

import com.cburch.logisim.file.HeadlessExporter;
import com.cburch.logisim.file.LogisimFile;

import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.file.Path;

/**
 * 데모용 .circ 생성기 — 프로그램(.mem)을 명령 ROM에 구운 채로 .circ를 내보낸다.
 *
 * <p>GUI에서 ROM 2개에 일일이 이미지를 로드하지 않고 "열고 실행만" 하도록, cpu.json을 빌드한
 * 뒤 .mem을 datapath의 명령 ROM에 주입({@link SimulateMain#loadRomFromMem})하고 직렬화한다.
 *
 * <p>사용: {@code java circgen.BuildDemo <cpu.json> <prog.mem> <out.circ>}
 */
public final class BuildDemo {
  private static final String DATAPATH = "datapath";  // 명령 ROM이 있는 회로

  private BuildDemo() {}

  public static void main(String[] args) throws Exception {
    if (args.length < 3) {
      System.err.println("Usage: java circgen.BuildDemo <cpu.json> <prog.mem> <out.circ>");
      System.exit(2);
    }
    // 1. cpu.json 빌드 → 2. 프로그램을 명령 ROM에 주입 → 3. .circ로 직렬화
    LogisimFile lf = SimulateMain.buildFromJson(args[0]);
    SimulateMain.loadRomFromMem(lf, DATAPATH, Path.of(args[1]));
    try (OutputStream out = new FileOutputStream(args[2])) {
      HeadlessExporter.write(lf, out, lf.getLoader());
    }
    System.out.println("Wrote " + args[2] + " (프로그램이 ROM에 구워짐)");
  }
}
