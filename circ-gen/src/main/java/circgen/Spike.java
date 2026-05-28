package circgen;

import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitMutation;
import com.cburch.logisim.circuit.Wire;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.file.HeadlessExporter;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.file.Loader;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.std.gates.GateAccess;
import com.cburch.logisim.std.wiring.Pin;
import com.cburch.logisim.tools.Library;

import java.io.FileOutputStream;

/**
 * <b>⚠️ DEAD CODE — 초기 prototype, 현재 production 경로에서 사용 안 함.</b>
 *
 * <p>circ-gen 초기 sanity test로 만든 hardcoded 회로 생성 main. AND 게이트 + Pin
 * 3개 + Wire를 직접 만들어 .circ 출력. 현재 진입점은 {@code circgen.Main} (JSON 기반)
 * 이고, wiring은 Tunnel 기반으로 전환되어 이 파일의 패턴은 obsolete.
 *
 * <p>의존하는 {@link GateAccess}도 package-private bypass adapter라 현재 코딩
 * 가이드("public 라이브러리 API 우선") 와 충돌. 두 파일 모두 production 빌드 명령
 * (CLAUDE.md 참조)의 와일드카드에 잡히지 않음 — 이미 빌드 격리됨.
 *
 * <p>참고용으로만 보존. 새 코드에서 참조 금지.
 */
public final class Spike {
  public static void main(String[] args) throws Exception {
    String outputPath = args.length > 0 ? args[0]
        : "c:/Users/82108/Desktop/3-2/디지털논리및시스템/logisim/circ-gen/build/spike.circ";

    AppPreferences.AUTOSAVE_ENABLED.setBoolean(false);

    Loader loader = new Loader(null);
    LogisimFile lf = LogisimFile.createNew(loader, null);
    for (Library lib : loader.getBuiltin().getLibraries()) {
      lf.addLibrary(lib);
    }
    Circuit main = lf.getCircuit("main");

    CircuitMutation mut = new CircuitMutation(main);

    AttributeSet aAttrs = Pin.FACTORY.createAttributeSet();
    aAttrs.setValue(Pin.ATTR_TYPE, Pin.INPUT);
    aAttrs.setValue(StdAttr.LABEL, "A");
    Component pinA = Pin.FACTORY.createComponent(Location.create(100, 100, false), aAttrs);

    AttributeSet bAttrs = Pin.FACTORY.createAttributeSet();
    bAttrs.setValue(Pin.ATTR_TYPE, Pin.INPUT);
    bAttrs.setValue(StdAttr.LABEL, "B");
    Component pinB = Pin.FACTORY.createComponent(Location.create(100, 140, false), bAttrs);

    AttributeSet andAttrs = GateAccess.AND.createAttributeSet();
    Component andGate = GateAccess.AND.createComponent(Location.create(250, 120, false), andAttrs);

    AttributeSet yAttrs = Pin.FACTORY.createAttributeSet();
    yAttrs.setValue(Pin.ATTR_TYPE, Pin.OUTPUT);
    yAttrs.setValue(StdAttr.LABEL, "Y");
    Component pinY = Pin.FACTORY.createComponent(Location.create(350, 120, false), yAttrs);

    mut.add(pinA);
    mut.add(pinB);
    mut.add(andGate);
    mut.add(pinY);

    Location andOut = andGate.getEnd(0).getLocation();
    Location andIn0 = andGate.getEnd(1).getLocation();
    Location andIn1 = andGate.getEnd(2).getLocation();
    Location pinAOut = pinA.getEnd(0).getLocation();
    Location pinBOut = pinB.getEnd(0).getLocation();
    Location pinYIn = pinY.getEnd(0).getLocation();

    System.out.println("Pin A loc -> exit:   " + pinAOut);
    System.out.println("Pin B loc -> exit:   " + pinBOut);
    System.out.println("AND output:          " + andOut);
    System.out.println("AND input 0 (top):   " + andIn0);
    System.out.println("AND input 1 (bot):   " + andIn1);
    System.out.println("Pin Y input:         " + pinYIn);

    addLPath(mut, pinAOut, andIn0);
    addLPath(mut, pinBOut, andIn1);
    addLPath(mut, andOut, pinYIn);

    mut.execute();

    try (FileOutputStream fos = new FileOutputStream(outputPath)) {
      HeadlessExporter.write(lf, fos, loader);
    }
    System.out.println("Wrote " + outputPath);
  }

  private static void addLPath(CircuitMutation mut, Location from, Location to) {
    if (from.equals(to)) return;
    if (from.getX() == to.getX() || from.getY() == to.getY()) {
      mut.add(Wire.create(from, to));
      return;
    }
    Location corner = Location.create(to.getX(), from.getY(), false);
    mut.add(Wire.create(from, corner));
    mut.add(Wire.create(corner, to));
  }
}
