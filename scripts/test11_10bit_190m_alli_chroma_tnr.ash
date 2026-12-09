sleep 12
writel 0x002104a8 0xea00012a
writel 0x002102bc 0xe3833001
writel 0x0013f2c4 0xe3a01001
writel 0x00ab9c84 0x433e0000
writel 0x00ab9cb4 0x433e0000
writel 0x00ab9ce4 0x433e0000
writel 0x00ab9e64 0x433e0000
writel 0x00ab9e94 0x433e0000
writel 0x00ab9ec4 0x433e0000
writel 0x00ab9ef4 0x433e0000
writel 0x00ab9f24 0x433e0000
writel 0x00ab9f54 0x433e0000
writel 0x00aba044 0x433e0000
writel 0x00aba074 0x433e0000
writel 0x00aba0a4 0x433e0000
writel 0x00aba0d4 0x433e0000
writel 0x00aba104 0x433e0000
t dsp cfg vdointc2y10bit 1
t dsp cfg vdoextc2y10bit 1
t dsp cfg vdomctf10bit 1
t dsp cfg vdostrm10bit 1
t app test record dual 0
t app test record duals 0
t app test record enctype 0 1
t imgproc -adj off
t img -ituner mode 0
t img -ituner load c:\chroma_only_tnr.txt

