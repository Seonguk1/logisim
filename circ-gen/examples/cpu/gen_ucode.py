"""마이크로코드 ROM 생성기 (P2) — 단일사이클 제어 디코더를 ROM 내용물로.

제어 디코더는 조합 함수 {opcode, zf, cf} -> 16비트 제어워드다. 이를 128엔트리
(주소 = opcode<<2 | zf<<1 | cf) ROM으로 굽는다. cpu.json의 ucode ROM `contents`가
이 출력이다. 제어표는 DatapathTest.java의 decode()와 동일(P1.5에서 오라클 검증됨).

제어워드 비트 패킹(LSB first) — cpu.json의 split 배선과 일치해야 함:
  bit0   reg_we
  bit1-2 win_sel   (0=ALU,1=RAM,2=imm,3=R[rs])
  bit3-5 alu_op    (0=add,1=sub,2=and,3=or,4=xor,5=shl,6=shr)
  bit6   flag_we
  bit7-8 pc_src    (0=pc+1,1=pc+2,2=imm,3=RAM)
  bit9-10 sp_src   (0=hold,1=sp-1,2=sp+1)
  bit11  mem_w
  bit12-13 addr_sel (0=R[rd],1=R[rs],2=sp,3=sp-1)
  bit14-15 din_sel  (0=R[rs],1=R[rd],2=pc+2)
"""

# opcode (isa_sim.py와 동일 순서)
(
    NOP,
    HALT,
    MOV,
    LI,
    LD,
    ST,
    ADD,
    SUB,
    AND,
    OR,
    XOR,
    CMP,
    SHL,
    SHR,
    JMP,
    JZ,
    JNZ,
    JC,
    JNC,
    PUSH,
    POP,
    CALL,
    RET,
) = range(23)
# ALU op 선택값
A_ADD, A_SUB, A_AND, A_OR, A_XOR, A_SHL, A_SHR = range(7)


def decode(op, zf, cf):
    """{reg_we, win_sel, alu_op, flag_we, pc_src, sp_src, mem_w, addr_sel, din_sel}."""
    c = [0] * 9  # 전부 0 기본 (NOP/HALT 포함)
    if op == MOV:
        c[0], c[1] = 1, 3
    elif op == LI:
        c[0], c[1], c[4] = 1, 2, 1
    elif op == LD:
        c[0], c[1], c[7] = 1, 1, 1
    elif op == ST:
        c[6], c[7], c[8] = 1, 0, 0
    elif op in (ADD, SUB, AND, OR, XOR, SHL, SHR):
        c[0], c[1], c[3] = 1, 0, 1
        c[2] = {
            ADD: A_ADD,
            SUB: A_SUB,
            AND: A_AND,
            OR: A_OR,
            XOR: A_XOR,
            SHL: A_SHL,
            SHR: A_SHR,
        }[op]
    elif op == CMP:
        c[2], c[3] = A_SUB, 1  # 쓰기 없이 플래그만
    elif op == JMP:
        c[4] = 2
    elif op == JZ:
        c[4] = 2 if zf else 1
    elif op == JNZ:
        c[4] = 1 if zf else 2
    elif op == JC:
        c[4] = 2 if cf else 1
    elif op == JNC:
        c[4] = 1 if cf else 2
    elif op == PUSH:
        c[6], c[7], c[8], c[5] = 1, 3, 1, 1
    elif op == POP:
        c[0], c[1], c[7], c[5] = 1, 1, 2, 2
    elif op == CALL:
        c[6], c[7], c[8], c[5], c[4] = 1, 3, 2, 1, 2
    elif op == RET:
        c[4], c[7], c[5] = 3, 2, 2
    return c


def pack(c):
    """제어신호 9개를 16비트 워드로 (LSB first)."""
    reg_we, win_sel, alu_op, flag_we, pc_src, sp_src, mem_w, addr_sel, din_sel = c
    return (
        reg_we
        | (win_sel << 1)
        | (alu_op << 3)
        | (flag_we << 6)
        | (pc_src << 7)
        | (sp_src << 9)
        | (mem_w << 11)
        | (addr_sel << 12)
        | (din_sel << 14)
    )


def build_rom():
    """128엔트리 제어워드 ROM. 주소 = opcode<<2 | zf<<1 | cf."""
    rom = []
    for op in range(32):
        for zf in (0, 1):
            for cf in (0, 1):
                rom.append(pack(decode(op, zf, cf)))
    return rom


if __name__ == "__main__":
    rom = build_rom()
    print(", ".join(str(w) for w in rom))
