"""미니 C 컴파일러 (P5) — 고수준 언어를 어셈블리로.

작은 C 유사 언어(함수·int 지역변수·if/else·while·return·+/-·비교·함수호출·재귀)를
이 CPU의 어셈블리로 컴파일한다. 출력 asm는 asm.py로 기계어가 되고 CPU에서 실행된다.
컴파일 결과는 isa_sim(P0 오라클)과 대조해 검증 — 고수준 소스부터 회로 실행까지 한 줄로 닫힌다.

호출 규약 (ISA 무변경):
  R3 = 프레임 포인터(FP). 범용 레지스터라 ALU로 직접 가감 가능 → SP↔레지스터 이동 불필요.
  인자는 R0~R2(≤3개)로 전달, 반환값 R0. 프레임(인자+지역변수)은 메모리[FP+offset],
  복귀주소는 하드웨어 스택(CALL/RET), 식 임시값도 하드웨어 스택(PUSH/POP).
  프롤로그: PUSH R3(이전 FP 저장); FP -= framesize; 인자를 프레임에 저장.
  에필로그: POP R3(이전 FP 복원); RET.  데이터 스택은 0x4000에서 아래로 자람.

문법:
  program := func+
  func    := 'int' IDENT '(' ('int' IDENT (',' 'int' IDENT)*)? ')' block
  block   := '{' stmt* '}'
  stmt    := 'int' IDENT ('=' expr)? ';' | IDENT '=' expr ';' | 'return' expr ';'
           | 'if' '(' cond ')' block ('else' block)? | 'while' '(' cond ')' block | expr ';'
  cond    := expr ('=='|'!='|'<'|'<='|'>'|'>=') expr
  expr    := term (('+'|'-') term)*
  term    := INT | IDENT | IDENT '(' (expr (',' expr)*)? ')' | '(' expr ')'
"""

import re
import sys

import asm
import isa_sim

FP_BASE = 0x4000  # 데이터 스택 시작 (아래로 자람)
MMIO_OUT = 0xFF00  # 이 주소에 ST하면 터미널로 한 글자 출력 (isa_sim·datapath와 일치)
KEYWORDS = {"int", "return", "if", "else", "while"}
# cond 연산자 → CMP 피연산자 순서 뒤집기 여부 + 조건이 '거짓'일 때 건너뛸 분기
#   CMP a,b: Z=(a==b), C=(a<b, unsigned).  음이 아닌 정수 가정.
COND_FALSE_JUMP = {
    "==": (False, "JNZ"),
    "!=": (False, "JZ"),
    "<": (False, "JNC"),
    ">=": (False, "JC"),
    ">": (True, "JNC"),
    "<=": (True, "JC"),  # a>b ⟺ b<a → CMP b,a
}


# === 렉서 ===

_TOKEN = re.compile(
    r"""
    \s+
  | //[^\n]*
  | (?P<num>\d+|0[xX][0-9a-fA-F]+)
  | (?P<str>"(?:\\.|[^"\\])*")
  | (?P<id>[A-Za-z_]\w*)
  | (?P<op>==|!=|<=|>=|[-+(){};,=<>])
""",
    re.VERBOSE,
)


def tokenize(src):
    """소스 → 토큰 리스트 [(kind, text)]. kind: num/id/kw/op."""
    toks, pos = [], 0
    while pos < len(src):
        m = _TOKEN.match(src, pos)
        if not m:
            raise SyntaxError(f"렉서 실패 @{pos}: {src[pos : pos + 10]!r}")
        pos = m.end()
        if m.group("num"):
            toks.append(("num", int(m.group("num"), 0)))
        elif m.group("str"):
            body = m.group("str")[1:-1]
            decoded = body.encode().decode("unicode_escape")
            toks.append(("str", decoded))
        elif m.group("id"):
            word = m.group("id")
            toks.append(("kw" if word in KEYWORDS else "id", word))
        elif m.group("op"):
            toks.append(("op", m.group("op")))
    toks.append(("eof", None))
    return toks


# === 파서 (재귀하강) → AST (튜플) ===


