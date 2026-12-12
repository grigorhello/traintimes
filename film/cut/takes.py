"""Tools for the recorded takes (the .mov files the Mac pushed to film/takes on the film branch).

  python3 takes.py info                         every take: its video stream, its log's marks and taps
  python3 takes.py proxy <take>                 the whole take as small JPEG frames at 60 fps (proxy/<take>/%06d.jpg)
  python3 takes.py sheet <take> <t0> <t1> [step] [cols]   contact sheet of the proxy, each frame with its time
  python3 takes.py change <take> <t0> <t1> [x y w h]      when the picture changes in a region (points), from the proxy
  python3 takes.py extract <take> <t0> <t1>     full-size frames of a range (frames/<take>/%06d.png, index = time x 60)

Times are seconds in the recording. A proxy or full frame's index is always round(time x 60) from the recording's start.
"""
import glob
import json
import os
import re
import subprocess
import sys

import cv2
import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
TAKES = os.environ.get('TAKES', os.path.join(HERE, '..', 'takes'))
FPS = 60
PROXY_W = 402           # one pixel per point


def path(take):
    hits = [p for p in glob.glob(os.path.join(TAKES, take + '*.mov')) + glob.glob(os.path.join(TAKES, take + '*.mp4'))]
    if not hits:
        raise SystemExit('no recording for ' + take)
    return sorted(hits)[0]


def probe(file):
    out = subprocess.run(['ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries',
                          'stream=codec_name,profile,width,height,pix_fmt,r_frame_rate,avg_frame_rate,nb_frames,duration,'
                          'color_range,color_space,color_transfer,color_primaries:format=duration,size,bit_rate',
                          '-of', 'json', file], capture_output=True, text=True).stdout
    return json.loads(out)


def log_lines(take):
    file = os.path.join(TAKES, take + '.log')
    if not os.path.exists(file):
        return []
    return [l.rstrip('\n') for l in open(file, errors='replace')]


def start_of(take):
    file = os.path.join(TAKES, take + '.start')
    if os.path.exists(file):
        try:
            return float(open(file).read().split()[0])
        except (ValueError, IndexError):
            return None
    return None


def marks(take, offset=0.0):
    """The log's FILM MARK and FILM TAP lines as recording times (seconds after the recording's start + offset)."""
    start = start_of(take)
    out = []
    for line in log_lines(take):
        m = re.search(r'FILM MARK (\S+) ([\d.]+)', line)
        if m and start:
            out.append(('mark', m.group(1), float(m.group(2)) - start + offset, None))
        m = re.search(r'FILM TAP (\S+) before=([\d.]+) after=([\d.]+) x=([\d.-]+) y=([\d.-]+) w=([\d.-]+) h=([\d.-]+)', line)
        if m and start:
            out.append(('tap', m.group(1), float(m.group(2)) - start + offset,
                        dict(after=float(m.group(3)) - start + offset, x=float(m.group(4)), y=float(m.group(5)),
                             w=float(m.group(6)), h=float(m.group(7)))))
    return out


def info():
    files = sorted(glob.glob(os.path.join(TAKES, '*.mov')) + glob.glob(os.path.join(TAKES, '*.mp4')))
    for file in files:
        take = os.path.splitext(os.path.basename(file))[0]
        p = probe(file)
        s = p['streams'][0]
        print('==', take, '%.1f MB' % (int(p['format']['size']) / 1e6), '%.2f s' % float(p['format']['duration']))
        print('  ', s.get('codec_name'), s.get('profile'), '%sx%s' % (s.get('width'), s.get('height')), s.get('pix_fmt'),
              'r', s.get('r_frame_rate'), 'avg', s.get('avg_frame_rate'), 'frames', s.get('nb_frames'))
        print('   colour: range', s.get('color_range'), 'space', s.get('color_space'), 'transfer', s.get('color_transfer'),
              'primaries', s.get('color_primaries'))
        for kind, name, t, more in marks(take):
            if kind == 'mark':
                print('   mark %-26s %7.2f' % (name, t))
            else:
                print('   tap  %-26s %7.2f to %7.2f   centre %.0f,%.0f  %.0fx%.0f' % (name, t, more['after'], more['x'], more['y'],
                                                                                     more['w'], more['h']))
        for line in log_lines(take):
            if 'FILM INFO' in line or 'Test Case' in line or 'error' in line.lower() or '** TEST' in line:
                print('   |', line.strip()[:220])


