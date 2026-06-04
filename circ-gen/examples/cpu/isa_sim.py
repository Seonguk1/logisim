"""CPU ISA 레퍼런스 시뮬레이터 (P0 오라클).

16비트 멀티사이클 CPU의 *의도된 동작*을 Python으로 고정한다. 이후 회로 CPU(circ-gen)는
같은 기계어를 돌려 레지스터·메모리·플래그가 이 시뮬과 일치해야 한다 — 단계별 검증의 기준.

상태: 범용 레지스터 R0–R3, SP, PC, 플래그 Z·C. Harvard: 프로그램(명령) ROM + 데이터 RAM.
기계어: 16비트 워드열. 즉치/주소가 필요한 명령(li·분기·call)은 다음 워드를 피연산자로 쓴다.
인코딩: [opcode:5][rd:2][rs:2][unused:7].  (스택은 아래로 자람.)
"""

MASK = 0xFFFF
MMIO_OUT = 0xFF00  # 이 주소에 ST하면 RAM이 아니라 터미널로 한 글자 출력 (MMIO)

# fmt: off
(NOP, HALT, MOV, LI, LD, ST, ADD, SUB, AND, OR, XOR, CMP, SHL, SHR,
 JMP, JZ, JNZ, JC, JNC, PUSH, POP, CALL, RET) = range(23)
# fmt: on
TWO_WORD = {LI, JMP, JZ, JNZ, JC, JNC, CALL}  # 다음 워드를 피연산자로


def enc(op, rd=0, rs=0):
    """레지스터형 명령 한 워드 인코딩 (테스트용; 정식 어셈블러는 P4)."""
    return ((op & 0x1F) << 11) | ((rd & 3) << 9) | ((rs & 3) << 7)


def run(program, ram=None, max_steps=100000):
    """program: 16비트 워드 리스트. 최종 상태(R, sp, pc, Z, C, ram, steps) 반환."""
    R = [0, 0, 0, 0]
    sp = pc = 0
    Z = C = 0
    ram = dict(ram or {})
    out = []  # MMIO 터미널 출력 누적 (0xFF00 ST)
    for steps in range(1, max_steps + 1):
        instr = program[pc] & MASK
        op, rd, rs = (instr >> 11) & 0x1F, (instr >> 9) & 3, (instr >> 7) & 3
        imm = None
        if op in TWO_WORD:
            imm = program[pc + 1] & MASK
            pc += 2
        else:
            pc += 1

        if op == NOP:
            pass
        elif op == HALT:
            return {
                "R": R,
                "sp": sp,
                "pc": pc,
                "Z": Z,
                "C": C,
                "ram": ram,
                "out": out,
                "steps": steps,
            }
        elif op == MOV:
            R[rd] = R[rs]
        elif op == LI:
            R[rd] = imm
        elif op == LD:
            R[rd] = ram.get(R[rs], 0)
        elif op == ST:
            if R[rd] == MMIO_OUT:
                out.append(R[rs] & 0x7F)  # 터미널로 한 글자
            else:
                ram[R[rd]] = R[rs]
        elif op == ADD:
            t = R[rd] + R[rs]
            C = 1 if t > MASK else 0
            R[rd] = t & MASK
            Z = R[rd] == 0
        elif op == SUB:
            t = R[rd] - R[rs]
            C = 1 if t < 0 else 0
            R[rd] = t & MASK
            Z = R[rd] == 0
        elif op == CMP:
            t = R[rd] - R[rs]
            C = 1 if t < 0 else 0
            Z = (t & MASK) == 0
        elif op == AND:
            R[rd] &= R[rs]
            C = 0
            Z = R[rd] == 0
        elif op == OR:
            R[rd] |= R[rs]
            C = 0
            Z = R[rd] == 0
        elif op == XOR:
            R[rd] ^= R[rs]
            C = 0
            Z = R[rd] == 0
        elif op == SHL:
            C = (R[rd] >> 15) & 1
            R[rd] = (R[rd] << 1) & MASK
            Z = R[rd] == 0
        elif op == SHR:
            C = R[rd] & 1
            R[rd] >>= 1
            Z = R[rd] == 0
        elif op == JMP:
            pc = imm
        elif op == JZ:
            pc = imm if Z else pc
        elif op == JNZ:
            pc = imm if not Z else pc
        elif op == JC:
            pc = imm if C else pc
        elif op == JNC:
            pc = imm if not C else pc
        elif op == PUSH:
            sp = (sp - 1) & MASK
            ram[sp] = R[rd]
        elif op == POP:
            R[rd] = ram.get(sp, 0)
            sp = (sp + 1) & MASK
        elif op == CALL:
            sp = (sp - 1) & MASK
            ram[sp] = pc
            pc = imm
        elif op == RET:
            pc = ram.get(sp, 0)
            sp = (sp + 1) & MASK
        else:
            raise ValueError(f"unknown opcode {op}")
    raise RuntimeError("max_steps exceeded (무한 루프?)")


def _selftest():
    # sum = 1+2+3+4+5 = 15  (i=1..5 while i<6)
    prog = [
        enc(LI, 0),
        0,  # R0 = 0  (sum)
        enc(LI, 1),
        1,  # R1 = 1  (i)
        enc(LI, 2),
        6,  # R2 = 6  (n+1)
        enc(LI, 3),
        1,  # R3 = 1  (step)
        enc(CMP, 1, 2),  # 8  loop: cmp i, 6  -> C=1 if i<6
        enc(JNC),
        15,  # 9  if i>=6 goto end(15)
        enc(ADD, 0, 1),  # 11 sum += i
        enc(ADD, 1, 3),  # 12 i += 1
        enc(JMP),
        8,  # 13 goto loop
        enc(HALT),  # 15 end
    ]
    s = run(prog)
    assert s["R"][0] == 15, s
    assert s["R"][1] == 6, s
    print(f"selftest OK  R0(sum)={s['R'][0]}  R1(i)={s['R'][1]}  steps={s['steps']}")


if __name__ == "__main__":
    _selftest()