class Parser:
    def __init__(self, toks):
        self.toks = toks
        self.i = 0

    def peek(self):
        return self.toks[self.i]

    def next(self):
        t = self.toks[self.i]
        self.i += 1
        return t

    def eat(self, kind, text=None):
        k, v = self.next()
        if k != kind or (text is not None and v != text):
            raise SyntaxError(f"기대 {kind} {text}, 실제 {k} {v}")
        return v

    def program(self):
        funcs = []
        while self.peek()[0] != "eof":
            funcs.append(self.func())
        return funcs

    def func(self):
        self.eat("kw", "int")
        name = self.eat("id")
        self.eat("op", "(")
        params = []
        if not self._is("op", ")"):
            self.eat("kw", "int")
            params.append(self.eat("id"))
            while self._is("op", ","):
                self.next()
                self.eat("kw", "int")
                params.append(self.eat("id"))
        self.eat("op", ")")
        body = self.block()
        return ("func", name, params, body)

    def block(self):
        self.eat("op", "{")
        stmts = []
        while not self._is("op", "}"):
            stmts.append(self.stmt())
        self.eat("op", "}")
        return stmts

    def stmt(self):
        if self._is("id", "print"):  # 빌트인: print("문자열");
            self.next()
            self.eat("op", "(")
            s = self.eat("str")
            self.eat("op", ")")
            self.eat("op", ";")
            return ("print", s)
        if self._is("kw", "int"):
            self.next()
            name = self.eat("id")
            init = None
            if self._is("op", "="):
                self.next()
                init = self.expr()
            self.eat("op", ";")
            return ("decl", name, init)
        if self._is("kw", "return"):
            self.next()
            e = self.expr()
            self.eat("op", ";")
            return ("return", e)
        if self._is("kw", "if"):
            self.next()
            self.eat("op", "(")
            c = self.cond()
            self.eat("op", ")")
            then = self.block()
            els = self.block() if self._take("kw", "else") else None
            return ("if", c, then, els)
        if self._is("kw", "while"):
            self.next()
            self.eat("op", "(")
            c = self.cond()
            self.eat("op", ")")
            return ("while", c, self.block())
        # 대입 또는 식 문장
        if self.peek()[0] == "id" and self.toks[self.i + 1] == ("op", "="):
            name = self.eat("id")
            self.eat("op", "=")
            e = self.expr()
            self.eat("op", ";")
            return ("assign", name, e)
        e = self.expr()
        self.eat("op", ";")
        return ("exprstmt", e)

    def cond(self):
        left = self.expr()
        op = self.eat("op")
        if op not in COND_FALSE_JUMP:
            raise SyntaxError(f"비교 연산자가 아님: {op}")
        return ("cond", op, left, self.expr())

    def expr(self):
        node = self.term()
        while self._is("op", "+") or self._is("op", "-"):
            op = self.next()[1]
            node = ("binop", op, node, self.term())
        return node

    def term(self):
        k, v = self.next()
        if k == "num":
            return ("num", v)
        if k == "id":
            if self._is("op", "("):  # 함수 호출
                self.next()
                args = []
                if not self._is("op", ")"):
                    args.append(self.expr())
                    while self._is("op", ","):
                        self.next()
                        args.append(self.expr())
                self.eat("op", ")")
                return ("call", v, args)
            return ("var", v)
        if (k, v) == ("op", "("):
            e = self.expr()
            self.eat("op", ")")
            return e
        raise SyntaxError(f"term 기대, 실제 {k} {v}")

    # 소형 헬퍼
    def _is(self, kind, text):
        return self.peek() == (kind, text)

    def _take(self, kind, text):
        if self._is(kind, text):
            self.next()
            return True
        return False


# === 코드젠: AST → asm 라인 ===


