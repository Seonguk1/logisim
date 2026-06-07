package circgen.emit;

import com.cburch.logisim.comp.ComponentFactory;
import com.cburch.logisim.std.gates.GatesLibrary;
import com.cburch.logisim.std.arith.ArithmeticLibrary;
import com.cburch.logisim.std.io.IoLibrary;
import com.cburch.logisim.std.io.extra.ExtraIoLibrary;
import com.cburch.logisim.std.memory.MemoryLibrary;
import com.cburch.logisim.std.plexers.PlexersLibrary;
import com.cburch.logisim.std.wiring.WiringLibrary;
import com.cburch.logisim.tools.AddTool;
import com.cburch.logisim.tools.Library;
import com.cburch.logisim.tools.Tool;

import java.util.HashMap;
import java.util.Map;

/**
 * Netlist type 문자열({@code AND}, {@code PIN_IN}, …)을 Logisim {@link ComponentFactory}로
 * 매핑. 모든 조회는 public 라이브러리 API({@link GatesLibrary#getTools()} 등)를 통해
 * 이루어지며, package-private gate 클래스에 직접 접근하지 않음.
 *
 * <p>새 부품 추가: 생성자에 {@code bind("TYPE", "Logisim Name", lib)} 한 줄.
 * 동적 포트 부품(ROM/RAM 등)은 {@link Wirer}에 dedicated wire 함수도 필요.
 */
public final class FactoryRegistry {
  private final Map<String, ComponentFactory> byType = new HashMap<>();
  private final ComponentFactory tunnelFactory;

  public FactoryRegistry() {
    Library gates   = new GatesLibrary();
    Library wiring  = new WiringLibrary();
    Library memory  = new MemoryLibrary();
    Library io      = new IoLibrary();
    Library ioExtra = new ExtraIoLibrary();
    Library plexers = new PlexersLibrary();
    Library arith   = new ArithmeticLibrary();

    bind("PLA",    "PLA",       gates);
    bind("AND",    "AND Gate",  gates);
    bind("OR",     "OR Gate",   gates);
    bind("NOT",    "NOT Gate",  gates);
    bind("NAND",   "NAND Gate", gates);
    bind("NOR",    "NOR Gate",  gates);
    bind("XOR",    "XOR Gate",  gates);
    bind("XNOR",   "XNOR Gate", gates);
    bind("BUFFER", "Buffer",    gates);

    bind("DFF",           "D Flip-Flop",    memory);
    bind("TFlipFlop",     "T Flip-Flop",    memory);
    bind("JKFlipFlop",    "J-K Flip-Flop",  memory);
    bind("SRFlipFlop",    "S-R Flip-Flop",  memory);
    bind("Random",        "Random",         memory);
    bind("Register",      "Register",       memory);
    bind("Counter",       "Counter",        memory);
    bind("ShiftRegister", "Shift Register", memory);
    bind("ROM",           "ROM",            memory);
    bind("RAM",           "RAM",            memory);
    bind("DualRAM",       "DualRAM",        memory);
    bind("Clock",       "Clock",        wiring);
    bind("Constant",    "Constant",     wiring);
    bind("Splitter",    "Splitter",     wiring);
    bind("BitExtender", "Bit Extender", wiring);
    bind("Decoder",     "Decoder",     plexers);
    bind("Multiplexer", "Multiplexer", plexers);
    bind("BitSelector",     "BitSelector",      plexers);
    bind("PriorityEncoder", "Priority Encoder", plexers);
    bind("Demultiplexer",   "Demultiplexer",    plexers);
    bind("LED",       "LED",        io);
    bind("Button",    "Button",     io);
    bind("DotMatrix", "DotMatrix",  io);
    bind("HexDigit",  "Hex Digit Display", io);
    bind("TTY",       "TTY",        io);
    bind("Video",        "RGB Video",         io);
    bind("SevenSegment", "7-Segment Display", io);
    bind("RgbLed",       "RGBLED",            io);
    bind("LedBar",       "LedBar",            io);
    bind("DipSwitch",    "DipSwitch",         io);
    bind("Slider",       "Slider",            ioExtra);
    bind("Adder",      "Adder",      arith);
    bind("Comparator", "Comparator", arith);
    bind("Shifter",    "Shifter",    arith);
    bind("Multiplier", "Multiplier", arith);
    bind("Subtractor", "Subtractor", arith);
    bind("Absolute",   "Absolute",   arith);
    bind("MinMax",     "MinMax",     arith);
    bind("SquareRoot", "SquareRoot", arith);
    bind("Divider",    "Divider",    arith);
    bind("BitAdder",   "BitAdder",   arith);
    bind("Negator",    "Negator",    arith);
    bind("BitFinder",  "BitFinder",  arith);

    ComponentFactory pin = lookup(wiring, "Pin");
    byType.put("PIN_IN", pin);
    byType.put("PIN_OUT", pin);

    this.tunnelFactory = lookup(wiring, "Tunnel");
  }

  public ComponentFactory get(String type) {
    ComponentFactory f = byType.get(type);
    if (f == null) {
      throw new IllegalArgumentException("Unknown component type: " + type);
    }
    return f;
  }

  public ComponentFactory tunnel() {
    return tunnelFactory;
  }

  private void bind(String netlistType, String logisimName, Library lib) {
    byType.put(netlistType, lookup(lib, logisimName));
  }

  private static ComponentFactory lookup(Library lib, String name) {
    for (Tool t : lib.getTools()) {
      if (t instanceof AddTool addTool && name.equals(addTool.getFactory().getName())) {
        return addTool.getFactory();
      }
    }
    throw new IllegalStateException("Logisim factory not found: " + name
        + " in library " + lib.getDisplayName());
  }
}
