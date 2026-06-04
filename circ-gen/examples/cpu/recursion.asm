; 재귀 합 — f(n) = n + f(n-1), f(0) = 0.  결과 f(5) = 15가 R0에.
; CALL/RET와 스택(PUSH/POP)으로 5단계 재귀. asm.py로 .mem 빌드해 CPU ROM에 적재.
; 빌드:  python asm.py recursion.asm recursion.mem

        LI   R2, 1          ; 상수 1 (감산용)
        LI   R3, 0          ; 상수 0 (비교용)
        LI   R0, 5          ; n = 5
        CALL f
        HALT                ; R0 = 15

f:      CMP  R0, R3         ; n == 0 ?
        JNZ  recurse
        RET                 ; 기저: f(0) = 0 (R0 이미 0)

recurse:
        PUSH R0             ; n 저장
        SUB  R0, R2         ; R0 = n - 1
        CALL f              ; R0 = f(n-1)
        POP  R1             ; 저장한 n 복원
        ADD  R0, R1         ; R0 = f(n-1) + n
        RET
