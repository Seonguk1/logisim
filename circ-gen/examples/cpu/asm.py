"""어셈블러 (P4) — 텍스트 어셈블리를 16비트 기계어로.

손으로 opcode/주소를 인코딩하지 않도록, 사람이 읽는 어셈블리(라벨·심볼)를 기계어 워드열로
변환한다. opcode 번호와 enc()·TWO_WORD는 isa_sim(P0 오라클)에서 그대로 재사용 — 단일 출처라
어셈블러와 시뮬레이터의 ISA가 어긋날 수 없다. 2-pass: 1차에 라벨 주소 수집, 2차에 워드 방출.

문법: 한 줄 한 명령. `;` 주석, `label:` 라벨(뒤에 명령 가능), 레지스터 R0~R3, 즉치(10진/0x),
메모리 `[Rn]`, 분기·call·LI의 피연산자로 라벨 사용. `.word N`으로 데이터 워드.

피연산자 폼:
  none   NOP/HALT/RET
  rd_rs  MOV/ADD/SUB/AND/OR/XOR/CMP  Rd, Rs
  rd_imm LI Rd, imm|label            (2워드)
  rd_mem LD Rd, [Rs]
  mem_rs ST [Rd], Rs
  rd     SHL/SHR/PUSH/POP Rd
  addr   JMP/JZ/JNZ/JC/JNC/CALL label (2워드)
"""

import re
import sys

import isa_sim
from isa_sim import enc

# 니모닉 → 피연산자 폼
FORMS = {
    "NOP": "none",
    "HALT": "none",
    "RET": "none",
    "MOV": "rd_rs",
    "ADD": "rd_rs",
    "SUB": "rd_rs",
    "AND": "rd_rs",
    "OR": "rd_rs",
    "XOR": "rd_rs",
    "CMP": "rd_rs",
    "LI": "rd_imm",
    "LD": "rd_mem",
    "ST": "mem_rs",
    "SHL": "rd",
    "SHR": "rd",
    "PUSH": "rd",
    "POP": "rd",
    "JMP": "addr",
    "JZ": "addr",
    "JNZ": "addr",
    "JC": "addr",
    "JNC": "addr",
    "CALL": "addr",
}
TWO_WORD_FORMS = {"rd_imm", "addr"}  # 다음 워드를 피연산자로 쓰는 폼

_REG = re.compile(r"^[Rr]([0-3])$")
_MEM = re.compile(r"^\[\s*[Rr]([0-3])\s*\]$")


class AsmError(Exception):
    pass


def assemble(text):
    """어셈블리 텍스트 → 기계어 워드 리스트."""
    lines = _parse(text)
    labels = _collect_labels(lines)  # 1-pass: 라벨 → 주소
    return _emit(lines, labels)  # 2-pass: 워드 방출


def to_mem(words):
    """Logisim v2.0 raw 메모리 이미지 문자열 (GUI에서 ROM Load Image로 적재)."""
    body = " ".join(f"{w & 0xFFFF:x}" for w in words)
    return "v2.0 raw\n" + body + "\n"


# === 내부 ===


def _parse(text):
    """주석·공백 제거, (라벨, 니모닉, 피연산자리스트) 튜플 리스트로. 라벨만 있는 줄도 허용."""
    out = []
    for raw in text.splitlines():
        line = raw.split(";", 1)[0].strip()
        if not line:
            continue
        label = None
        if ":" in line:
            label, line = line.split(":", 1)
            label, line = label.strip(), line.strip()
        if not line:
            out.append((label, None, []))
            continue
        parts = line.split(None, 1)
        mnem = parts[0].upper()
        ops = [o.strip() for o in parts[1].split(",")] if len(parts) > 1 else []
        out.append((label, mnem, ops))
    return out


def _size(mnem):
    """명령이 차지하는 워드 수."""
    if mnem == ".WORD":
        return 1
    if mnem not in FORMS:
        raise AsmError(f"알 수 없는 명령: {mnem}")
    return 2 if FORMS[mnem] in TWO_WORD_FORMS else 1


def _collect_labels(lines):
    addr = 0
    labels = {}
    for label, mnem, _ in lines:
        if label is not None:
            if label in labels:
                raise AsmError(f"라벨 중복: {label}")
            labels[label] = addr
        if mnem is not None:
            addr += _size(mnem)
    return labels


