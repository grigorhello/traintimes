#!/bin/bash
# render.sh <w> <h> <outdir> [N]   three workers, frames interleaved; resumable (SKIP=1)
# A = the loop as it runs (frames 15..299), B = the same start with the last loop's platform still in (frames 0..45)
W=$1; H=$2; OUT=$(mkdir -p "$3" && cd "$3" && pwd); NS=$4
cd "${FILM:-$(cd "$(dirname "$0")/../../preview2/opening3d" && pwd)}"      # the 3D engine; serve it first: python3 -m http.server 8771
mkdir -p $OUT/A $OUT/B
for k in 0 1 2; do
  ( [ -n "$NS" ] && export N=$NS
    SKIP=1 PORT=8771 OPT=H QS="w=$W&h=$H&mix=1" RANGE=$((15+k))-300 STEP=3 node shoot.cjs $OUT/A > $OUT/workerA$k.log 2>&1
    SKIP=1 PORT=8771 OPT=H QS="w=$W&h=$H&mix=1&prechip=1" RANGE=$k-46 STEP=3 node shoot.cjs $OUT/B > $OUT/workerB$k.log 2>&1
    echo done > $OUT/worker$k.done ) &
done
wait
