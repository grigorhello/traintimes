"""Extracts the full-size frames the film needs, decoding each recording from its start so every frame sits at its true
index (round(time x 60)). takes.py's `extract` seeks first, which fills the beginning of a range that starts inside a
still stretch with copies of the next frame that changed.

python3 extract_true.py <out dir> [take ...]"""
import os, subprocess, sys
import takes

RANGES = {
    'testB_TimelineAndBell': [(570, 720), (1180, 1446), (1614, 1770), (2046, 2160)],
    'testC_DetailsBoardRide': [(1100, 1422), (1542, 1740)],
    'testD_RideToYourStop': [(2634, 2814), (6876, 7116)],
    'testE_FeaturePages': [(1248, 1536)],
    'testF2_MyTrains': [(1050, 1320), (1780, 1980)],
    'testG_Welcome': [(336, 600)],
}

out_root = sys.argv[1]
names = sys.argv[2:] or list(RANGES)
for take in names:
    out = os.path.join(out_root, take)
    os.makedirs(out, exist_ok=True)
    sel = '+'.join('between(n\\,%d\\,%d)' % r for r in RANGES[take])
    end = max(b for a, b in RANGES[take]) / 60.0 + 1.0
    cmd = ['ffmpeg', '-v', 'error', '-y', '-t', '%.3f' % end, '-i', takes.path(take),
           '-vf', "fps=60:start_time=0,select='%s'" % sel, '-fps_mode', 'passthrough', '-frame_pts', '1',
           '-pix_fmt', 'rgb24', '-compression_level', '1', os.path.join(out, '%06d.png')]
    subprocess.run(cmd, check=True)
    print(take, len(os.listdir(out)), 'frames', flush=True)
