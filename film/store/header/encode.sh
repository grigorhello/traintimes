#!/bin/bash
# encode.sh <seqdir> <outdir>: the header loop as Apple's creative assets spec asks (21:9, 3840x1646, 30 fps, H.264, no sound),
# plus a light copy for the review page.
set -e
SEQ=$1; OUT=$2; mkdir -p $OUT
VF="scale=3840:1646:flags=lanczos+accurate_rnd+full_chroma_int:out_color_matrix=bt709:out_range=tv,format=yuv420p"
COL="-color_primaries bt709 -color_trc bt709 -colorspace bt709 -color_range tv"
X="-c:v libx264 -profile:v high -level 5.1 -preset slow -b:v 40M -maxrate 60M -bufsize 80M -g 30 -bf 2"
ffmpeg -v error -y -framerate 30 -i $SEQ/f%04d.png -vf "$VF" $X $COL -pass 1 -passlogfile /tmp/hdr2p -an -f mp4 /dev/null
ffmpeg -v error -y -framerate 30 -i $SEQ/f%04d.png -vf "$VF" $X $COL -pass 2 -passlogfile /tmp/hdr2p -an -movflags +faststart $OUT/header-loop.mp4
ffmpeg -v error -y -framerate 30 -i $SEQ/f%04d.png -vf "scale=1920:824:flags=lanczos:out_color_matrix=bt709:out_range=tv,format=yuv420p" -c:v libx264 -preset slow -crf 24 $COL -an -movflags +faststart $OUT/header-light.mp4
ffprobe -v error -show_entries format=duration,size,bit_rate:stream=codec_name,profile,level,width,height,r_frame_rate,nb_frames,pix_fmt,color_space -of compact $OUT/header-loop.mp4
