package circgen.emit;

import circgen.netlist.Netlist;
import com.cburch.logisim.circuit.Circuit;
import com.cburch.logisim.circuit.SplitterAttributes;
import com.cburch.logisim.circuit.SubcircuitFactory;
import com.cburch.logisim.comp.ComponentFactory;
import com.cburch.logisim.data.Attribute;
import com.cburch.logisim.data.AttributeOption;
import com.cburch.logisim.data.AttributeSet;
import com.cburch.logisim.data.BitWidth;
import com.cburch.logisim.data.Direction;
import com.cburch.logisim.instance.StdAttr;
import com.cburch.logisim.std.gates.GateAttributes;
import com.cburch.logisim.std.io.DotMatrix;
import com.cburch.logisim.std.memory.Mem;
import com.cburch.logisim.std.memory.MemContents;
import com.cburch.logisim.std.memory.Rom;
import com.cburch.logisim.std.plexers.PlexersLibrary;
import com.cburch.logisim.std.wiring.Constant;
import com.cburch.logisim.std.wiring.Pin;

import java.util.Map;

/**
 * 컴포넌트 1개의 Logisim {@link AttributeSet} 빌드 담당.
 *
 * <p>{@link #buildComponentAttrs}가 타입에 따라 작은 type-specific 헬퍼로 분기.
 * 각 헬퍼는 그 타입의 attribute (width, select_bits, ROM contents 등)를 셋업하고
 * {@link AttrsAndFactory} record로 반환.
 *
 * <p>I/O Pin은 별도 메서드 {@link #buildIoPinAttrs}로 노출 — Emitter가 synthetic
 * Pin (io.in/out에서 만들어지는 가상 PIN) 빌드 시 직접 호출.
 *
 * <p>JSON {@code attrs} 맵은 {@link #applyExtraAttrs}가 처리 — 각 컴포넌트의
 * 정적 attribute 셋업 후, 사용자가 명시한 임의 attribute (예: Counter의 "max")를
 * 일괄 적용.
 */
public final class AttrsBuilder {
  private AttrsBuilder() {}

  /** Attribute 셋업 결과 + 그 컴포넌트의 ComponentFactory를 함께 반환. */
  public record AttrsAndFactory(AttributeSet attrs, ComponentFactory factory) {}

  /**
   * I/O Pin의 AttributeSet 빌드. Emitter가 io.in/io.out 각 label에 대해 synthetic
   * Pin 만들 때 호출.
   */
  public static AttributeSet buildIoPinAttrs(FactoryRegistry r, String label,
                                             boolean isOutput, int width) {
    ComponentFactory factory = r.get(isOutput ? "PIN_OUT" : "PIN_IN");
    AttributeSet attrs = factory.createAttributeSet();
    attrs.setValue(Pin.ATTR_TYPE, isOutput ? Pin.OUTPUT : Pin.INPUT);
    attrs.setValue(StdAttr.LABEL, label);
    if (isOutput) {
      attrs.setValue(StdAttr.FACING, Direction.WEST);
    }
    if (width > 1 && hasAttribute(attrs, StdAttr.WIDTH)) {
      attrs.setValue(StdAttr.WIDTH, BitWidth.create(width));
    }
    return attrs;
  }

  /**
   * 컴포넌트 1개의 attribute + factory 셋업. 타입에 따라 dispatch.
   */
  public static AttrsAndFactory buildComponentAttrs(Netlist.Component nc,
                                                    FactoryRegistry r,
                                                    Map<String, Circuit> logisimCircuits) {
    String type = nc.type();
    if ("PIN_IN".equals(type) || "PIN_OUT".equals(type)) {
      return buildPinAttrs(nc, r);
    }
    if ("SUBCIRCUIT".equals(type)) {
      return buildSubcircuitAttrs(nc, logisimCircuits);
    }
    if ("Splitter".equals(type)) {
      return buildSplitterAttrs(nc, r);
    }
    if ("Decoder".equals(type)) {
      return buildDecoderAttrs(nc, r);
    }
    if ("Multiplexer".equals(type)) {
      return buildMultiplexerAttrs(nc, r);
    }
    if ("DotMatrix".equals(type)) {
      return buildDotMatrixAttrs(nc, r);
    }
    if ("Video".equals(type)) {
      return buildVideoAttrs(nc, r);
    }
    if ("ShiftRegister".equals(type)) {
      return buildShiftRegisterAttrs(nc, r);
    }
    if ("ROM".equals(type) || "RAM".equals(type)) {
      return buildMemoryAttrs(nc, r);
    }
    if (PortSpec.isKnown(type)) {
      return buildByPortSpec(nc, r);
    }
    return buildGateAttrs(nc, r);
  }