def proxy(take):
    out = os.path.join(HERE, 'proxy', take)
    os.makedirs(out, exist_ok=True)
    for f in glob.glob(os.path.join(out, '*.jpg')):
        os.remove(f)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', path(take), '-vf',
                    'fps=%d:start_time=0,scale=%d:-2:flags=area' % (FPS, PROXY_W), '-q:v', '3', '-start_number', '0',
                    os.path.join(out, '%06d.jpg')], check=True)
    print(take, len(os.listdir(out)), 'proxy frames')


def proxy_frame(take, index):
    file = os.path.join(HERE, 'proxy', take, '%06d.jpg' % index)
    return cv2.imread(file)


def proxy_count(take):
    return len(glob.glob(os.path.join(HERE, 'proxy', take, '*.jpg')))


def sheet(take, t0, t1, step=0.5, cols=10, out=None, scale=0.6):
    count = proxy_count(take)
    times = []
    t = t0
    while t <= t1 + 1e-6:
        times.append(t)
        t += step
    cells = []
    for t in times:
        i = min(count - 1, max(0, int(round(t * FPS))))
        im = proxy_frame(take, i)
        if im is None:
            continue
        im = cv2.resize(im, None, fx=scale, fy=scale, interpolation=cv2.INTER_AREA)
        cv2.rectangle(im, (0, 0), (im.shape[1] - 1, 15), (255, 255, 255), -1)
        cv2.putText(im, '%.2f' % t, (3, 12), cv2.FONT_HERSHEY_SIMPLEX, 0.42, (0, 0, 220), 1, cv2.LINE_AA)
        cv2.rectangle(im, (0, 0), (im.shape[1] - 1, im.shape[0] - 1), (190, 190, 190), 1)
        cells.append(im)
    if not cells:
        raise SystemExit('no frames in that range')
    h, w = cells[0].shape[:2]
    rows = []
    for r in range(0, len(cells), cols):
        row = cells[r:r + cols]
        while len(row) < cols:
            row.append(np.full((h, w, 3), 255, np.uint8))
        rows.append(np.concatenate(row, axis=1))
    img = np.concatenate(rows, axis=0)
    out = out or os.path.join(HERE, 'work', 'sheet_%s_%05.1f_%05.1f.png' % (take[:5], t0, t1))
    os.makedirs(os.path.dirname(out), exist_ok=True)
    cv2.imwrite(out, img)
    print(out, img.shape[1], 'x', img.shape[0], len(cells), 'frames')
    return out


def change(take, t0, t1, region=None, threshold=2.0, quiet=False):
    """Prints every moment in [t0, t1] where the picture (or a region of it, in points) starts to move after standing still,
    and where it comes to rest. The measure is the mean absolute difference between neighbouring proxy frames."""
    count = proxy_count(take)
    i0, i1 = max(1, int(round(t0 * FPS))), min(count - 1, int(round(t1 * FPS)))
    prev = None
    moving = False
    still_for = 0
    events = []
    for i in range(i0 - 1, i1 + 1):
        im = proxy_frame(take, i)
        if im is None:
            continue
        if region:
            x, y, w, h = [int(round(v)) for v in region]
            im = im[max(0, y):y + h, max(0, x):x + w]
        g = cv2.cvtColor(im, cv2.COLOR_BGR2GRAY).astype(np.float32)
        if prev is not None:
            d = float(np.abs(g - prev).mean())
            big = float((np.abs(g - prev) > 12).mean()) * 100
            if (d > threshold or big > 0.6) and not moving:
                moving = True
                events.append(('moves', i / FPS, d, big))
            if d <= threshold * 0.35 and big <= 0.15:
                still_for += 1
                if moving and still_for >= 6:
                    moving = False
                    events.append(('rests', (i - 5) / FPS, d, big))
            else:
                still_for = 0
        prev = g
    if not quiet:
        for kind, t, d, big in events:
            print('%s %7.3f  (diff %.2f, %.1f %% of pixels)' % (kind, t, d, big))
    return events


