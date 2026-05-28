package circgen.emit;

import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.file.Loader;
import com.cburch.logisim.file.ToolbarData;
import com.cburch.logisim.tools.AddTool;
import com.cburch.logisim.tools.Library;
import com.cburch.logisim.tools.Tool;

import java.util.HashMap;
import java.util.Map;

/**
 * Logisim 파일의 기본 toolbar 셋업. Base/Wiring/Gates 라이브러리에서 자주 쓰이는
 * 도구들을 toolbar에 추가 (Poke/Edit/Wiring/Text + Pin/Tunnel + 게이트 8개).
 *
 * <p>Emitter가 LogisimFile 만든 직후 한 번 호출. 사용자가 Logisim에서 .circ 파일
 * 열었을 때 즉시 사용할 수 있는 도구 정렬을 보장.
 */
public final class ToolbarSetup {
  private ToolbarSetup() {}

  /** 기본 toolbar 구성을 LogisimFile에 적용. */
  public static void setup(LogisimFile lf, Loader loader) {
    ToolbarData tb = lf.getOptions().getToolbarData();
    Map<String, Library> libsBySimpleName = new HashMap<>();
    for (Library lib : loader.getBuiltin().getLibraries()) {
      libsBySimpleName.put(lib.getClass().getSimpleName(), lib);
    }
    Library base   = libsBySimpleName.get("BaseLibrary");
    Library wiring = libsBySimpleName.get("WiringLibrary");
    Library gates  = libsBySimpleName.get("GatesLibrary");

    addToolByName(tb, base,   "Poke Tool");
    addToolByName(tb, base,   "Edit Tool");
    addToolByName(tb, base,   "Wiring Tool");
    addToolByName(tb, base,   "Text Tool");
    tb.addSeparator();
    addToolByName(tb, wiring, "Pin");
    addToolByName(tb, wiring, "Tunnel");
    tb.addSeparator();
    addToolByName(tb, gates, "Buffer");
    addToolByName(tb, gates, "NOT Gate");
    addToolByName(tb, gates, "AND Gate");
    addToolByName(tb, gates, "OR Gate");
    addToolByName(tb, gates, "XOR Gate");
    addToolByName(tb, gates, "NAND Gate");
    addToolByName(tb, gates, "NOR Gate");
    addToolByName(tb, gates, "XNOR Gate");
  }

  /** 라이브러리 안의 도구 중 이름이 일치하는 것을 toolbar에 추가. */
  private static void addToolByName(ToolbarData tb, Library lib, String name) {
    if (lib == null) return;
    for (Tool t : lib.getTools()) {
      String tname = (t instanceof AddTool at) ? at.getFactory().getName() : t.getName();
      if (name.equals(tname)) {
        tb.addTool(t);
        return;
      }
    }
  }
}
