# CineYi Diagnostic: RAM Usage + SD Card Write Speed Benchmark
# Copy to SD card root as autoexec.ash, boot camera, wait ~30 seconds, then check RtosActive.log
sleep 12

# 1. RAM / Heap / Task Stack Usage
show mem
t mem
ps

# 2. SD Card Sequential Write/Read Speed Benchmark (128 MB test)
thruput c:\ 128
thruput d:\ 128