def _emit(lines, labels):
    words = []
    for label, mnem, ops in lines:
        if mnem is None:
            continue
        if mnem == ".WORD":
            words.append(_imm(ops[0], labels) & 0xFFFF)
        else:
            words.extend(_encode(mnem, ops, labels))
    return words


def _encode(mnem, ops, labels):
    """한 명령을 1~2 워드로 인코딩."""
    op = getattr(isa_sim, mnem)
    form = FORMS[mnem]
    if form == "none":
        return [enc(op)]
    if form == "rd":
        return [enc(op, _reg(ops[0]))]
    if form == "rd_rs":
        return [enc(op, _reg(ops[0]), _reg(ops[1]))]
    if form == "rd_imm":
        return [enc(op, _reg(ops[0])), _imm(ops[1], labels) & 0xFFFF]
    if form == "rd_mem":
        return [enc(op, _reg(ops[0]), _mem(ops[1]))]
    if form == "mem_rs":
        return [enc(op, _mem(ops[0]), _reg(ops[1]))]
    if form == "addr":
        return [enc(op), _imm(ops[0], labels) & 0xFFFF]
    raise AsmError(f"내부 오류: 폼 {form}")


def _reg(tok):
    m = _REG.match(tok)
    if not m:
        raise AsmError(f"레지스터가 아님: {tok}")
    return int(m.group(1))


def _mem(tok):
    m = _MEM.match(tok)
    if not m:
        raise AsmError(f"[Rn] 형식이 아님: {tok}")
    return int(m.group(1))


def _imm(tok, labels):
    if tok in labels:
        return labels[tok]
    try:
        return int(tok, 0)
    except ValueError:
        raise AsmError(f"즉치/라벨 해석 실패: {tok}")


# === 자기검증 (오라클과 대조) ===

_RECURSION = """
    LI R2, 1
    LI R3, 0
    LI R0, 5
    CALL f
    HALT
f:  CMP R0, R3
    JNZ recurse
    RET
recurse:
    PUSH R0
    SUB R0, R2
    CALL f
    POP R1
    ADD R0, R1
    RET
"""

_MIXED = """
    LI R0, 5
    LI R1, 3
    ADD R0, R1
    MOV R2, R0
    LI R3, 16
    ST [R3], R0
    LD R1, [R3]
    PUSH R0
    POP R2
    SUB R0, R1
    JZ done
    LI R0, 99
done:
    HALT
"""


def _selftest():
    # 1. 재귀 — 손인코딩 기대값과 비트일치 + 오라클 R0=15
    rec = assemble(_RECURSION)
    assert rec == [
        7168,
        1,
        7680,
        0,
        6144,
        5,
        43008,
        9,
        2048,
        22912,
        32768,
        13,
        45056,
        38912,
        14592,
        43008,
        9,
        41472,
        12416,
        45056,
    ], rec
    assert isa_sim.run(rec)["R"][0] == 15
    # 2. 혼합 — 손인코딩 기대값 비트일치 + 오라클 R0=0
    mix = assemble(_MIXED)
    assert mix == [
        6144,
        5,
        6656,
        3,
        12416,
        5120,
        7680,
        16,
        11776,
        9088,
        38912,
        41984,
        14464,
        30720,
        17,
        6144,
        99,
        2048,
    ], mix
    assert isa_sim.run(mix)["R"][0] == 0
    print(f"selftest OK  재귀 {len(rec)}워드 R0=15 · 혼합 {len(mix)}워드 R0=0")


def run(argv):
    """CLI: `asm.py in.asm [out.mem]` 어셈블 후 .mem 출력. 인자 없으면 자기검증."""
    # 1. 인자 없으면 오라클 대조 자기검증
    if len(argv) < 2:
        _selftest()
        return 0
    # 2. 입력 어셈블 → 워드
    with open(argv[1], encoding="utf-8") as f:
        words = assemble(f.read())
    # 3. .mem 출력 (파일 또는 stdout)
    mem = to_mem(words)
    if len(argv) >= 3:
        with open(argv[2], "w", encoding="utf-8") as f:
            f.write(mem)
        print(f"{len(words)}워드 → {argv[2]}")
    else:
        sys.stdout.write(mem)
    return 0


if __name__ == "__main__":
    sys.exit(run(sys.argv))