  // ───── type-specific builders ─────

  private static AttrsAndFactory buildPinAttrs(Netlist.Component nc, FactoryRegistry r) {
    boolean isOut = "PIN_OUT".equals(nc.type());
    String label = nc.label() != null ? nc.label() : nc.id();
    return new AttrsAndFactory(
        buildIoPinAttrs(r, label, isOut, nc.widthOrDefault()),
        r.get(nc.type()));
  }

  private static AttrsAndFactory buildSubcircuitAttrs(Netlist.Component nc,
                                                      Map<String, Circuit> logisimCircuits) {
    Circuit source = logisimCircuits.get(nc.of());
    if (source == null) {
      throw new IllegalStateException(
          "SUBCIRCUIT '" + nc.id() + "' references unknown circuit '" + nc.of() + "'");
    }
    SubcircuitFactory factory = source.getSubcircuitFactory();
    AttributeSet attrs = factory.createAttributeSet();
    if (nc.label() != null) attrs.setValue(StdAttr.LABEL, nc.label());
    return new AttrsAndFactory(attrs, factory);
  }

  private static AttrsAndFactory buildSplitterAttrs(Netlist.Component nc, FactoryRegistry r) {
    ComponentFactory factory = r.get("Splitter");
    AttributeSet attrs = factory.createAttributeSet();
    int width = nc.widthOrDefault();
    int fanout = nc.ports() == null ? 1 :
        Math.max(1, nc.ports().size() - (nc.ports().containsKey("Combined") ? 1 : 0));
    if (hasAttribute(attrs, SplitterAttributes.ATTR_WIDTH)) {
      attrs.setValue(SplitterAttributes.ATTR_WIDTH, BitWidth.create(width));
    }
    if (hasAttribute(attrs, SplitterAttributes.ATTR_FANOUT)) {
      attrs.setValue(SplitterAttributes.ATTR_FANOUT, fanout);
    }
    return new AttrsAndFactory(attrs, factory);
  }

  private static AttrsAndFactory buildDecoderAttrs(Netlist.Component nc, FactoryRegistry r) {
    ComponentFactory factory = r.get("Decoder");
    AttributeSet attrs = factory.createAttributeSet();
    int sb = nc.selectBitsOrDefault();
    if (hasAttribute(attrs, PlexersLibrary.ATTR_SELECT)) {
      attrs.setValue(PlexersLibrary.ATTR_SELECT, BitWidth.create(sb));
    }
    // Logisim's Decoder defaults ATTR_ENABLE=true, which adds an Enable input
    // port at offset (-10, 0). That port lands inside the path our tunnel
    // wires take to reach Sel, causing a 1-bit/3-bit conflict. Disable it.
    if (hasAttribute(attrs, PlexersLibrary.ATTR_ENABLE)) {
      attrs.setValue(PlexersLibrary.ATTR_ENABLE, Boolean.FALSE);
    }
    if (nc.label() != null) attrs.setValue(StdAttr.LABEL, nc.label());
    return new AttrsAndFactory(attrs, factory);
  }

  private static AttrsAndFactory buildMultiplexerAttrs(Netlist.Component nc, FactoryRegistry r) {
    ComponentFactory factory = r.get("Multiplexer");
    AttributeSet attrs = factory.createAttributeSet();
    int sb = nc.selectBitsOrDefault();
    if (hasAttribute(attrs, PlexersLibrary.ATTR_SELECT)) {
      attrs.setValue(PlexersLibrary.ATTR_SELECT, BitWidth.create(sb));
    }
    if (hasAttribute(attrs, StdAttr.WIDTH)) {
      attrs.setValue(StdAttr.WIDTH, BitWidth.create(nc.widthOrDefault()));
    }
    // Same trap as Decoder: ATTR_ENABLE defaults to true and adds an Enable
    // port that collides with our auto-routed tunnels. Disable it.
    if (hasAttribute(attrs, PlexersLibrary.ATTR_ENABLE)) {
      attrs.setValue(PlexersLibrary.ATTR_ENABLE, Boolean.FALSE);
    }
    if (nc.label() != null) attrs.setValue(StdAttr.LABEL, nc.label());
    return new AttrsAndFactory(attrs, factory);
  }

