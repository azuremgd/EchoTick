# 时序回响 · EchoTick · 单周期 RV32 / Logisim 2.15
# 始终由 CPU 决定菜单、位置、碰撞、历史与成绩。外设仅提供按键 FIFO 和显示寄存器。
# s0 画面(0..5) s1 关号(1..10) s2 光标 s3 步数 s4 录制长度
# s5 本体 s6 分身(255 尚未生成) s7 踏板位图 s8 录制字(每键3位，最多10步) s9 当前地图页
# s10 已读事件 s11 通关掩码 gp 键盘基址 tp 显示通道间距
# a1 键码 a2/a3 候选位置 a4 提示 a6 最佳步数 a7 ECALL 服务号
# RAM 4..40 各关最佳，128..164 录制，512..2551 每步前的角色、机关和录制快照。
.text
.globl main
main:
 li a7,34
 li tp,1
 slli tp,tp,28
 li gp,1
 slli gp,gp,14
 li s10,0
 li s11,0
 li s1,1
 li s3,0
 li s4,0
 li s5,0
 li s6,255
 li s7,0
 li s8,0
 li a4,0
 li a6,0
 li t0,40
clean_score:
 sw zero,0(t0)
 addi t0,t0,-4
 bnez t0,clean_score
home:
 li s2,0
 li s0,0
 j paint

# 每次读取一个带序号的事件，提交整幅显示后才确认。可接收短于一个周期的按键。
poll:
 lw t0,0(gp)
 beqz t0,poll
 beq t0,s10,poll
 mv s10,t0
 andi a1,s10,255
 li a4,0
 li t0,8
 beq a1,t0,back
 beqz s0,title
 li t0,1
 beq s0,t0,select_level
 li t0,2
 beq s0,t0,help
 li t0,7
 beq a1,t0,start
 li t0,6
 beq a1,t0,undo
 li t0,3
 beq s0,t0,running
 li t0,9
 beq a1,t0,again
 li t0,5
 bne a1,t0,paint
again:
 li t0,5
 beq s0,t0,start
 li t0,10
 beq s1,t0,open_select
 addi s1,s1,1
 j start
back:
 li t0,3
 sub t1,s0,t0
 srli t1,t1,31
 bnez t1,home
open_select:
 li s0,1
 addi s2,s1,-1
 j paint
help:
 li t0,9
 beq a1,t0,first
 li t0,10
 beq a1,t0,first
 li t0,5
 beq a1,t0,first
 j home
title:
 li t0,10
 beq a1,t0,first
 li t0,11
 beq a1,t0,open_select
 li t0,12
 beq a1,t0,instructions
 li t0,9
 beq a1,t0,choose_title
 li t0,5
 beq a1,t0,choose_title
 addi t1,a1,-20
 srli t0,t1,31
 beqz t0,number
 li t0,4
 beq a1,t0,title_down
 li t0,2
 beq a1,t0,title_down
 li t0,3
 beq a1,t0,title_up
 li t0,1
 bne a1,t0,paint
title_up:
 bnez s2,title_dec
 li s2,3
title_dec:
 addi s2,s2,-1
 j paint
title_down:
 addi s2,s2,1
 li t0,3
 bne s2,t0,paint
 li s2,0
 j paint
choose_title:
 beqz s2,first
 li t0,1
 beq s2,t0,open_select
instructions:
 li s0,2
 j paint
first:
 li s1,1
 j start
select_level:
 li t0,9
 beq a1,t0,choose_map
 li t0,5
 beq a1,t0,choose_map
 addi t1,a1,-20
 srli t0,t1,31
 beqz t0,number
 li t0,1
 beq a1,t0,prev
 li t0,2
 beq a1,t0,next
 li t0,3
 beq a1,t0,flip
 li t0,4
 bne a1,t0,paint
flip:
 addi s2,s2,5
 addi t0,s2,-10
 srli t1,t0,31
 bnez t1,paint
 mv s2,t0
 j paint
prev:
 bnez s2,previous
 li s2,10
previous:
 addi s2,s2,-1
 j paint
next:
 addi s2,s2,1
 li t0,10
 bne s2,t0,paint
 li s2,0
 j paint
number:
 addi t0,t1,-10
 srli t0,t0,31
 beqz t0,paint
 mv s2,t1