def extract(take, t0, t1):
    out = os.path.join(HERE, 'frames', take)
    os.makedirs(out, exist_ok=True)
    n0 = int(round(t0 * FPS))
    n1 = int(round(t1 * FPS))
    t0 = n0 / FPS
    # decode from the start of the range; the fps filter gives one frame per 1/60 s from that moment on
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-ss', '%.6f' % t0, '-i', path(take), '-frames:v', str(n1 - n0 + 1),
                    '-vf', 'fps=%d:start_time=0' % FPS, '-pix_fmt', 'rgb24', '-compression_level', '1',
                    '-start_number', str(n0), os.path.join(out, '%06d.png')], check=True)
    have = len(glob.glob(os.path.join(out, '*.png')))
    print(take, 'frames', n0, 'to', n1, '(%d files in the folder)' % have)


if __name__ == '__main__':
    cmd = sys.argv[1] if len(sys.argv) > 1 else 'info'
    a = sys.argv[2:]
    if cmd == 'info':
        info()
    elif cmd == 'proxy':
        proxy(a[0])
    elif cmd == 'sheet':
        sheet(a[0], float(a[1]), float(a[2]), float(a[3]) if len(a) > 3 else 0.5, int(a[4]) if len(a) > 4 else 10)
    elif cmd == 'change':
        change(a[0], float(a[1]), float(a[2]), [float(v) for v in a[3:7]] if len(a) >= 7 else None)
    elif cmd == 'extract':
        extract(a[0], float(a[1]), float(a[2]))
    else:
        raise SystemExit(__doc__)


def crop_sheet(take, t0, t1, step, region, cols=12, out=None, zoom=2.0):
    """A contact sheet of one region (x, y, w, h in points) of the proxy frames, enlarged."""
    cells = []
    count = proxy_count(take)
    t = t0
    while t <= t1 + 1e-6:
        i = min(count - 1, max(0, int(round(t * FPS))))
        im = proxy_frame(take, i)
        x, y, w, h = [int(round(v)) for v in region]
        im = im[max(0, y):y + h, max(0, x):x + w]
        im = cv2.resize(im, None, fx=zoom, fy=zoom, interpolation=cv2.INTER_CUBIC)
        cv2.rectangle(im, (0, 0), (46, 13), (255, 255, 255), -1)
        cv2.putText(im, '%.3f' % t, (2, 10), cv2.FONT_HERSHEY_SIMPLEX, 0.36, (0, 0, 220), 1, cv2.LINE_AA)
        cv2.rectangle(im, (0, 0), (im.shape[1] - 1, im.shape[0] - 1), (170, 170, 170), 1)
        cells.append(im)
        t += step
    h, w = cells[0].shape[:2]
    rows = []
    for r in range(0, len(cells), cols):
        row = cells[r:r + cols]
        while len(row) < cols:
            row.append(np.full((h, w, 3), 255, np.uint8))
        rows.append(np.concatenate(row, axis=1))
    img = np.concatenate(rows, axis=0)
    out = out or os.path.join(HERE, 'work', 'crop_%s_%05.1f.png' % (take[:5], t0))
    cv2.imwrite(out, img)
    print(out, img.shape[1], 'x', img.shape[0], len(cells), 'frames')
    return out