  private static AttrsAndFactory buildDotMatrixAttrs(Netlist.Component nc, FactoryRegistry r) {
    ComponentFactory factory = r.get("DotMatrix");
    AttributeSet attrs = factory.createAttributeSet();
    int cols = nc.colsOrDefault();
    int rows = nc.rowsOrDefault();
    if (hasAttribute(attrs, DotMatrix.ATTR_MATRIX_COLS)) {
      attrs.setValue(DotMatrix.ATTR_MATRIX_COLS, BitWidth.create(cols));
    }
    if (hasAttribute(attrs, DotMatrix.ATTR_MATRIX_ROWS)) {
      attrs.setValue(DotMatrix.ATTR_MATRIX_ROWS, BitWidth.create(rows));
    }
    // ATTR_INPUT_TYPE is package-private in DotMatrixBase; look it up by name.
    setAttrByName(attrs, "inputtype", nc.inputTypeOrDefault());
    if (nc.label() != null) attrs.setValue(StdAttr.LABEL, nc.label());
    return new AttrsAndFactory(attrs, factory);
  }

  /**
   * Video (RGB framebuffer): 해상도 = cols×rows 픽셀로 셋업. X/Y pin 폭은 Video가
   * ceil(log2(width/height))로, DATA pin 폭은 color 모드의 bpp로 생성 시 자동 계산
   * (constructor의 configureComponent). color 등 추가 attr는 JSON {@code attrs}로.
   * (VideoAttributes는 StdAttr.LABEL을 지원하지 않으므로 label 미설정.)
   */
  private static AttrsAndFactory buildVideoAttrs(Netlist.Component nc, FactoryRegistry r) {
    ComponentFactory factory = r.get("Video");
    AttributeSet attrs = factory.createAttributeSet();
    setAttrByName(attrs, "width", String.valueOf(nc.colsOrDefault()));
    setAttrByName(attrs, "height", String.valueOf(nc.rowsOrDefault()));
    applyExtraAttrs(attrs, nc);
    return new AttrsAndFactory(attrs, factory);
  }

  /**
   * ShiftRegister: serial-only 모드 강제 (parallel=false). 5포트(IN/SH/CK/CLR/OUT)만
   * 노출 → {@link PortSpec} 정적 등록 그대로 통함. 길이는 JSON {@code attrs.length="N"}
   * (1..64, Logisim 강제), 데이터 폭은 {@code width}로 지정.
   *
   * <p>parallel-out 모드는 stage 수만큼 출력 포트가 생기는 동적 포트라 MVP 비범위.
   * 사용자가 {@code attrs.parallel} 을 넘기든 말든 마지막에 강제 셋팅으로 차단.
   */
  private static AttrsAndFactory buildShiftRegisterAttrs(Netlist.Component nc, FactoryRegistry r) {
    ComponentFactory factory = r.get("ShiftRegister");
    AttributeSet attrs = factory.createAttributeSet();
    attrs.setValue(StdAttr.WIDTH, BitWidth.create(nc.widthOrDefault()));
    if (nc.label() != null) attrs.setValue(StdAttr.LABEL, nc.label());
    applyExtraAttrs(attrs, nc);
    // parallel=false 는 사용자 attrs 적용 뒤에 다시 강제 (override 차단).
    setAttrByName(attrs, "parallel", "false");
    return new AttrsAndFactory(attrs, factory);
  }

  private static AttrsAndFactory buildMemoryAttrs(Netlist.Component nc, FactoryRegistry r) {
    ComponentFactory factory = r.get(nc.type());
    AttributeSet attrs = factory.createAttributeSet();
    int addrBits = nc.addrBitsOrDefault();
    int dataBits = nc.dataBitsOrDefault();
    attrs.setValue(Mem.ADDR_ATTR, BitWidth.create(addrBits));
    attrs.setValue(Mem.DATA_ATTR, BitWidth.create(dataBits));
    // Keep memory single-line so port count is minimal (1 address, 1 data).
    if (hasAttribute(attrs, Mem.LINE_ATTR)) {
      attrs.setValue(Mem.LINE_ATTR, Mem.SINGLE);
    }
    // RAM 기본값: separate Din/Dout, 동기 read, Clr/byte-enables 없음, line enable.
    // 사용자가 JSON `attrs`로 오버라이드 가능 (예: clearpin=true → Clr 포트 활성).
    if ("RAM".equals(nc.type())) {
      setAttrByName(attrs, "databus", "bibus");      // BUS_SEP → separate Din/Dout
      setAttrByName(attrs, "asyncread", "false");    // synchronous (Clk + W)
      setAttrByName(attrs, "clearpin", "false");     // no Clr port
      setAttrByName(attrs, "enables",   "line");     // simpler enable scheme
    }
    // ROM contents: fill MemContents from JSON's `contents` array.
    if ("ROM".equals(nc.type()) && nc.contents() != null && !nc.contents().isEmpty()) {
      MemContents mem = attrs.getValue(Rom.CONTENTS_ATTR);
      mem.setDimensions(addrBits, dataBits);
      long limit = 1L << Math.min(addrBits, 30);
      int n = (int) Math.min(nc.contents().size(), limit);
      for (int i = 0; i < n; i++) {
        mem.set(i, nc.contents().get(i));
      }
    }
    if (nc.label() != null) {
      attrs.setValue(StdAttr.LABEL, nc.label());
    }
    applyExtraAttrs(attrs, nc);
    return new AttrsAndFactory(attrs, factory);
  }

