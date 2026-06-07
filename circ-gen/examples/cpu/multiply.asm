; 곱셈 6×7=42 — 하드웨어 곱셈기 없이 7을 6번 더해서 곱한다.
; R0=곱(결과, 0→7→…→42), R1=더할값 7, R2=반복수 6→0, R3=감산상수 1.
; 빌드:  python asm.py multiply.asm multiply.mem

        LI   R0, 0          ; product = 0
        LI   R1, 7          ; addend  = 7
        LI   R2, 6          ; count   = 6
        LI   R3, 1          ; step    = 1
loop:   ADD  R0, R1         ; product += 7
        SUB  R2, R3         ; count -= 1   (count==0 이면 Z=1)
        JNZ  loop           ; count != 0 이면 반복
        HALT                ; R0 = 42
