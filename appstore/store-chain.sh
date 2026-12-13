#!/bin/bash
U=19E4E542-40FB-4577-A313-E6AE2003F13E
cd /Users/grigorgrigoryan/Documents/Personal/TrainTimes-film
run() { echo "=== $1 $(date +%H:%M:%S)"; appstore/shoot.sh $U "$1" "$2" | grep -E "Test Case.*(passed|failed)|MISSING|SHOT|exit"; }
run StoreShots/testSchedule 5:00
run StoreShots/testDelaysMixed 6:00
run StoreShots/testDelaysDemo 6:00
run FilmCapture/testB_TimelineAndBell 5:00
run FilmCapture/testC_DetailsBoardRide 5:02
run FilmCapture/testL_LockScreen 4:55
run FilmCapture/testM_LockScreenArrival 5:30
run FilmCapture/testD_RideToYourStop 5:33
run FilmCapture/testF1_SaveMorningTrain 7:00
run FilmCapture/testF2_MyTrains 7:00
run FilmCapture/testG_Welcome 5:00
run FilmCapture/testE_FeaturePages 5:42
run FilmCapture/testZ_Cleanup 4:55
echo "=== chain done $(date +%H:%M:%S)"