  private static AttrsAndFactory buildByPortSpec(Netlist.Component nc, FactoryRegistry r) {
    ComponentFactory factory = r.get(nc.type());
    AttributeSet attrs = factory.createAttributeSet();
    if (hasAttribute(attrs, StdAttr.WIDTH)) {
      attrs.setValue(StdAttr.WIDTH, BitWidth.create(nc.widthOrDefault()));
    }
    if ("Constant".equals(nc.type()) && nc.value() != null
        && hasAttribute(attrs, Constant.ATTR_VALUE)) {
      attrs.setValue(Constant.ATTR_VALUE, nc.value());
    }
    if (nc.label() != null) {
      attrs.setValue(StdAttr.LABEL, nc.label());
    }
    applyExtraAttrs(attrs, nc);
    return new AttrsAndFactory(attrs, factory);
  }

  /** Fall-through: gate (AND/OR/NAND/...) — width + inputs + size + label + extras. */
  private static AttrsAndFactory buildGateAttrs(Netlist.Component nc, FactoryRegistry r) {
    ComponentFactory factory = r.get(nc.type());
    AttributeSet attrs = factory.createAttributeSet();
    if (nc.width() != null && hasAttribute(attrs, StdAttr.WIDTH)) {
      attrs.setValue(StdAttr.WIDTH, BitWidth.create(nc.width()));
    }
    if (hasAttribute(attrs, GateAttributes.ATTR_INPUTS)) {
      int inputCount = nc.inputs() != null
          ? nc.inputs()
          : (nc.in() != null ? nc.in().size() : 2);
      attrs.setValue(GateAttributes.ATTR_INPUTS, inputCount);
    }
    if (nc.size() != null && hasAttribute(attrs, GateAttributes.ATTR_SIZE)) {
      attrs.setValue(GateAttributes.ATTR_SIZE, parseSize(nc.size()));
    }
    if (nc.label() != null) {
      attrs.setValue(StdAttr.LABEL, nc.label());
    }
    applyExtraAttrs(attrs, nc);
    return new AttrsAndFactory(attrs, factory);
  }

  // ───── attribute 헬퍼 ─────

  /**
   * JSON의 {@code attrs} 맵을 컴포넌트 AttributeSet에 일괄 적용 (이름 기반 매칭).
   * 전용 JSON 필드 없는 attribute를 사용자가 tweak할 수 있게 함 (예: Counter의
   * "max", 게이트의 "negate0" 등).
   */
  private static void applyExtraAttrs(AttributeSet attrs, Netlist.Component nc) {
    if (nc.attrs() == null || nc.attrs().isEmpty()) return;
    for (Map.Entry<String, Object> entry : nc.attrs().entrySet()) {
      Object raw = entry.getValue();
      String s;
      if (raw instanceof Number n) {
        s = (n.doubleValue() == n.longValue())
            ? Long.toString(n.longValue())
            : raw.toString();
      } else if (raw == null) {
        continue;
      } else {
        s = raw.toString();
      }
      setAttrByName(attrs, entry.getKey(), s);
    }
  }

  private static AttributeOption parseSize(String size) {
    String key = switch (size.toLowerCase()) {
      case "narrow" -> "30";
      case "medium" -> "50";
      case "wide"   -> "70";
      default -> throw new IllegalArgumentException("Unknown size: " + size);
    };
    return GateAttributes.ATTR_SIZE.parse(key);
  }

  private static boolean hasAttribute(AttributeSet attrs, Attribute<?> a) {
    return attrs.getAttributes().contains(a);
  }

  /**
   * 이름으로 attribute를 찾아 value를 셋팅 (Logisim XML reader가 쓰는 동일 경로).
   * Package-private attribute 상수를 import 없이 쓸 수 있게 해줌.
   */
  @SuppressWarnings({"unchecked", "rawtypes"})
  private static void setAttrByName(AttributeSet attrs, String name, String value) {
    for (Attribute<?> a : attrs.getAttributes()) {
      if (name.equals(a.getName())) {
        Attribute attr = a;
        attrs.setValue(attr, attr.parse(value));
        return;
      }
    }
  }
}
