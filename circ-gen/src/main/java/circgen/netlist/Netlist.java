package circgen.netlist;

import java.util.List;
import java.util.Map;

/**
 * Parsed netlist의 in-memory 표현. JSON에서 {@link NetlistParser}가 만들어내고
 * {@link Validator} → {@link circgen.emit.Emitter} → {@link circgen.layout.Placer}
 * 가 읽기만 함 (immutable record 트리).
 *
 * <p>중첩 record 4개:
 * <ul>
 *   <li>{@link Netlist} — 최상위 (entry circuit + circuits 리스트)</li>
 *   <li>{@link Circuit} — 회로 1개 (io + components)</li>
 *   <li>{@link Io} — 회로의 입출력 핀 라벨 + 비트폭</li>
 *   <li>{@link Component} — 컴포넌트 1개 (모든 type의 필드를 nullable union으로)</li>
 * </ul>
 */
public record Netlist(
    String name,
    String main,
    List<Circuit> circuits
) {
  /** 회로 1개 — name + 외부 인터페이스(io) + 내부 컴포넌트 리스트. */
  public record Circuit(
      String name,
      Io io,
      List<Component> components
  ) {}

  /**
   * 회로의 외부 입출력 — in/out 라벨 + 각 라벨의 비트폭(widths). widths가 null이거나
   * 라벨이 키에 없으면 {@link #widthOf}는 1을 반환.
   */
  public record Io(
      List<String> in,
      List<String> out,
      Map<String, Integer> widths
  ) {
    public int widthOf(String label) {
      Integer w = widths == null ? null : widths.get(label);
      return w == null ? 1 : w;
    }
  }

  /**
   * 컴포넌트 1개 — JSON에서 파싱된 모든 가능 필드를 nullable union으로 담음.
   * 타입별로 의미 있는 필드는 다르며, 각 type 핸들러({@link circgen.netlist.ComponentValidator},
   * {@link circgen.emit.AttrsBuilder}, {@link circgen.emit.Wirer})에서 dispatch.
   *
   * <p>{@code in} 필드는 JSON에서 String/List&lt;String&gt;/null 셋 중 하나로 올 수
   * 있지만 {@link NetlistParser}가 모두 {@code List<String>}로 정규화해서 노출.
   *
   * <p>{@code width}는 데이터 포트 비트폭 (gate, Register, Constant, Pin 등).
   * 제어 포트(Clk, Reset, En, Sel)는 항상 1비트라 width와 무관. null이면 1비트.
   *
   * <p>아래 {@code *OrDefault()} 7개는 schema default가 한 자리에 모이도록 record에
   * 직접 둠 (호출 측 dispatcher에 흩어지면 default 변경 시 위험).
   */
  public record Component(
      String id,
      String type,
      List<String> in,
      String out,
      String label,
      Integer inputs,
      String size,
      String of,
      Map<String, String> ports,
      Map<String, Object> attrs,
      Long value,
      Integer width,
      Integer selectBits,
      Integer cols,
      Integer rows,
      String inputType,
      Integer addrBits,
      Integer dataBits,
      List<Long> contents,
      Map<String, Integer> layout,
      String autoLayout
  ) {
    public int widthOrDefault() { return width == null ? 1 : width; }
    public int selectBitsOrDefault() { return selectBits == null ? 1 : selectBits; }
    public int colsOrDefault() { return cols == null ? 5 : cols; }
    public int rowsOrDefault() { return rows == null ? 7 : rows; }
    public String inputTypeOrDefault() { return inputType == null ? "column" : inputType; }
    public int addrBitsOrDefault() { return addrBits == null ? 8 : addrBits; }
    public int dataBitsOrDefault() { return dataBits == null ? 8 : dataBits; }
  }
}
