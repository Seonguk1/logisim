package circgen;

import circgen.emit.Emitter;
import circgen.emit.FactoryRegistry;
import circgen.netlist.Netlist;
import circgen.netlist.NetlistParser;
import circgen.netlist.Validator;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitState;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.comp.ComponentDrawContext;
import com.cburch.logisim.comp.ComponentFactory;
import com.cburch.logisim.data.Bounds;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.proj.Project;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Headless 이미지 export: JSON netlist 파싱 → in-memory LogisimFile 빌드 →
 * 지정 Circuit을 Logisim 자체 컴포넌트 draw 파이프라인으로 PNG 렌더.
 *
 * <p>{@code circgen.Main}과 별도 진입점. {@link Emitter#build}로 LogisimFile을 얻은
 * 다음, {@link Circuit#draw}를 {@link ComponentDrawContext}로 직접 호출 ({@code
 * printerView=true} — Logisim GUI의 "File > Export As Image"와 같은 플래그). 따라서
 * GUI export와 픽셀 단위로 동일한 결과.
 *
 * <p>옵션 5번째 인자로 classes 파일을 주면 PNG 옆에 YOLO 포맷 bounding-box 라벨 파일
 * (.txt) 도 같이 출력. classes 파일의 각 줄은 circ-gen netlist type ({@code AND},
 * {@code Button}, {@code DotMatrix}, ...) 이며 줄 번호가 YOLO class id가 됨. CV
 * 학습 데이터셋 생성용 경로.
 *
 * <p>Headless 주의사항:
 * <ul>
 *   <li>Swing Frame/Canvas는 만들지 않음. {@code ComponentDrawContext.dest}(AWT
 *       Component)는 null.</li>
 *   <li>{@link CircuitState}를 proj/현재 스레드만 가지고 최소 구성. DotMatrix 같은
 *       일부 컴포넌트가 paint 경로에서 {@code state.getPropagator().getTickCount()}를
 *       건드리기 때문에 실제 state가 필요 (printerView 모드에서도).</li>
 *   <li>디스플레이 없는 머신에서는 {@code -Djava.awt.headless=true} 추가.</li>
 * </ul>
 *
 * <p>"전체 흐름이 뭐지?" 궁금하면 {@link #main} 본문만 읽으면 끝.
 */
public final class ExportImage {
  private static final int BORDER_PX = 5;

  private ExportImage() {}

  public static void main(String[] args) throws Exception {
    if (args.length < 2) {
      System.err.println(
          "Usage: java circgen.ExportImage <input.json> <output.png>"
              + " [circuit_name] [scale] [classes_file]");
      System.exit(2);
    }
    String inputJson = args[0];
    String outputPng = args[1];
    String circuitName = args.length > 2 ? args[2] : null;
    double scale = args.length > 3 ? Double.parseDouble(args[3]) : 1.0;
    String classesFile = args.length > 4 ? args[4] : null;

    Netlist netlist = NetlistParser.parseFile(Path.of(inputJson));
    Validator.validate(netlist);
    LogisimFile lf = Emitter.build(netlist);
    Project proj = new Project(lf);

    Circuit circuit = pickCircuit(lf, netlist, circuitName);
    ImageInfo info = export(proj, circuit, Path.of(outputPng), scale);
    System.out.println("Wrote " + outputPng);

    if (classesFile != null) {
      Path labelPath = swapExtension(Path.of(outputPng), ".txt");
      int n = writeYoloLabels(circuit, info, Path.of(classesFile), labelPath);
      System.out.println("Wrote " + labelPath + " (" + n + " labels)");
    }

    // Project spawns a non-daemon Simulator thread that keeps the JVM alive
    // forever in headless usage. Force exit so callers (CLI / Python subprocess)
    // see the process complete.
    System.exit(0);
  }

  private static Circuit pickCircuit(LogisimFile lf, Netlist netlist, String requested) {
    if (requested != null) {
      Circuit c = lf.getCircuit(requested);
      if (c == null) {
        throw new IllegalArgumentException("Circuit not found: " + requested);
      }
      return c;
    }
    String pick = netlist.main() != null ? netlist.main() : "main";
    Circuit c = lf.getCircuit(pick);
    if (c != null) return c;
    if (!lf.getCircuits().isEmpty()) return lf.getCircuits().get(0);
    throw new IllegalStateException("No circuit available to export");
  }

  /** Snapshot of the rendering transform — enough to map world-coord component
   *  bounds into normalized image coordinates for label files. */
  public record ImageInfo(Bounds circuitBounds, double scale, int width, int height) {}

  /** Render a single circuit to a PNG file. Returns the transform info so a
   *  caller can write matching label files. */
  public static ImageInfo export(Project proj, Circuit circuit, Path outputPng, double scale)
      throws Exception {
    Bounds bds = circuit.getBounds().expand(BORDER_PX);
    int width  = (int) Math.round(bds.getWidth()  * scale);
    int height = (int) Math.round(bds.getHeight() * scale);
    if (width <= 0 || height <= 0) {
      throw new IllegalStateException(
          "Computed image size is empty (" + width + "x" + height
              + "). Circuit may have no components.");
    }

    BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g2 = img.createGraphics();
    try {
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                          RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                          RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setColor(Color.white);
      g2.fillRect(0, 0, width, height);
      g2.setColor(Color.black);
      g2.scale(scale, scale);
      g2.translate(-bds.getX(), -bds.getY());

      // CircuitState requires a Project so Propagator can read project options
      // during construction. Thread parameter avoids Simulator dependency.
      CircuitState state = new CircuitState(proj, circuit, null, Thread.currentThread());
      ComponentDrawContext ctx =
          new ComponentDrawContext(/*dest*/ null, circuit, state,
                                   /*base*/ g2, /*g*/ g2, /*printView*/ true);
      circuit.draw(ctx, null);
    } finally {
      g2.dispose();
    }
    ImageIO.write(img, "PNG", outputPng.toFile());
    return new ImageInfo(bds, scale, width, height);
  }

  /** Write YOLO labels for every component whose factory matches a class in
   *  the classes file. Returns the number of labels written. */
  public static int writeYoloLabels(Circuit circuit, ImageInfo info,
                                    Path classesFile, Path output) throws IOException {
    List<String> classNames = readClassesFile(classesFile);
    FactoryRegistry reg = new FactoryRegistry();
    // Map "AND Gate" / "Button" / "DotMatrix" (Logisim factory.getName()) -> class id
    Map<String, Integer> factoryNameToId = new HashMap<>();
    for (int i = 0; i < classNames.size(); i++) {
      ComponentFactory f = reg.get(classNames.get(i));
      factoryNameToId.put(f.getName(), i);
    }

    Bounds bds = info.circuitBounds();
    StringBuilder sb = new StringBuilder();
    int count = 0;
    for (Component comp : circuit.getNonWires()) {
      Integer classId = factoryNameToId.get(comp.getFactory().getName());
      if (classId == null) continue;

      Bounds cb = comp.getBounds();
      double xImg = (cb.getX()      - bds.getX()) * info.scale();
      double yImg = (cb.getY()      - bds.getY()) * info.scale();
      double wImg = cb.getWidth()  * info.scale();
      double hImg = cb.getHeight() * info.scale();

      double cxNorm = (xImg + wImg / 2.0) / info.width();
      double cyNorm = (yImg + hImg / 2.0) / info.height();
      double wNorm  = wImg / info.width();
      double hNorm  = hImg / info.height();

      sb.append(String.format(Locale.ROOT, "%d %.6f %.6f %.6f %.6f%n",
                              classId, cxNorm, cyNorm, wNorm, hNorm));
      count++;
    }
    Files.writeString(output, sb.toString());
    return count;
  }

  private static List<String> readClassesFile(Path file) throws IOException {
    List<String> out = new ArrayList<>();
    for (String line : Files.readAllLines(file)) {
      String t = line.trim();
      if (t.isEmpty() || t.startsWith("#")) continue;
      out.add(t);
    }
    return out;
  }

  private static Path swapExtension(Path p, String newExt) {
    String fn = p.getFileName().toString();
    int dot = fn.lastIndexOf('.');
    String base = dot > 0 ? fn.substring(0, dot) : fn;
    return p.resolveSibling(base + newExt);
  }
}