choose_map:
 addi s1,s2,1
start:
 li s0,3
 li s2,0
 li s3,0
 li s6,255
 li s7,0
 li s8,0
 addi t0,s1,-1
 slli t0,t0,10
 li s9,3
 slli s9,s9,14
 add s9,s9,t0
 lw s5,640(s9)
 lw s4,644(s9)
 slli t0,s1,2
 lw a6,0(t0)
 j paint

# 出错的那一次不提交坐标，Z 清除失败画面；正常动作则恢复上一步快照。
undo:
 li t0,5
 beq s0,t0,resume
 beqz s3,no_history
 addi s3,s3,-1
 slli t0,s3,3
 lw t1,512(t0)
 lw s8,516(t0)
 andi s5,t1,255
 srli s6,t1,8
 andi s6,s6,255
 srli s7,t1,16
resume:
 li s0,3
 j paint
no_history:
 li a4,4
 j paint

running:
 # 对局只响应四个方向。空格不会让分身偷走一步。
 li t0,5
 beq a1,t0,no_wait
 addi t0,a1,-5
 srli t0,t0,31
 beqz t0,paint
 li t0,255
 beq s3,t0,limit
 mv t4,s7
 mv a0,s5
 mv a5,a1
 jal move
 bnez a4,paint
 mv a2,a0
 li t0,254
 beq a2,t0,fall
 mv a3,s6
 sub t3,s3,s4
 srli t0,t3,31
 bnez t0,record
 sub t0,t3,s4
 srli t0,t0,31
 beqz t0,collide
 # 分身按照原按键移动；读取的是本步开始时的机关状态。
 slli t3,t3,2
 lw a5,128(t3)
 mv a0,s6
 jal move
 mv a3,a0
 li a4,0
 li t0,254
 beq a3,t0,fall
 j collide
record:
 addi t0,s3,1
 bne t0,s4,collide
 lw a3,640(s9)
collide:
 # a2/a3 为双方按旧机关状态移动后的候选坐标。先判同格和迎面交换。
 beq a2,a3,overlap
 bne a2,s6,pad_update
 beq a3,s5,crossed

pad_update:
 # 位置 255 表示尚无分身，页内第 255 字恒为零。
 slli t0,a2,2
 add t0,t0,s9
 lw t2,0(t0)
 slli t0,a3,2
 add t0,t0,s9
 lw t3,0(t0)
 or t0,t2,t3
 srli t0,t0,20
 andi t0,t0,3
 beq t4,t0,check_pair
 mv t4,t0
 # A/B 可各有多块踏板，离开一块同时踩中另一块时桥面始终保持。
 # 只有活动地板才重新查落点，静止在紫门上的角色不会来回传送。
 srli t0,t2,28
 andi t0,t0,1
 beqz t0,drop_echo
 jal landing
 mv a2,a0
 li t0,254
 beq a2,t0,fall
drop_echo:
 srli t0,t3,28
 andi t0,t0,1
 beqz t0,settled
 mv t2,t3
 jal landing
 mv a3,a0
 li t0,254
 beq a3,t0,fall
settled:
 # 落下后可能压到新的按钮。继续结算，直到踏板位图不再改变。
 beq a2,a3,overlap
 j pad_update
check_pair:
 bne a2,s6,commit
 beq a3,s5,crossed
commit:
 # 保存安全帧。每步 8 字节，撤销后覆盖分支上的旧指令。
 slli t0,s3,3
 slli t1,s6,8
 or t1,t1,s5
 slli t2,s7,16
 or t1,t1,t2
 sw t1,512(t0)
 sw s8,516(t0)
 sub t0,s3,s4
 srli t0,t0,31
 beqz t0,positions
 slli t0,s3,2
 sw a1,128(t0)
 mv t1,a1
 mv t2,s3
 beqz t2,append
shift:
 slli t1,t1,3
 addi t2,t2,-1
 bnez t2,shift
append:
 or s8,s8,t1
positions:
 mv s5,a2
 mv s6,a3
 addi s3,s3,1
 mv s7,t4
goal:
 lw t0,648(s9)
 bne s5,t0,paint
 li s0,4
 lw t0,652(s9)
 or s11,s11,t0
 beqz a6,save
 sub t0,s3,a6
 srli t0,t0,31
 beqz t0,paint