class Codegen:
    def __init__(self):
        self.lines = []
        self.label_n = 0

    def emit(self, line):
        self.lines.append(line)

    def label(self, prefix):
        self.label_n += 1
        return f"_{prefix}{self.label_n}"

    def compile(self, funcs):
        # 1. 시작 스텁: FP 초기화 → main 호출 → HALT
        self.emit(f"        LI   R3, {FP_BASE}")
        self.emit("        CALL main")
        self.emit("        HALT")
        # 2. 각 함수
        for _, name, params, body in funcs:
            self.gen_func(name, params, body)
        return "\n".join(self.lines) + "\n"

    def gen_func(self, name, params, body):
        syms, framesize = self._frame(params, body)
        epi = f"_epi_{name}"
        self.emit(f"{name}:")
        # 프롤로그 — 이전 FP 저장, 인자 임시 보관, 새 프레임, 인자 저장.
        # FP 계산(SUB)이 R0~R2를 클로버하므로 인자를 먼저 HW스택에 피신시킨 뒤 프레임에 넣는다.
        self.emit("        PUSH R3")
        for idx in range(len(params)):  # 인자 R0~R(n-1) → HW스택
            self.emit(f"        PUSH R{idx}")
        self.emit(f"        LI   R1, {framesize}")
        self.emit("        SUB  R3, R1")  # 새 FP (이제 R0~R2 자유)
        for idx in reversed(range(len(params))):  # 역순 pop → 프레임 슬롯
            self.emit("        POP  R0")
            self._store_off(syms[params[idx]], "R0")
        for st in body:
            self.gen_stmt(st, syms, epi)
        # 폴스루 기본 반환 0
        self.emit(f"{epi}:")
        self.emit("        POP  R3")
        self.emit("        RET")

    def _frame(self, params, body):
        """심볼 → 프레임 오프셋(인자 먼저, 지역변수 다음). (syms, framesize)."""
        names = list(params)
        for st in body:
            self._collect_decls(st, names)
        syms = {n: i for i, n in enumerate(names)}
        return syms, len(names)

    def _collect_decls(self, st, names):
        if st[0] == "decl" and st[1] not in names:
            names.append(st[1])
        elif st[0] == "if":
            for s in st[2]:
                self._collect_decls(s, names)
            for s in st[3] or []:
                self._collect_decls(s, names)
        elif st[0] == "while":
            for s in st[2]:
                self._collect_decls(s, names)

    # --- 문장 ---

    def gen_stmt(self, st, syms, epi):
        kind = st[0]
        if kind == "decl":
            if st[2] is not None:
                self.gen_expr(st[2], syms)
                self._store_off(syms[st[1]], "R0")
        elif kind == "assign":
            self.gen_expr(st[2], syms)
            self._store_off(syms[st[1]], "R0")
        elif kind == "return":
            self.gen_expr(st[1], syms)
            self.emit(f"        JMP  {epi}")
        elif kind == "exprstmt":
            self.gen_expr(st[1], syms)
        elif kind == "if":
            self._gen_if(st, syms, epi)
        elif kind == "while":
            self._gen_while(st, syms, epi)
        elif kind == "print":
            self._gen_print(st[1])

    def _gen_print(self, text):
        """문자열을 글자별로 MMIO 주소에 ST. R2에 주소 한 번 잡고 글자마다 LI R0;ST."""
        self.emit(f"        LI   R2, {MMIO_OUT}")
        for ch in text:
            self.emit(f"        LI   R0, {ord(ch)}")
            self.emit("        ST   [R2], R0")

    def _gen_if(self, st, syms, epi):
        _, cond, then, els = st
        l_else, l_end = self.label("else"), self.label("endif")
        self.gen_cond_skip(cond, l_else, syms)  # 거짓이면 else로
        for s in then:
            self.gen_stmt(s, syms, epi)
        self.emit(f"        JMP  {l_end}")
        self.emit(f"{l_else}:")
        for s in els or []:
            self.gen_stmt(s, syms, epi)
        self.emit(f"{l_end}:")

    def _gen_while(self, st, syms, epi):
        _, cond, body = st
        l_top, l_end = self.label("while"), self.label("endwhile")
        self.emit(f"{l_top}:")
        self.gen_cond_skip(cond, l_end, syms)  # 거짓이면 탈출
        for s in body:
            self.gen_stmt(s, syms, epi)
        self.emit(f"        JMP  {l_top}")
        self.emit(f"{l_end}:")

    def gen_cond_skip(self, cond, label, syms):
        """조건이 거짓이면 label로 분기 (CMP + 역조건 점프)."""
        _, op, a, b = cond
        swap, jump = COND_FALSE_JUMP[op]
        x, y = (b, a) if swap else (a, b)
        self.gen_expr(x, syms)
        self.emit("        PUSH R0")
        self.gen_expr(y, syms)
        self.emit("        MOV  R1, R0")
        self.emit("        POP  R0")
        self.emit("        CMP  R0, R1")
        self.emit(f"        {jump:<4} {label}")

    # --- 식 (결과 R0) ---

    def gen_expr(self, e, syms):
        kind = e[0]
        if kind == "num":
            self.emit(f"        LI   R0, {e[1]}")
        elif kind == "var":
            self._load_off(syms[e[1]], "R0")
        elif kind == "binop":
            self.gen_expr(e[2], syms)
            self.emit("        PUSH R0")
            self.gen_expr(e[3], syms)
            self.emit("        MOV  R1, R0")
            self.emit("        POP  R0")
            self.emit(f"        {'ADD' if e[1] == '+' else 'SUB'}  R0, R1")
        elif kind == "call":
            self._gen_call(e, syms)
        else:
            raise AssertionError(f"식 종류 미지원: {kind}")

    def _gen_call(self, e, syms):
        _, name, args = e
        if len(args) > 3:
            raise SyntaxError(f"인자 3개 초과 미지원: {name}")
        for a in args:  # 각 인자 평가 후 HW스택에
            self.gen_expr(a, syms)
            self.emit("        PUSH R0")
        for idx in reversed(range(len(args))):  # 역순 pop → R0..R(n-1)
            self.emit(f"        POP  R{idx}")
        self.emit(f"        CALL {name}")

    # --- 프레임 메모리 접근: addr = FP + off ---

    def _load_off(self, off, dst):
        self.emit(f"        LI   R2, {off}")
        self.emit("        ADD  R2, R3")
        self.emit(f"        LD   {dst}, [R2]")

    def _store_off(self, off, src):
        self.emit(f"        LI   R2, {off}")
        self.emit("        ADD  R2, R3")
        self.emit(f"        ST   [R2], {src}")


