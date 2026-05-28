package circgen.emit;

import circgen.layout.Placer;
import circgen.netlist.Netlist;
import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.CircuitMutation;
import com.cburch.logisim.comp.Component;
import com.cburch.logisim.comp.ComponentFactory;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.Location;
import com.cburch.logisim.file.HeadlessExporter;
import com.cburch.logisim.file.LogisimFile;
import com.cburch.logisim.file.Loader;
import com.cburch.logisim.prefs.AppPreferences;
import com.cburch.logisim.tools.Library;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Logisim 회로 파일 (.circ) 생성의 최상위 오케스트레이터.
 *
 * <p>{@link Netlist}를 받아 in-memory {@link LogisimFile}을 빌드하고 XML로 직렬화.
 * 실제 작업은 4개 헬퍼 클래스에 위임 — 본 파일은 *호출 순서*만 보여줌:
 * <ul>
 *   <li>{@link AttrsBuilder} — 컴포넌트 1개의 AttributeSet 빌드 (타입별 dispatch)</li>
 *   <li>{@link PinPlacer} — pin/tunnel 배치 + bounds 계산</li>
 *   <li>{@link Wirer} — 컴포넌트 port를 net으로 연결 (타입별 dispatch)</li>
 *   <li>{@link ToolbarSetup} — Logisim 기본 toolbar 셋업</li>
 * </ul>
 *
 * <p>"전체 빌드 흐름이 뭐지?" 궁금하면 {@link #build}와 {@link #populateCircuit}
 * 본문만 읽으면 끝.
 */
public final class Emitter {
  private Emitter() {}

  /** 진입점: Netlist를 받아 .circ XML로 출력. */
  public static void emit(Netlist netlist, OutputStream out) throws Exception {
    LogisimFile lf = build(netlist);
    HeadlessExporter.write(lf, out, lf.getLoader());
  }

  /**
   * In-memory {@link LogisimFile} 빌드. XML 출력 ({@link #emit})과 이미지 export
   * ({@code circgen.ExportImage}) 모두에서 공유.
   */
  public static LogisimFile build(Netlist netlist) throws Exception {
    AppPreferences.AUTOSAVE_ENABLED.setBoolean(false);

    // 1) LogisimFile 셋업 — 기본 라이브러리 로드 + toolbar
    Loader loader = new Loader(null);
    LogisimFile lf = LogisimFile.createNew(loader, null);
    for (Library lib : loader.getBuiltin().getLibraries()) {
      lf.addLibrary(lib);
    }
    ToolbarSetup.setup(lf, loader);

    FactoryRegistry registry = new FactoryRegistry();
    Map<String, Netlist.Circuit> netlistCircuits = indexByName(netlist);

    // 2) 모든 회로의 빈 껍데기 미리 만들기 — SUBCIRCUIT 참조 시 factory 필요
    Map<String, Circuit> logisimCircuits = createEmptyCircuits(netlist, lf);

    // 3) 토포 정렬된 순서로 각 회로 populate (SUBCIRCUIT 자식부터 → 부모로)
    for (Netlist.Circuit nc : topoSortCircuits(netlist)) {
      populateCircuit(nc, logisimCircuits.get(nc.name()),
          netlistCircuits, logisimCircuits, registry);
    }
    return lf;
  }

  // ───── 빌드 단계 helpers ─────

  private static Map<String, Netlist.Circuit> indexByName(Netlist netlist) {
    Map<String, Netlist.Circuit> byName = new HashMap<>();
    for (Netlist.Circuit c : netlist.circuits()) {
      byName.put(c.name(), c);
    }
    return byName;
  }

  /**
   * 모든 회로의 빈 Logisim Circuit 객체를 미리 만들어둠. SUBCIRCUIT factory는
   * 타겟 Circuit 객체가 이미 존재해야 만들어지므로, populate 이전에 셋업.
   *
   * <p>{@code "main"}이라는 이름의 회로가 있으면 LogisimFile이 기본 제공하는
   * default main Circuit을 재사용 (덮어쓰면 toolbar의 main 참조가 깨짐).
   */
  private static Map<String, Circuit> createEmptyCircuits(Netlist netlist, LogisimFile lf) {
    Map<String, Circuit> result = new HashMap<>();
    Circuit defaultMain = lf.getCircuit("main");
    for (Netlist.Circuit c : netlist.circuits()) {
      if ("main".equals(c.name()) && defaultMain != null) {
        result.put("main", defaultMain);
      } else {
        Circuit lc = new Circuit(c.name(), lf, null);
        lf.addCircuit(lc);
        result.put(c.name(), lc);
      }
    }
    return result;
  }

  /**
   * SUBCIRCUIT 의존성 위상 정렬 — leaf 회로 (SUBCIRCUIT 사용 안 함) 먼저, 부모 나중.
   *
   * <p>각 회로를 populate할 때 자식 회로의 CircuitAppearance가 이미 완성되어 있어야
   * port 인덱스 조회 가능.
   */
  private static List<Netlist.Circuit> topoSortCircuits(Netlist netlist) {
    List<Netlist.Circuit> result = new ArrayList<>();
    Set<String> processed = new HashSet<>();
    List<Netlist.Circuit> remaining = new ArrayList<>(netlist.circuits());
    while (!remaining.isEmpty()) {
      boolean progress = false;
      Iterator<Netlist.Circuit> it = remaining.iterator();
      while (it.hasNext()) {
        Netlist.Circuit c = it.next();
        boolean ready = true;
        for (Netlist.Component comp : c.components()) {
          if ("SUBCIRCUIT".equals(comp.type()) && !processed.contains(comp.of())) {
            ready = false;
            break;
          }
        }
        if (ready) {
          result.add(c);
          processed.add(c.name());
          it.remove();
          progress = true;
        }
      }
      if (!progress) {
        throw new IllegalStateException(
            "Cyclic SUBCIRCUIT dependency among: "
                + remaining.stream().map(Netlist.Circuit::name).collect(Collectors.toList()));
      }
    }
    return result;
  }

  /**
   * 회로 1개를 4단계로 populate.
   *
   * <p>"한 회로가 어떻게 만들어지나?" 알고 싶으면 이 함수 본문 4단계만 읽으면 됨.
   */
  private static void populateCircuit(Netlist.Circuit nc,
                                      Circuit lc,
                                      Map<String, Netlist.Circuit> netlistCircuits,
                                      Map<String, Circuit> logisimCircuits,
                                      FactoryRegistry registry) {
    // 1) 모든 노드의 AttributeSet + ComponentFactory 빌드
    //    (real 컴포넌트 + io.in/io.out에서 만들어지는 synthetic Pin 포함)
    Map<String, AttributeSet> attrsBy = new LinkedHashMap<>();
    Map<String, ComponentFactory> factoryBy = new HashMap<>();
    buildAllAttrs(nc, registry, logisimCircuits, attrsBy, factoryBy);

    // 2) Placer로 좌표 계산. PinPlacer가 각 노드의 effective bounds 공급.
    Placer.Placement placement = computePlacement(nc, netlistCircuits, attrsBy, factoryBy, registry);

    // 3) 계산된 좌표에 컴포넌트 생성 + Circuit에 추가
    CircuitMutation mut = new CircuitMutation(lc);
    Map<String, Component> created = createInstances(attrsBy, factoryBy, placement, mut);

    // 4) 각 pin에 labelled Tunnel 배치 (synthetic Pin + real 컴포넌트 모두)
    wireAllPins(nc, created, mut, registry, netlistCircuits, logisimCircuits);

    mut.execute();
  }

  // ───── populateCircuit 4단계 helpers ─────

  /** 1단계: synthetic Pin과 real 컴포넌트의 AttributeSet/Factory를 모두 빌드. */
  private static void buildAllAttrs(Netlist.Circuit nc, FactoryRegistry registry,
                                    Map<String, Circuit> logisimCircuits,
                                    Map<String, AttributeSet> attrsBy,
                                    Map<String, ComponentFactory> factoryBy) {
    // io.in / io.out → synthetic Pin
    if (nc.io() != null) {
      for (String label : nc.io().in()) {
        String id = "__in_" + label;
        attrsBy.put(id, AttrsBuilder.buildIoPinAttrs(registry, label, false, nc.io().widthOf(label)));
        factoryBy.put(id, registry.get("PIN_IN"));
      }
      for (String label : nc.io().out()) {
        String id = "__out_" + label;
        attrsBy.put(id, AttrsBuilder.buildIoPinAttrs(registry, label, true, nc.io().widthOf(label)));
        factoryBy.put(id, registry.get("PIN_OUT"));
      }
    }
    // 실제 컴포넌트
    for (Netlist.Component comp : nc.components()) {
      AttrsBuilder.AttrsAndFactory af = AttrsBuilder.buildComponentAttrs(comp, registry, logisimCircuits);
      attrsBy.put(comp.id(), af.attrs());
      factoryBy.put(comp.id(), af.factory());
    }
  }

  /**
   * 2단계: Placer에 bounds 공급 함수 넘겨 좌표 계산. Bounds는 컴포넌트 본체 +
   * tunnel 패딩까지 포함 ({@link PinPlacer#effectiveBounds}).
   */
  private static Placer.Placement computePlacement(Netlist.Circuit nc,
                                                   Map<String, Netlist.Circuit> netlistCircuits,
                                                   Map<String, AttributeSet> attrsBy,
                                                   Map<String, ComponentFactory> factoryBy,
                                                   FactoryRegistry registry) {
    Map<String, Netlist.Component> byId = new HashMap<>();
    for (Netlist.Component c : nc.components()) byId.put(c.id(), c);
    return Placer.place(nc, netlistCircuits,
        id -> PinPlacer.effectiveBounds(id, attrsBy, factoryBy, byId, netlistCircuits, registry));
  }

  /** 3단계: 좌표에 컴포넌트 인스턴스 생성 + CircuitMutation에 추가. */
  private static Map<String, Component> createInstances(Map<String, AttributeSet> attrsBy,
                                                        Map<String, ComponentFactory> factoryBy,
                                                        Placer.Placement placement,
                                                        CircuitMutation mut) {
    Map<String, Component> created = new HashMap<>();
    for (Map.Entry<String, AttributeSet> e : attrsBy.entrySet()) {
      String id = e.getKey();
      Location loc = placement.locations().get(id);
      Component instance = factoryBy.get(id).createComponent(loc, e.getValue());
      mut.add(instance);
      created.put(id, instance);
    }
    return created;
  }

  /** 4단계: synthetic Pin + 실제 컴포넌트의 각 pin에 labelled Tunnel 배치. */
  private static void wireAllPins(Netlist.Circuit nc,
                                  Map<String, Component> created,
                                  CircuitMutation mut,
                                  FactoryRegistry registry,
                                  Map<String, Netlist.Circuit> netlistCircuits,
                                  Map<String, Circuit> logisimCircuits) {
    if (nc.io() != null) {
      for (String label : nc.io().in()) {
        PinPlacer.wirePin(mut, created.get("__in_" + label), 0, label, registry);
      }
      for (String label : nc.io().out()) {
        PinPlacer.wirePin(mut, created.get("__out_" + label), 0, label, registry);
      }
    }
    for (Netlist.Component comp : nc.components()) {
      Component instance = created.get(comp.id());
      Wirer.wireComponent(comp, instance, mut, registry, netlistCircuits, logisimCircuits);
    }
  }
}
