"""The App Store preview cut, 886 x 1920 at 30 fps, made only of the six screen recordings of the app.
Film times are seconds; take times are frame numbers of the 60 fps extraction divided by 60.

Pass 4: every touch mark lifts before its screen moves, the card tap and the Settings tap get a calmer beat, and the mixes
between different screens go through a deeper defocus."""
from lib import *
from build import Shot

F = 'frames/'
TAKES = {
    'B': Take(F + 'testB_TimelineAndBell'),
    'C': Take(F + 'testC_DetailsBoardRide'),
    'D': Take(F + 'testD_RideToYourStop'),
    'E': Take(F + 'testE_FeaturePages'),
    'F': Take(F + 'testF2_MyTrains'),
    'G': Take(F + 'testG_Welcome'),
}


def f(n):            # film time of an output frame
    return n / 30.0


def s(n):            # take time of a source frame
    return n / 60.0


CX = SRC_W / 2
MID = SRC_H / 2
CEN = 431.5 * PT     # half way between the island's top and the tab bar's bottom: a push in keeps both whole


def low(zoom):       # the centre that puts the view's lower edge on the screen's at this zoom
    return SRC_H - H / (BASE * zoom) / 2


DURATION = f(888)    # 29.6 s


def creep(t0, z0, t1, z1, t):
    """The zoom of a straight creep at t (the camera's zoom moves in log space)."""
    u = (t - t0) / (t1 - t0)
    return math.exp(math.log(z0) + (math.log(z1) - math.log(z0)) * u)


def tap(move, xy, down=0.10, hold=0.12, up=0.14):
    """A finger mark for a tap that moves the screen at film time `move`: it lands, rests and has let go by then, so the
    mark never sits on a picture that slides away under it."""
    return (move + 0.02 - down - hold - up, xy, dict(down=down, hold=hold, up=up))


def press(answer, xy, down=0.10, hold=0.16, up=0.22):
    """A finger mark for a control that answers in place at film time `answer`: it lets go as the control answers."""
    return (answer + 0.02 - down - hold, xy, dict(down=down, hold=hold, up=up))


Z_B_END = 1.015      # the timeline's creep, reached when its dissolve into the next take ends
Z_C_END = 1.020      # Trip details and the first ride screen
Z_RIDE = 1.063       # the ride, pushed in until the status bar's clock is out of frame
Z_STOP = 1.066
SOFT = 18            # the defocus (output pixels) at the middle of a mix between two different screens