def compile_text(src):
    """소스 텍스트 → asm 텍스트."""
    funcs = Parser(tokenize(src)).program()
    return Codegen().compile(funcs)


# === 자기검증 (컴파일 → asm → 기계어 → 오라클) ===

_PROGS = {
    "sum(5)=15": (
        """
        int sum(int n) {
            if (n == 0) { return 0; }
            return n + sum(n - 1);
        }
        int main() { return sum(5); }
    """,
        15,
    ),
    "fib(10)=55": (
        """
        int fib(int n) {
            if (n < 2) { return n; }
            return fib(n - 1) + fib(n - 2);
        }
        int main() { return fib(10); }
    """,
        55,
    ),
    "gcd(36,24)=12": (
        """
        int gcd(int a, int b) {
            while (a != b) {
                if (a > b) { a = a - b; }
                else { b = b - a; }
            }
            return a;
        }
        int main() { return gcd(36, 24); }
    """,
        12,
    ),
}


def _selftest():
    for label, (src, expected) in _PROGS.items():
        words = asm.assemble(compile_text(src))
        got = isa_sim.run(words)["R"][0]
        assert got == expected, f"{label}: got {got}"
        print(f"  {label:16} OK  ({len(words)}워드)")
    # print 빌트인 — 오라클 out 버퍼가 문자열과 일치
    src = 'int main() { print("Hello, World!\\n"); return 0; }'
    words = asm.assemble(compile_text(src))
    out = "".join(chr(c) for c in isa_sim.run(words)["out"])
    assert out == "Hello, World!\n", repr(out)
    print(f"  {'print hello':16} OK  ({len(words)}워드, out={out!r})")
    print("selftest OK  컴파일→asm→오라클 일치")


def run(argv):
    """CLI: `cc.py in.c [out.mem]` 컴파일. 인자 없으면 자기검증."""
    # 1. 인자 없으면 오라클 대조 자기검증
    if len(argv) < 2:
        _selftest()
        return 0
    # 2. 소스 컴파일 → asm → 기계어
    with open(argv[1], encoding="utf-8") as f:
        words = asm.assemble(compile_text(f.read()))
    # 3. .mem 출력 (파일) 또는 asm (stdout)
    if len(argv) >= 3:
        with open(argv[2], "w", encoding="utf-8") as f:
            f.write(asm.to_mem(words))
        print(f"{len(words)}워드 → {argv[2]}")
    else:
        sys.stdout.write(compile_text(open(argv[1], encoding="utf-8").read()))
    return 0


if __name__ == "__main__":
    sys.exit(run(sys.argv))
