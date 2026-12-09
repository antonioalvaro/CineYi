sleep 12
readl 0x002104a8
readl 0x002102bc
writel 0x002104a8 0xea00012a
writel 0x002102bc 0xe3833001
readl 0x002104a8
readl 0x002102bc
t dsp cmd enc on
t dsp cmd sys on
t dsp cfg vdointc2y10bit 1
t dsp cfg vdoextc2y10bit 1
t dsp cfg vdomctf10bit 1
t dsp cfg vdostrm10bit 1
t app test record dual 0
t app test record duals 0
t app test record enctype 0 1

