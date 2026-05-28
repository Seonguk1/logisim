"""실제 이미지 → Logisim 메모리 이미지(`v2.0 raw`) 변환기.

Logisim Evolution의 ROM/RAM은 우클릭 → "Load Image"로 외부 .mem 파일에서 내용을
불러올 수 있다. 이 스크립트는 PNG/JPG를 그레이스케일·리사이즈·양자화한 뒤 그
포맷(헤더 "v2.0 raw" + 행당 한 줄 hex 워드 나열)으로 출력 → 같은 회로 파일에
.mem만 바꿔 로드하면 임의 입력 가능.

순수 변환(`quantize`, `pixels_to_mem`)은 PIL 없이도 호출 가능 — 테스트에서 검증.
PIL 의존은 `load_grayscale`(CLI 경로)에만.

CLI 사용 예:
  python img2mem.py photo.png photo.mem --width 8 --height 8 --bits 4
  python img2mem.py photo.png photo_color.mem --width 256 --height 256 --color rgb888
"""

import argparse

HEADER = "v2.0 raw"
DEFAULT_BITS = 4  # Video "Grayscale (4 bit)"에 맞춤 — A0/A1의 기본 폭
COLOR_GRAY = "gray"
COLOR_RGB888 = "rgb888"  # Logisim Video "888 RGB (24 bit)" 매칭


# ───── 본체 (CLI 진입점) ─────


def run(argv=None):
    # 1. CLI 인자 파싱 (입력 이미지 / 출력 .mem / 해상도 / 컬러 모드)
    args = parse_args(argv)
    # 2. 모드별 픽셀 로드 + v2.0 raw 문자열 생성
    text = build_mem_text(args)
    # 3. 파일로 저장
    write_text(args.output, text)
    # 4. 요약 보고 (해상도 + 모드)
    print(f"Wrote {args.output} ({args.width}x{args.height}, {describe_mode(args)})")


# ───── 헬퍼 ─────


def parse_args(argv):
    p = argparse.ArgumentParser(description="Image → Logisim v2.0 raw memory file")
    p.add_argument("input", help="입력 이미지 경로 (PNG/JPG/...)")
    p.add_argument("output", help="출력 .mem 파일 경로")
    p.add_argument("--width", type=int, default=8, help="목표 가로 픽셀 수 (기본 8)")
    p.add_argument("--height", type=int, default=8, help="목표 세로 픽셀 수 (기본 8)")
    p.add_argument(
        "--bits",
        type=int,
        default=DEFAULT_BITS,
        help=f"그레이스케일 픽셀 비트수 (기본 {DEFAULT_BITS}, --color gray일 때만 유효)",
    )
    p.add_argument(
        "--color",
        choices=[COLOR_GRAY, COLOR_RGB888],
        default=COLOR_GRAY,
        help=f"컬러 모드 (기본 {COLOR_GRAY}). rgb888 = Logisim Video '888 RGB (24 bit)'.",
    )
    return p.parse_args(argv)


def build_mem_text(args):
    """args.color 분기 — gray면 4비트 양자화, rgb888이면 24비트 패킹."""
    if args.color == COLOR_RGB888:
        pixels = load_rgb(args.input, args.width, args.height)
        return pixels_to_mem_rgb(pixels)
    pixels = load_grayscale(args.input, args.width, args.height)
    return pixels_to_mem(pixels, args.bits)


def describe_mode(args):
    if args.color == COLOR_RGB888:
        return "RGB888 24-bit"
    return f"grayscale {args.bits}-bit"


def load_grayscale(path, width, height):
    """이미지 파일 → 2D 리스트(row-major, 0..255 grayscale). PIL 의존."""
    from PIL import Image  # 지연 import — 순수 함수 테스트는 PIL 없이 도게.

    img = Image.open(path).convert("L").resize((width, height))
    flat = list(img.getdata())
    return [flat[y * width : (y + 1) * width] for y in range(height)]


def load_rgb(path, width, height):
    """이미지 파일 → 2D 리스트((R,G,B) 0..255 튜플). PIL의 RGB 모드 직접 사용."""
    from PIL import Image  # 지연 import.

    img = Image.open(path).convert("RGB").resize((width, height))
    flat = list(img.getdata())  # [(R,G,B), ...] row-major
    return [flat[y * width : (y + 1) * width] for y in range(height)]


def quantize(value, bits):
    """0..255 픽셀 → 0..(2^bits-1). round-half-up으로 banker's rounding 회피."""
    maxv = (1 << bits) - 1
    return int(value / 255 * maxv + 0.5)


def pixels_to_mem(pixels, bits):
    """2D 픽셀 배열 → v2.0 raw 문자열. 행당 한 줄, 소문자 hex, 0x 없음, 패딩 없음."""
    lines = [HEADER]
    for row in pixels:
        lines.append(" ".join(format(quantize(p, bits), "x") for p in row))
    return "\n".join(lines) + "\n"


def pixels_to_mem_rgb(pixels):
    """2D (R,G,B) 튜플 배열 → v2.0 raw with 24비트 패킹 RGB888.

    패킹: word = (R<<16) | (G<<8) | B (Logisim RGB888 컨벤션).
    소문자 hex, 0x 없음, 패딩 없음. ROM data_bits=24인 회로에 그대로 Load Image.
    """
    lines = [HEADER]
    for row in pixels:
        lines.append(" ".join(format((r << 16) | (g << 8) | b, "x") for r, g, b in row))
    return "\n".join(lines) + "\n"


def write_text(path, text):
    with open(path, "w", encoding="ascii", newline="\n") as f:
        f.write(text)


if __name__ == "__main__":
    run()
