#!/bin/bash
# usage: encode2.sh <frames dir> <out.mp4>   two passes, so the video lands on its bit rate (Apple asks for 10 to 12 Mbps)
set -euo pipefail
COMMON=(-vf "scale=out_color_matrix=bt709:out_range=tv,format=yuv420p" -c:v libx264 -profile:v high -level:v 4.0 -preset slow
  -b:v 10800k -maxrate 12M -bufsize 20M -x264-params "aq-mode=3:deblock=-1,-1"
  -color_primaries bt709 -color_trc bt709 -colorspace bt709)
LOG="$(mktemp -d)/x264"
ffmpeg -y -v error -framerate 30 -i "$1/f%04d.png" "${COMMON[@]}" -pass 1 -passlogfile "$LOG" -an -f null /dev/null
ffmpeg -y -v error -framerate 30 -i "$1/f%04d.png" -f lavfi -i anullsrc=channel_layout=stereo:sample_rate=48000 -shortest \
  "${COMMON[@]}" -pass 2 -passlogfile "$LOG" -c:a aac -b:a 256k -movflags +faststart "$2"
ffprobe -v error -show_entries stream=codec_name,profile,level,width,height,pix_fmt,r_frame_rate,avg_frame_rate,bit_rate,nb_frames,duration,channels,sample_rate,color_space,color_transfer,color_primaries,color_range,field_order -show_entries format=duration,size,bit_rate -of default=nw=1 "$2"
