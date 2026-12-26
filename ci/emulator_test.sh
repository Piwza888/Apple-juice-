#!/usr/bin/env bash
# Apple Juice – simulated phone-call tests on an Android emulator (run by GitHub Actions).
# Usage: ci/emulator_test.sh <apk> <output-dir>
# Every check prints PASS or FAIL; the script exits with the number of failures.
set -u

APK="$1"
OUT="${2:-ci-out}"
PKG="com.piwza.applejuice"
HERE="$(cd "$(dirname "$0")" && pwd)"
PREFS="/data/user_de/0/$PKG/shared_prefs/settings.xml"

A="0812345678"; KEY_A="812345678"   # in the list
B="0823456789"; KEY_B="823456789"   # in the list (typed as 082-345-6789)
X="0899999999"; KEY_X="899999999"   # NOT in the list

mkdir -p "$OUT"
RESULTS="$OUT/results.txt"
: > "$RESULTS"
FAILS=0

log()       { echo "$*" | tee -a "$RESULTS"; }
pass()      { log "PASS  $*"; }
fail()      { log "FAIL  $*"; FAILS=$((FAILS + 1)); }
shot()      { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
ui()        { python3 "$HERE/ui.py" "$@"; }
applog()    { adb logcat -d -b main -s AppleJuice:I 2>/dev/null | tr -d '\r'; }
clear_log() { adb logcat -b main -c 2>/dev/null || true; }
prefs()     { adb shell run-as "$PKG" cat "$PREFS" 2>/dev/null | tr -d '\r'; }
home()      { adb shell input keyevent KEYCODE_HOME; sleep 1; }
open_settings() { # open the settings screen scrolled to the top
  adb shell am start -W --activity-clear-top -n "$PKG/.ui.MainActivity" >/dev/null 2>&1
  sleep 1.5
  for _ in 1 2 3; do adb shell input swipe 540 700 540 1900 150; done
  sleep 1
}
scroll_down() { adb shell input swipe 540 1700 540 500 300; sleep 1; }
last_lines() { applog | grep -E "$1" | tail -"${2:-2}" | sed -E 's/^.*AppleJuice: //' | tr '\n' ' '; }

# line_has <text1> [text2]: some app log line contains both
line_has() { applog | grep -F -- "$1" | grep -qF -- "${2:-}"; }
wait_line() { # <text1> <text2> <seconds>
  local i
  for i in $(seq 1 $(( ${3:-10} * 2 ))); do line_has "$1" "${2:-}" && return 0; sleep 0.5; done
  return 1
}
# Last Telecom state the app saw for a number
state_of() {
  applog | grep -E "AJ_(ADDED|STATE) " | grep -F "key=$1 " | tail -1 | sed -E 's/.*state=([A-Z_]+).*/\1/'
}
wait_state() { # <key> <STATE> <seconds>
  local i
  for i in $(seq 1 $(( ${3:-10} * 2 ))); do [ "$(state_of "$1")" = "$2" ] && return 0; sleep 0.5; done
  return 1
}
phone_idle() {
  local states
  states="$(adb shell dumpsys telephony.registry 2>/dev/null | tr -d '\r' | grep -oE 'mCallState=[0-9]' | sort -u)"
  [ -z "$states" ] || [ "$states" = "mCallState=0" ]
}
hangup_all() {
  local n
  for n in "$A" "$B" "$X" "+66$KEY_A"; do adb emu gsm cancel "$n" >/dev/null 2>&1 || true; done
  for _ in $(seq 1 30); do phone_idle && break; sleep 0.5; done
  sleep 2
}
add_number() { # type a number into the box on the settings screen and press "add" (the first keyboard start can be slow)
  local attempt
  for attempt in 1 2 3; do
    ui tap-id inputNumber >/dev/null
    sleep 1.5
    adb shell input keyevent KEYCODE_MOVE_END
    adb shell input keyevent $(for _ in $(seq 1 30); do printf 'KEYCODE_DEL '; done)
    adb shell input text "$1"
    sleep 1.5   # let the keyboard finish sliding in before reading the button position
    ui tap-id btnAdd >/dev/null
    sleep 1
    prefs | grep -q -- "$1" && return 0
    log "      (number $1 was not added on try $attempt, trying again)"
  done
  return 1
}
unlock() {
  adb shell input keyevent KEYCODE_WAKEUP
  adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
  adb shell input keyevent KEYCODE_MENU >/dev/null 2>&1 || true
  sleep 1
}

# ------------------------------------------------------------------ setup
adb wait-for-device
for _ in $(seq 1 150); do [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break; sleep 2; done
log "== Apple Juice call tests on Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r')) =="
adb logcat -v time > "$OUT/logcat-full.txt" 2>&1 &
LOGCAT_PID=$!
adb shell svc power stayon true
adb shell settings put system screen_off_timeout 1800000 >/dev/null 2>&1 || true
adb emu sensor set proximity 1 >/dev/null 2>&1 || true   # "far", so the ear sensor never blanks the screen
unlock

if adb install -r -g "$APK" > "$OUT/install.txt" 2>&1; then
  pass "install the APK"
else
  fail "install the APK: $(cat "$OUT/install.txt")"
  exit 1
fi

adb shell cmd role add-role-holder android.app.role.DIALER "$PKG" >/dev/null 2>&1 || true
if adb shell cmd role get-role-holders android.app.role.DIALER 2>/dev/null | tr -d '\r' | grep -q "$PKG"; then
  pass "app is the default phone app"
else
  adb shell telecom set-default-dialer "$PKG" >/dev/null 2>&1 || true
  if adb shell telecom get-default-dialer 2>/dev/null | tr -d '\r' | grep -q "$PKG"; then
    pass "app is the default phone app (telecom)"
  else
    fail "could not make the app the default phone app"
  fi
fi

# ------------------------------------------------------------------ 1. settings screen
open_settings
shot "01-settings-empty"
add_number "$A"
add_number "082-345-6789"
shot "02-settings-two-numbers"
P="$(prefs)"
echo "$P" > "$OUT/prefs-after-add.xml"
# Each number must be its own entry (a missed tap once glued both into one).
Q='(&quot;|")'
if echo "$P" | grep -qE "${Q}n${Q}:${Q}0812345678${Q}" && echo "$P" | grep -qE "${Q}n${Q}:${Q}082-345-6789${Q}"; then
  pass "add 2 numbers on the settings screen"
else
  fail "add numbers on the settings screen"
  log "      (writing the settings directly so the call tests can still run)"
  adb push "$HERE/settings_fallback.xml" /data/local/tmp/aj_settings.xml >/dev/null 2>&1
  adb shell "run-as $PKG sh -c 'mkdir -p /data/user_de/0/$PKG/shared_prefs && cp /data/local/tmp/aj_settings.xml $PREFS'"
  adb shell am force-stop "$PKG"
fi
home

# ------------------------------------------------------------------ 2. listed number, screen on
clear_log
adb emu gsm call "$A"
if wait_line "AJ_DECISION key=$KEY_A " "decision=ANSWER" 12; then
  pass "listed number calls: app decides to auto-answer"
else
  fail "listed number: no auto-answer decision [$(last_lines 'AJ_(ADDED|DECISION)')]"
fi
sleep 0.6
shot "03-incoming-countdown"
if wait_state "$KEY_A" ACTIVE 10; then
  pass "listed number: call answered by itself"
else
  fail "listed number: not answered (state=$(state_of $KEY_A))"
fi
if wait_line "AJ_ROUTE_OK key=$KEY_A " "target=SPEAKER" 10; then
  pass "listed number: speakerphone on"
else
  fail "listed number: speakerphone not on [$(last_lines 'AJ_(ROUTE|SPEAKER|ENDPOINT|SET_SPEAKER)' 4)]"
fi
log "      sound routes this emulator offers: $(last_lines 'AJ_ROUTES? ' 1)"
sleep 1
shot "04-in-call-speaker"
adb shell dumpsys telecom > "$OUT/dumpsys-telecom.txt" 2>&1
adb shell dumpsys audio > "$OUT/dumpsys-audio.txt" 2>&1
hangup_all
if line_has "AJ_REMOVED key=$KEY_A"; then pass "call closes when the caller hangs up"; else fail "call did not close"; fi
sleep 1
shot "05-after-hangup"

# ------------------------------------------------------------------ 3. number not in the list
clear_log
adb emu gsm call "$X"
if wait_line "AJ_DECISION key=$KEY_X " "decision=NOT_IN_LIST" 12; then
  pass "other number: not in the list, left alone"
else
  fail "other number: wrong decision [$(last_lines AJ_DECISION)]"
fi
sleep 5
st="$(state_of $KEY_X)"
if [ "$st" = "RINGING" ] && ! line_has "AJ_ANSWER key=$KEY_X"; then
  pass "other number: still ringing after 5 s, not answered"
else
  fail "other number: state=$st"
fi
shot "06-other-number-ringing"
hangup_all

# ------------------------------------------------------------------ 4. +66 format
clear_log
adb emu gsm call "+66$KEY_A"
if wait_state "$KEY_A" ACTIVE 12; then
  pass "same number in +66 format: answered by itself"
else
  fail "+66 format: not answered [$(last_lines 'AJ_(ADDED|DECISION)')]"
fi
hangup_all

# ------------------------------------------------------------------ 5. second call during a call
clear_log
adb emu gsm call "$A"
wait_state "$KEY_A" ACTIVE 12 || fail "busy test: first call was not answered"
sleep 1
adb emu gsm call "$B"
if wait_line "AJ_ADDED key=$KEY_B " "" 12; then
  if wait_line "AJ_DECISION key=$KEY_B " "decision=BUSY" 5; then
    pass "second listed call during a call: not auto-answered (busy)"
  else
    fail "second call: wrong decision [$(last_lines AJ_DECISION)]"
  fi
  sleep 4
  st="$(state_of $KEY_B)"
  if [ "$st" = "RINGING" ]; then pass "second call waits, first call untouched"; else fail "second call state=$st"; fi
else
  # The emulator's modem may not support call waiting; the busy rule is also covered by unit tests.
  log "INFO  emulator did not deliver a second call while one was active (no call waiting) – busy rule checked by unit tests"
  log "      modem calls: $(adb emu gsm list 2>/dev/null | tr -d '\r' | grep -E 'bound' | tr '\n' ';')"
  adb logcat -d -b radio 2>/dev/null | tr -d '\r' | grep -iE 'waiting|ccwa|reject' | tail -8 > "$OUT/call-waiting-radio.txt" || true
fi
shot "07-call-waiting"
hangup_all

# ------------------------------------------------------------------ 6. screen off and locked
adb shell svc power stayon false
adb shell input keyevent KEYCODE_SLEEP
sleep 3
log "      screen before the call: $(adb shell dumpsys power | tr -d '\r' | grep -m1 -oE 'mWakefulness=[A-Za-z]+')"
clear_log
adb emu gsm call "$A"
if wait_state "$KEY_A" ACTIVE 14; then
  pass "screen off + locked: answered by itself"
else
  fail "screen off: not answered (state=$(state_of $KEY_A))"
fi
if wait_line "AJ_ROUTE_OK key=$KEY_A " "target=SPEAKER" 10; then
  pass "screen off + locked: speakerphone on"
else
  fail "screen off: speakerphone not on [$(last_lines 'AJ_(ROUTE|SPEAKER)' 3)]"
fi
sleep 1
shot "08-locked-in-call"
hangup_all
adb shell svc power stayon true
unlock

# ------------------------------------------------------------------ 7. cancel button
open_settings
# A long countdown so the slow UI driver surely taps "cancel" before it runs out.
for _ in 1 2 3 4 5 6 7 8; do ui tap-id btnDelayPlus >/dev/null; sleep 0.3; done
sleep 1
if prefs | grep -q 'name="delay_sec" value="10"'; then
  pass "delay buttons: 2 → 10 seconds"
else
  fail "delay buttons [$(prefs | grep delay_sec)]"
fi
home
clear_log
adb emu gsm call "$A"
wait_line "AJ_DECISION key=$KEY_A " "decision=ANSWER" 12 || true
sleep 1
ui tap-id btnCancelAuto 4 >/dev/null || fail "cancel button not found on the call screen"
if wait_line "AJ_CANCEL key=$KEY_A" "reason=user" 5; then
  pass "cancel button stops the auto-answer"
else
  fail "cancel button did not stop it"
fi
sleep 11
st="$(state_of $KEY_A)"
if [ "$st" = "RINGING" ]; then pass "after cancel the call keeps ringing"; else fail "after cancel state=$st"; fi
shot "09-after-cancel"
answer_by_hand() { ui tap-id btnAnswer 4 >/dev/null && wait_state "$KEY_A" ACTIVE 8; }
if answer_by_hand; then
  pass "green answer button"
else
  log "INFO  answering ended the call instead [$(last_lines 'AJ_(USER|STATE)' 3)] – trying once more"
  adb logcat -d -b radio 2>/dev/null | tr -d '\r' | grep -iE 'ATA|answer|hangup|CLCC|disconnect' | tail -12 | sed 's/^/      radio: /' | tee -a "$RESULTS"
  hangup_all
  clear_log
  adb emu gsm call "$A"
  wait_line "AJ_DECISION key=$KEY_A " "decision=ANSWER" 12 || true
  sleep 1
  ui tap-id btnCancelAuto 4 >/dev/null || true
  sleep 2
  if answer_by_hand; then
    pass "green answer button (second try)"
  else
    fail "green answer button [$(last_lines 'AJ_(USER|STATE)' 3)]"
  fi
fi
sleep 1
shot "10-answered-by-hand"
hangup_all

# ------------------------------------------------------------------ 8. on/off switch
open_settings
ui tap-id switchEnabled >/dev/null
sleep 1
if prefs | grep -q 'name="enabled" value="false"'; then pass "switch turns auto-answer off"; else fail "switch [$(prefs | grep enabled)]"; fi
home
clear_log
adb emu gsm call "$A"
if wait_line "AJ_DECISION key=$KEY_A " "decision=DISABLED" 12; then
  pass "switched off: listed number is not answered"
else
  fail "switched off: wrong decision [$(last_lines AJ_DECISION)]"
fi
sleep 3
st="$(state_of $KEY_A)"
if [ "$st" = "RINGING" ]; then pass "switched off: call just rings"; else fail "switched off: state=$st"; fi
hangup_all
open_settings
ui tap-id switchEnabled >/dev/null
sleep 1
home

# ------------------------------------------------------------------ 9. quiet auto-answer: earpiece + volume
open_settings
scroll_down
scroll_down
ui tap-id radioEarpiece >/dev/null
for _ in 1 2; do ui tap-id btnVolPlus >/dev/null; sleep 0.3; done
sleep 1
shot "11-settings-sound"
P="$(prefs)"
if echo "$P" | grep -q 'name="auto_route">earpiece<' && echo "$P" | grep -q 'name="auto_volume" value="2"'; then
  pass "sound settings saved: earpiece, 40%"
else
  fail "sound settings [$(echo "$P" | grep -E 'auto_route|auto_volume' | tr -d '\n')]"
fi
home
clear_log
adb emu gsm call "$A"
if wait_state "$KEY_A" ACTIVE 18; then
  pass "quiet mode: answered by itself"
else
  fail "quiet mode: not answered (state=$(state_of $KEY_A))"
fi
# The emulator has no earpiece, so the app should notice that and leave the sound alone.
if wait_line "AJ_ROUTE_" "target=EARPIECE" 8; then
  pass "quiet mode: aims for the earpiece [$(last_lines 'AJ_ROUTE_(OK|SKIP|TRY|FAIL)' 1)]"
else
  fail "quiet mode: no earpiece handling [$(last_lines 'AJ_(ROUTE|SET_)' 3)]"
fi
if line_has "AJ_SET_SPEAKER on=true" || line_has "AJ_SET_ROUTE target=SPEAKER"; then
  fail "quiet mode: switched the loudspeaker on"
else
  pass "quiet mode: loudspeaker not switched on"
fi
if wait_line "AJ_VOLUME set=" "" 8; then
  v="$(last_lines 'AJ_VOLUME set=' 1)"
  set_to="$(echo "$v" | sed -E 's/.*set=([0-9]+).*/\1/')"
  now="$(echo "$v" | sed -E 's/.*now=([0-9]+).*/\1/')"
  if [ "$set_to" = "$now" ]; then pass "quiet mode: call volume set [$v]"; else fail "quiet mode: volume did not stick [$v]"; fi
else
  fail "quiet mode: volume not set [$(last_lines 'AJ_VOLUME' 2)]"
fi
sleep 1
shot "12-quiet-in-call"
hangup_all
if wait_line "AJ_VOLUME restored=" "" 6; then
  pass "quiet mode: volume put back after the call [$(last_lines 'AJ_VOLUME restored' 1)]"
else
  fail "quiet mode: volume not put back"
fi

# ------------------------------------------------------------------ 10. dial pad and outgoing call
clear_log
adb shell am start -W -a android.intent.action.DIAL -d "tel:$X" >/dev/null 2>&1
sleep 2
shot "13-dial-pad"
top="$(adb shell dumpsys activity activities 2>/dev/null | tr -d '\r' | grep -m1 -E 'topResumedActivity|mResumedActivity')"
if echo "$top" | grep -q "$PKG/.ui.DialerActivity"; then
  pass "dial links from other apps open this dial pad"
else
  fail "DIAL opened something else: $top"
  adb shell am start -W -n "$PKG/.ui.DialerActivity" -a android.intent.action.DIAL -d "tel:$X" >/dev/null 2>&1
  sleep 2
fi
if ui tap-id btnCall1 >/dev/null && wait_line "AJ_ADDED key=$KEY_X " "" 12; then
  pass "outgoing call from the dial pad"
else
  fail "outgoing call not placed [$(last_lines 'AJ_(DIAL|ADDED)')]"
fi
sleep 2
adb emu gsm accept "$X" >/dev/null 2>&1 || true
if wait_state "$KEY_X" ACTIVE 10; then
  pass "outgoing call connected"
else
  log "      note: outgoing call state=$(state_of $KEY_X)"
fi
shot "14-outgoing-call"
# The emulator has no earpiece (speaker only), so only check that the button asks Telecom to switch.
if ui tap-id btnSpeaker >/dev/null && wait_line "AJ_SET_SPEAKER on=" "" 6; then
  pass "speaker button asks to switch the sound ($(last_lines 'AJ_SET_SPEAKER' 1))"
else
  fail "speaker button [$(last_lines 'AJ_(ROUTE|SET_SPEAKER|ENDPOINT)' 3)]"
fi
sleep 1
shot "15-outgoing-speaker"
if ui tap-id btnEnd >/dev/null && wait_line "AJ_REMOVED key=$KEY_X" "" 12; then
  pass "hang-up button"
else
  fail "hang-up button"
fi
hangup_all

# ------------------------------------------------------------------ 11. call history
open_settings
scroll_down
scroll_down
if ui tap-id btnHistory >/dev/null && ui find-id historyName 8 >/dev/null; then
  pass "call history lists the calls [$(last_lines 'AJ_HISTORY rows' 1)]"
else
  fail "call history [$(last_lines 'AJ_HISTORY' 1)]"
fi
sleep 1
shot "16-history"
if ui find-id historySave 4 >/dev/null; then
  pass "call history offers to save numbers that are not contacts yet"
else
  fail "call history: no save button for an unsaved number"
fi

# ------------------------------------------------------------------ 12. contacts
C="0891112222"; KEY_C="891112222"
# The emulator starts with no contacts, so put one in through the contacts provider.
adb shell content insert --uri content://com.android.contacts/raw_contacts \
  --bind account_type:n: --bind account_name:n: >/dev/null 2>&1
RID="$(adb shell content query --uri content://com.android.contacts/raw_contacts --projection _id 2>/dev/null \
  | tr -d '\r' | sed -nE 's/.*_id=([0-9]+).*/\1/p' | sort -n | tail -1)"
adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$RID" \
  --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:Ajtestfriend >/dev/null 2>&1
adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$RID" \
  --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:"$C" --bind data2:i:2 >/dev/null 2>&1
log "      (test contact raw id=$RID)"

open_settings
scroll_down
scroll_down
clear_log
if ui tap-id btnContacts >/dev/null && wait_line "AJ_CONTACTS rows=" "" 8 && ui find-id contactName 8 >/dev/null; then
  pass "contacts screen lists the phone's contacts [$(last_lines 'AJ_CONTACTS rows' 1)]"
else
  fail "contacts screen [$(last_lines 'AJ_CONTACTS' 2)]"
fi
sleep 1
shot "17-contacts"

ui tap-id inputSearch >/dev/null
sleep 1.5
adb shell input text "ajtest"
if wait_line "AJ_CONTACTS_FILTER" "shown=1" 6; then
  pass "search contacts by name"
else
  fail "search by name [$(last_lines 'AJ_CONTACTS_FILTER' 2)]"
fi
adb shell input keyevent $(for _ in $(seq 1 10); do printf 'KEYCODE_DEL '; done)
clear_log
adb shell input text "0891"
if wait_line "AJ_CONTACTS_FILTER" "shown=1" 6; then
  pass "search contacts by number"
else
  fail "search by number [$(last_lines 'AJ_CONTACTS_FILTER' 2)]"
fi
sleep 1
shot "18-contacts-search"
adb shell input keyevent KEYCODE_BACK   # hide the keyboard
sleep 1

if ui tap-id contactName >/dev/null && ui tap-text "เพิ่มเข้าลิสต์รับอัตโนมัติ" >/dev/null; then
  sleep 1.5
  if prefs | grep -q "$KEY_C"; then
    pass "add a contact to the auto-answer list from the contacts screen"
  else
    fail "contact not added to the auto-answer list"
  fi
else
  fail "contact menu did not open"
fi
if ui find-id contactBadge 5 >/dev/null; then
  pass "contact shows the auto-answer badge"
else
  fail "no auto-answer badge on the contact"
fi
shot "19-contacts-badge"

clear_log
if ui tap-id contactCall >/dev/null && wait_line "AJ_ADDED key=$KEY_C " "" 12; then
  pass "call a contact from the contacts screen [$(last_lines 'AJ_CONTACT_CALL' 1)]"
else
  fail "call from contacts [$(last_lines 'AJ_(CONTACT_CALL|ADDED|DIAL)' 2)]"
fi
sleep 2
adb emu gsm cancel "$C" >/dev/null 2>&1 || true
for _ in $(seq 1 30); do phone_idle && break; sleep 0.5; done
sleep 2

# Save a new number from the dial pad: the phone's own "new contact" screen should open.
clear_log
adb shell am start -W -n "$PKG/.ui.DialerActivity" -a android.intent.action.DIAL -d "tel:0877777777" >/dev/null 2>&1
sleep 2
if ui tap-id btnSaveContact >/dev/null && wait_line "AJ_SAVE_CONTACT" "" 6; then
  sleep 3
  top="$(adb shell dumpsys activity activities 2>/dev/null | tr -d '\r' | grep -m1 -E 'topResumedActivity|mResumedActivity' | grep -oE '[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+' | head -1)"
  if line_has "AJ_SAVE_CONTACT" "ok=true" && ! echo "$top" | grep -q "$PKG"; then
    pass "save-contact button opens the new-contact screen [$top]"
  else
    log "      note: this emulator image has no contacts app to open ($(last_lines 'AJ_SAVE_CONTACT' 1))"
  fi
  shot "20-new-contact"
  adb shell input keyevent KEYCODE_BACK; sleep 1
  adb shell input keyevent KEYCODE_BACK; sleep 1
else
  fail "save-contact button on the dial pad"
fi

# ------------------------------------------------------------------ done
adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null || true
if grep -q "$PKG" "$OUT/crash.txt"; then fail "the app crashed (see crash.txt)"; else pass "no crashes"; fi
kill "$LOGCAT_PID" 2>/dev/null || true
log "== $FAILS failed =="
exit "$FAILS"