SHOTS = [
    # 1 + 2. The timeline right after launch (the cards settle, Now pulses), then the bell, its capsule, Repeat and the days.
    Shot('B', f(0), [
        (f(0), s(596), 1.0),          # 9.93: every card is in and still rising the last few points, so the film's first
                                      # frame is the whole screen (before 9.8 the timeline is empty); at rest from 10.25
        (f(46), s(1206), 1.0),        # before the feedback button's nudge begins (11.47), on to the same still screen
                                      # after it; the bell answers at film 4.00
        (f(155), s(1623), 1.0),       # the capsule rests; Repeat is tapped (veil 27.32, panel 27.62 to 28.0)
        (f(215), s(2057), 1.0),       # the panel rests; the tick closes it (34.43 to 34.72)
    ], [
        (f(0), (CX, CEN, 1.0), None),
        (f(252), (CX, CEN, Z_B_END), LINEAR),
    ], taps=[
        press(f(120), (358, 430)),            # the bell turns on at 4.00
        tap(f(163), (303.7, 753)),            # Repeat: the veil comes at 5.43
        (f(215) - 0.127, (352, 693), dict(down=0.10, hold=0.09, up=0.12)),   # the tick: pressed at 7.17, the panel closes from 7.33
    ], name='timeline and bell',
        # the tick's press keeps its own length (a sixth of a second) before the panel closes
        pins={215: 2057, 216: 2059, 217: 2061, 218: 2063, 219: 2065}),

    # 3. Two minutes before: the card opens Trip details, Boarding now arrives, "I'm on board".
    Shot('C', f(240), [
        (f(240), s(1137), 1.0),       # 18.95: Schedule "in 2 min" at rest; the card is pressed 19.95, the sheet rises to 20.73
        (f(300), s(1275), 1.0),       # the sheet rests (nothing moves from 20.83 to 22.0); Boarding now arrives 22.03 to 22.37,
                                      # its dot pings once and rests (23.1; held for eight frames by the pins)
        (f(365), s(1563), 1.0),       # the dot at rest again; "I'm on board" is pressed 26.08, the ride takes over 26.5 to 26.77
    ], [
        (f(240), (CX, CEN, creep(f(0), 1.0, f(252), Z_B_END, f(240))), None),      # on the timeline's own creep while they mix
        (f(252), (CX, CEN, Z_B_END), LINEAR),
        (f(425), (CX, CEN, Z_C_END), LINEAR),
    ], taps=[
        tap(f(271), (232, 411)),                                              # the 5:05 PM card: the sheet shows at 9.03
        (f(365) - 0.11, (234, 822), dict(down=0.10, hold=0.13, up=0.18)),     # I'm on board: pressed at 12.17, the ride from 12.63
    ], dissolve=0.50, soft=SOFT, name='details and boarding',
        # the sheet's rise, frame by frame (its header's height in the take: 2493 1778 1226 849 633 515 437 378 346 325
        # 312 303 299 295 293 290): the recording delivered some of these frames a slot late
        pins={271: 1199, 272: 1201, 273: 1203, 274: 1205, 275: 1208, 276: 1210, 277: 1212, 278: 1214, 279: 1216,
              280: 1217, 281: 1219, 282: 1221, 283: 1223, 284: 1225, 285: 1227, 286: 1229,
              # Boarding now's dot rests between two pings: that still frame is held so the jump ahead to the press
              # lands on the same picture
              357: 1387, 358: 1387, 359: 1387, 360: 1387, 361: 1387, 362: 1387, 363: 1387, 364: 1387}),

    # 4a. On the train: your stop is next. It mixes in on the same framing, then the camera settles on the ride.
    Shot('D', f(413), [
        (f(413), s(2649), 1.0),       # 44.15: "Clarkson in 8 min", then "Clarkson is next" at 44.93
    ], [
        (f(413), (CX, CEN, creep(f(252), Z_B_END, f(425), Z_C_END, f(413))), None),
        (f(425), (CX, CEN, Z_C_END), LINEAR),
        (f(467), (CX, low(Z_RIDE), Z_RIDE), GLIDE),
    ], dissolve=0.40, name='is next'),

    # 4b. Arriving, then "This is Clarkson · Now".
    Shot('D', f(467), [
        (f(467), s(6897), 1.0),       # 114.95: "Arriving at Clarkson 1 min", then Now at 115.62
    ], [
        (f(467), (CX, low(Z_RIDE), Z_RIDE), None),
        (f(548), (CX, low(Z_STOP), Z_STOP), LINEAR),
    ], dissolve=0.40, name='your stop'),

    # 5. Settings at rest, its film on the Lock Screen card; the row is tapped and the card's own page slides in.
    Shot('E', f(534), [
        (f(534), s(1317), 1.0),       # 21.95: Settings resting on the Lock Screen card slide, held until the tap (pins)
        (f(577), s(1349), 1.0),       # the page is in; its card arrives by 23.3
    ], [
        (f(534), (CX, CEN, 1.0), None),
        (f(663), (CX, CEN, 1.018), LINEAR),
    ], taps=[
        tap(f(566), (201, 479)),              # Lock Screen card: the page starts in at 18.87
    ], dissolve=0.45, soft=SOFT, name='lock screen card',
        # Settings rests on one frame (the recording tapped the row the moment the film's slide had changed, so the take
        # has no resting second of its own), then the page's slide, frame by frame. The recording caught this move in
        # uneven bursts and dropped its beginning: it goes from rest straight to 42 % of the way (frame 1320), then
        # 64, 83, 93, 98 %. Frames 1318 and 1319 in the frames folder are the missing first steps (6 % and 20 %),
        # put together by synth_push.py from the rest frame and frame 1320.
        pins=dict([(n, 1317) for n in range(534, 566)] +
                  [(566, 1318), (567, 1319),
                   (568, 1320), (569, 1323), (570, 1326), (571, 1330), (572, 1332), (573, 1336), (574, 1338), (575, 1343),
                   (576, 1347)])),

    # 6. The next morning: My trains, then See trains lands on the timeline.
    Shot('F', f(651), [
        (f(651), s(1164), 1.0),       # 19.40: My trains at rest
        (f(720), s(1817), 1.0),       # See trains is pressed 30.43, Schedule lands 30.62, the card swells 31.3 to 31.6
    ], [
        (f(651), (CX, CEN, 1.0), None),
        (f(785), (CX, CEN, 1.018), LINEAR),
    ], taps=[
        (f(726) - 0.20, (315.2, 297), dict(down=0.10, hold=0.10, up=0.11)),   # See trains: pressed at 24.20, Schedule lands at 24.30
    ], dissolve=0.45, soft=SOFT, name='my trains'),

    # 7. The app's own first screen as the end: the mark, the lines, the welcome.
    Shot('G', f(774), [
        (f(774), s(357), 1.0),        # 5.95: the mark, the lines bloom 6.4 to 7.0, the welcome is up at 8.13
    ], [
        # a slow pull back that ends on the whole screen. It starts a touch closer because iOS's home bar shows at the bottom
        # of this take until 6.55 s (film frame 793) and then fades: the frame's lower edge stays above it until it is gone
        (f(774), (CX, CEN, 1.025), None),
        (f(888), (CX, MID, 1.0), LINEAR),
    ], dissolve=0.45, soft=SOFT, name='welcome'),
]

MIDLOW = (0.80, 0.847)

CAPTIONS = [
    dict(lines=['c1a', 'c1b'], t_in=0.50, t_out=3.20, side='bottom'),
    dict(lines=['c2a', 'c2b'], t_in=3.65, t_out=7.70, side='top'),
    dict(lines=['c3a', 'c3b'], t_in=9.70, t_out=12.05, side='bottom', y=MIDLOW, veil=False),
    dict(lines=['c4a', 'c4b'], t_in=13.20, t_out=17.55, side='bottom', y=MIDLOW, veil=False),
    dict(lines=['c5a', 'c5b'], t_in=19.40, t_out=21.45, side='bottom'),
    dict(lines=['c6a', 'c6b'], t_in=22.05, t_out=24.00, side='bottom', y=MIDLOW, veil=False),
]
