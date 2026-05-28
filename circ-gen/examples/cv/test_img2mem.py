"""img2mem 변환 핵심(순수 함수) 테스트.

PIL 없이 도는 부분만 검증 — quantize(픽셀 양자화)와 pixels_to_mem(Logisim
v2.0 raw 문자열 생성). PIL 래퍼(load_grayscale)는 여기서 안 봄.

pytest 없이도 실행 가능: `python test_img2mem.py` → 전부 통과면 "PASS".
"""

import img2mem


def run():
    # 1. 양자화: 0..255 픽셀 → 0..(2^bits-1)
    check_quantize_4bit()
    check_quantize_8bit()
    # 2. pixels (2D, row-major) → v2.0 raw 문자열 (행당 한 줄, 소문자 hex, 0x 없음)
    check_pixels_to_mem_2x2_4bit()
    check_pixels_to_mem_8bit_padless()
    # 3. RGB pixels (2D, (R,G,B) tuples) → v2.0 raw with 24-bit packed RGB888
    check_pixels_to_mem_rgb_primaries()
    check_pixels_to_mem_rgb_mixed_grid()
    print("PASS - 6 checks")


# ───── 개별 체크 (assertion 헬퍼) ─────


def check_quantize_4bit():
    assert img2mem.quantize(0, 4) == 0
    assert img2mem.quantize(255, 4) == 15
    assert img2mem.quantize(85, 4) == 5
    assert img2mem.quantize(170, 4) == 10


def check_quantize_8bit():
    assert img2mem.quantize(0, 8) == 0
    assert img2mem.quantize(128, 8) == 128
    assert img2mem.quantize(255, 8) == 255


def check_pixels_to_mem_2x2_4bit():
    pixels = [[0, 85], [170, 255]]
    expected = "v2.0 raw\n0 5\na f\n"
    assert img2mem.pixels_to_mem(pixels, 4) == expected


def check_pixels_to_mem_8bit_padless():
    pixels = [[0, 255], [16, 1]]
    expected = "v2.0 raw\n0 ff\n10 1\n"
    assert img2mem.pixels_to_mem(pixels, 8) == expected


def check_pixels_to_mem_rgb_primaries():
    # 24비트 패킹 = (R<<16) | (G<<8) | B. Logisim RGB888 컨벤션.
    # 순색 R/G/B + 검정 + 흰색, 행 분리 확인.
    pixels = [
        [(0, 0, 0), (255, 0, 0), (0, 255, 0), (0, 0, 255)],
        [(255, 255, 255), (128, 64, 32), (0, 128, 0), (255, 255, 0)],
    ]
    expected = "v2.0 raw\n0 ff0000 ff00 ff\nffffff 804020 8000 ffff00\n"
    assert img2mem.pixels_to_mem_rgb(pixels) == expected


def check_pixels_to_mem_rgb_mixed_grid():
    # 1×1 단일 픽셀 (회색) — 단일 행, 패딩 없음
    assert img2mem.pixels_to_mem_rgb([[(64, 64, 64)]]) == "v2.0 raw\n404040\n"


if __name__ == "__main__":
    run()