save:
 mv a6,s3
 slli t0,s1,2
 sw a6,0(t0)
 j paint
no_wait:
 li a4,10
 j paint
limit:
 li a4,8
 j paint
overlap:
 li a4,5
 j failed
crossed:
 li a4,6
 j failed
fall:
 li a4,7
failed:
 li s0,5
 j paint

# 输入 a0 格号、a5 方向、t4 两路机关。返回 a0 落点、a4 无效原因。
# 走完整架梯子只用一步。编译器保证梯端有平台，不能是门、桥或翻板。
move:
 li t0,1
 beq a5,t0,left
 li t0,2
 beq a5,t0,right
 slli t0,a0,2
 add t0,t0,s9
 lw t1,0(t0)
 li t0,3
 beq a5,t0,up
 srli t1,t1,25
 andi t1,t1,7
 beqz t1,no_ladder
 slli t1,t1,4
 add a0,a0,t1
 ret
up:
 srli t1,t1,22
 andi t1,t1,7
 beqz t1,no_ladder
 slli t1,t1,4
 sub a0,a0,t1
 ret
left:
 andi t0,a0,15
 beqz t0,wall
 addi t1,a0,-1
 j lookup
right:
 andi t0,a0,15
 li t1,15
 beq t0,t1,wall
 addi t1,a0,1
lookup:
 slli t1,t1,2
 add t1,t1,s9
 lw t2,0(t1)
 srli t0,t2,18
 andi t0,t0,3
 beqz t0,landing
 and t0,t0,t4
 beqz t0,locked
landing:
 # 每格保存默认及通电时的静态落点。16..17 位指明选择哪一路。
 # 目标可能是本层、下层、传送门的另一端、墙(253)或深渊(254)。
 srli t0,t2,16
 and t0,t0,t4
 beqz t0,normal
 srli t2,t2,8
normal:
 andi t2,t2,255
 li t0,253
 beq t2,t0,wall
 mv a0,t2
 ret
no_ladder:
 li a4,1
 ret
wall:
 li a4,2
 ret
locked:
 li a4,3
 ret

# ECALL 34：1位置和机关，2录制字，3成绩及提示，0原子提交，4事件确认。
paint:
 # 仅在所有回放动作结束后提示。此时地形和后续可能性取决于双方落点。
 bnez a4,render
 li t0,3
 bne s0,t0,render
 slli t0,s4,1
 sub t0,s3,t0
 srli t0,t0,31
 bnez t0,render
 # 每个 ROM 字装两个 16 位连通性字段，起始字节偏移 164*4。
 srli t0,s6,1
 slli t0,t0,2
 add t0,t0,s9
 lw t0,656(t0)
 andi t1,s6,1
 beqz t1,ghost_group
 srli t0,t0,16
ghost_group:
 srli t0,t0,12
 andi t0,t0,15
 srli t1,s5,1
 slli t1,t1,2
 add t1,t1,s9
 lw t1,656(t1)
 andi t2,s5,1
 beqz t2,group_shift
 srli t1,t1,16
group_shift:
 beqz t0,reach
 srli t1,t1,1
 addi t0,t0,-1
 j group_shift
reach:
 andi t1,t1,1
 bnez t1,render
 li a4,9
render:
 slli a0,s7,16
 # 每个 ECALL 有 28 位载荷。30 位录制的最高两位放到位置字的 18..19 位。
 srli t0,s8,28
 slli t0,t0,18
 or a0,a0,t0
 slli t0,s6,8
 or a0,a0,t0
 or a0,a0,s5
 or a0,a0,tp
 ecall
 slli a0,tp,1
 slli t0,s8,4
 srli t0,t0,4
 or a0,a0,t0
 ecall
 slli a0,tp,1
 or a0,a0,tp
 slli t0,s11,8
 or a0,a0,t0
 slli t0,a4,18
 or a0,a0,t0
 or a0,a0,a6
 ecall
 slli a0,s4,20
 slli t0,s3,12
 or a0,a0,t0
 slli t0,s2,8
 or a0,a0,t0
 slli t0,s1,4
 or a0,a0,t0
 or a0,a0,s0
 ecall
 slli a0,tp,2
 or a0,a0,s10
 ecall
 j poll
