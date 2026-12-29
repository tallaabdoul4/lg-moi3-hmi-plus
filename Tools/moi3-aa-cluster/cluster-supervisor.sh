#!/bin/sh
# Device-local progress guard. Only the helper and cluster source are controlled;
# Android Auto is never restarted here. Stage under /tmp and configure via env.
set -eu
base=${CLUSTER_BASE_DIR:-/tmp/moi3-aa-cluster}
provider=${CLUSTER_PROVIDER:-android_auto}
helper=$base/cluster-live
socket_path=$base/live.sock
projection_service=androidauto.service
stopping_state=androidauto_stopping
waiting_state=waiting_androidauto
socket_uid=939
socket_label=androidauto::app
case "$provider" in
 android_auto) ;;
 carplay)
  [ "$base" = /tmp/moi3-aa-cluster ] || { echo 'CarPlay must share the Android Auto guard directory and lock';exit 2; }
  helper=$base/cluster-live-carplay
  socket_path=/run/aid-map.sock
  projection_service=carplay.service
  stopping_state=carplay_stopping
  waiting_state=waiting_carplay
  socket_uid=986
  socket_label=_
  [ "${CLUSTER_TILE_ENABLED:-0}" = 0 ] || { echo 'CarPlay tile routing is not enabled';exit 2; }
  ;;
 *) echo 'Invalid cluster projection provider';exit 2;;
esac
uuid=${CLUSTER_RS_UUID:?Set the current rendering-surface UUID}
boot=${CLUSTER_EXPECTED_BOOT:?Set the current boot ID}
route_contract=${CLUSTER_ROUTE_CONTRACT:-1}
case "$route_contract" in 0|1) ;; *) echo 'Invalid cluster route contract setting';exit 2;; esac
encoder_30fps=${CLUSTER_ENCODER_30FPS:-1}
case "$encoder_30fps" in 0|1) ;; *) echo 'Invalid cluster encoder rate setting';exit 2;; esac
[ "$provider" = android_auto ] || route_contract=0
[ "$provider" = android_auto ] || encoder_30fps=0
[ "$encoder_30fps" = 0 ] || [ "$route_contract" = 1 ] || { echo 'Encoder rate requires the verified cluster route';exit 2; }
quality_profile=${CLUSTER_QUALITY_PROFILE:-1}
[ "$provider" = android_auto ] || quality_profile=0
case "$quality_profile" in 0|1) ;; *) exit 2;; esac
[ "$quality_profile" = 0 ] || [ "$encoder_30fps" = 1 ] || { echo 'Quality profile requires encoder control';exit 2; }
encoder_target_fps=30
quality_resolution=720
# Optional HMI navigation tile. Displayable 19 is NOT a rendering-surface UUID.
# Values must come from verified current-boot tile discovery. Read once here.
cluster_enabled=1
tile_enabled=${CLUSTER_TILE_ENABLED:-0}
tile_configured=$tile_enabled
tile_uuid=${CLUSTER_TILE_RS_UUID:-}
tile_native=${CLUSTER_TILE_NATIVE_NAME:-}
case "$tile_enabled" in 0|1) ;; *) echo 'Invalid tile enable setting';exit 2;; esac
if [ "$tile_enabled" = 1 ];then
 case "$tile_uuid" in ''|*[!0-9a-f-]*) echo 'Invalid tile rendering-surface UUID';exit 2;; esac
 [ "${#tile_uuid}" = 36 ] && [ "$tile_uuid" != "$uuid" ] || { echo 'Tile requires its own current surface UUID';exit 2; }
 case "$tile_native" in ''|*[!a-zA-Z0-9_.-]*) echo 'Set verified native tile source name';exit 2;; esac
 [ "${#tile_native}" -le 128 ] || exit 2
fi
# Read validated integers from our helper; never source INI as shell code.
settings=$("$helper" --guard-settings)
read configured_stall restore_on_stop log_level <<EOF
$settings
EOF
case "$configured_stall:$restore_on_stop:$log_level" in
 *[!0-9:]*|::*|*::*) echo "Invalid guard settings";exit 2;;
esac
[ "$restore_on_stop" = 0 ] || [ "$restore_on_stop" = 1 ]
[ "$provider" = android_auto ] || restore_on_stop=1
[ "$log_level" -le 2 ]
stall=${CLUSTER_STALL_SECONDS:-$configured_stall}
poll=${CLUSTER_POLL_SECONDS:-1}
case "$base" in /tmp/moi3-aa-cluster*) ;; *) echo 'Unexpected guard directory';exit 2;; esac
case "$uuid" in ''|*[!0-9a-f-]*) echo 'Invalid rendering-surface UUID';exit 2;; esac
case "$stall" in ''|*[!0-9]*) exit 2;; esac
[ "$stall" -ge 2 ] && [ "$stall" -le 120 ]
[ "$(cat /proc/sys/kernel/random/boot_id)" = "$boot" ]
[ -d "$base" ]
exec 9>"$base/guard.lock"
flock -n 9 || { echo 'Another cluster guard is running';exit 1; }
[ ! -e "$base/live.sock" ] || { echo 'Existing helper socket; stop its owner first';exit 2; }
[ ! -e /run/aid-map.sock ] || { echo 'Existing CarPlay collector; stop its owner first';exit 2; }
if [ "$provider" = carplay ];then
 python "$base/carplay-receiver-control.py" check "$$" || exit 2
fi
if [ "$provider" = android_auto ] && [ -n "${CLUSTER_RECEIVER_SHA256:-}" ]; then
 [ "$(sha256sum /lge/app_rw/lib64/libreceiver-lib.so | cut -d ' ' -f 1)" = "$CLUSTER_RECEIVER_SHA256" ]
fi
exec >>"$base/guard.log" 2>&1
if [ "$quality_profile" = 1 ];then
 quality_main_pid=$(systemctl show androidauto.service -p MainPID) || exit 2
 quality_values=$(python - "$base" "${CLUSTER_QUALITY_DESIRED:-/vw/moi3-hmi-trial/cluster-quality.profile}" "$quality_main_pid" <<'PY'
import os, re, stat, subprocess, sys, tempfile
base, desired, main_pid = sys.argv[1:]
active = os.path.join(base, 'cluster-quality.active')
def read(path):
    try:
        fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    except OSError as exc:
        if exc.errno == 2:
            return None
        raise
    try:
        if not stat.S_ISREG(os.fstat(fd).st_mode):
            raise ValueError('quality profile is not a regular file')
        data = os.read(fd, 17)
        if not re.match(br'^(720|1080) (10|20|30)\n?\Z', data):
            raise ValueError('invalid quality profile')
        # Migrate the experimental 1080p format without discarding its FPS.
        return b'720 ' + data.strip().split(b' ')[1]
    finally:
        os.close(fd)
def publish(path, value, label):
    fd, temporary = tempfile.mkstemp(prefix='.cluster-quality-', dir=os.path.dirname(path))
    try:
        with os.fdopen(fd, 'wb') as out:
            out.write(value + b'\n')
            out.flush()
            os.fsync(out.fileno())
        os.chmod(temporary, 0o644)
        subprocess.check_call(['chsmack', '-a', label, temporary])
        os.rename(temporary, path)
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)
try:
    previous = read(active)
except (OSError, ValueError):
    previous = None
if not re.match(r'^MainPID=[0-9]+\Z', main_pid):
    raise ValueError('cannot determine Android Auto service state')
if main_pid == 'MainPID=0':
    try:
        selected = read(desired) or b'720 30'
    except (OSError, ValueError):
        selected = previous or b'720 30'
else:
    selected = previous or b'720 30'
publish(active, selected, 'androidauto::app')
applied = os.path.join(os.path.dirname(desired), 'cluster-quality.applied')
if os.path.isdir(os.path.dirname(applied)):
    try:
        publish(applied, selected, 'hmi::app')
    except (OSError, IOError, subprocess.CalledProcessError) as exc:
        sys.stderr.write('GUARD_QUALITY_APPLIED_STATUS_FAILED: %s\n' % exc)
sys.stdout.write(selected.decode('ascii'))
PY
 ) || exit 2
 read quality_resolution encoder_target_fps <<EOF
$quality_values
EOF
 echo "GUARD_QUALITY resolution=$quality_resolution fps=$encoder_target_fps"
fi
url="http://[::1]:49600/displaymanagement/renderingSurfaces/$uuid"
tile_url="http://[::1]:49600/displaymanagement/renderingSurfaces/$tile_uuid"
tile_routed=0
tile_owned=0
child=0
child_birth=
bap_pid=
bap_publisher=${CLUSTER_BAP_PUBLISHER:-}
routed=0
cluster_owned=0
route_state=unverified
route_verified_at=0
route_next_check=0
rate_state=off
rate_observed=unknown
rate_owned=0
frames=0
stream_waiting=0
last_session_epoch=0
map_state_dir=${CLUSTER_MAP_STATE_DIR:-/vw/moi3-hmi-trial}
last_map_state=
nav_state=/tmp/moi3-aa-cluster-navigation.state
state=starting
restarts=0
now=0
last_change=0
ticks=0
failures=0
info() { if [ "$log_level" -ge 1 ];then echo "$*";fi; }
publish_navigation() {
 [ "$provider" = android_auto ] || return 0
 [ "$base" = /tmp/moi3-aa-cluster ] || return 0
 if [ "$1" != 1 ] || [ ! -f "$base/navigation.in" ] || [ -L "$base/navigation.in" ] || [ ! -s "$base/navigation.in" ];then
  rm -f "$nav_state" || true
  return 0
 fi
 if [ -f "$nav_state" ] && [ ! -L "$nav_state" ] && cmp -s "$base/navigation.in" "$nav_state";then return 0;fi
 nav_temp=$(mktemp /tmp/moi3-aa-nav.XXXXXX) || return 0
 if dd if="$base/navigation.in" of="$nav_temp" bs=88 count=1 2>/dev/null &&
    [ "$(wc -c <"$nav_temp")" -eq 88 ] && chmod 644 "$nav_temp" &&
    chsmack -a hmi::app "$nav_temp" && mv -f "$nav_temp" "$nav_state";then return 0;fi
 rm -f "$nav_temp" "$nav_state" || true
}
publish_map_state() {
 # cluster-map.state feeds the Android Auto navigation tile in HMI+.
 # CarPlay owns only the cluster destination and must never advertise AA video.
 if [ "$provider" = carplay ];then set -- 0;fi
 if [ "${1:-}" = 0 ];then publish_navigation 0;fi
 [ "${1:-}" = "$last_map_state" ] && return 0
 [ -d "$map_state_dir" ] && [ ! -L "$map_state_dir" ] || return 0
 map_temp="$map_state_dir/.cluster-map-state.$$"
 [ ! -e "$map_temp" ] && [ ! -L "$map_temp" ] || return 0
 if printf 'boot=%s\nactive=%s\n' "$boot" "$1" >"$map_temp" && chmod 644 "$map_temp" &&
    chsmack -a hmi::app "$map_temp" && mv -f "$map_temp" "$map_state_dir/cluster-map.state";then
  last_map_state=$1
 else echo 'MAP_STATE_PUBLISH_FAILED';rm -f "$map_temp";fi
}
clock_now() { read up rest < /proc/uptime; now=${up%%.*}; }
child_alive() {
 [ "$child" != 0 ] && kill -0 "$child" 2>/dev/null && \
  [ "$(awk '{print $22}' "/proc/$child/stat" 2>/dev/null || true)" = "$child_birth" ]
}
status() {
 clock_now
 bap_routed=0
 case "$state" in
  live|live_idle)
   if [ "$routed" = 1 ] && [ "$cluster_enabled" = 1 ] && [ "$stream_waiting" = 0 ];then bap_routed=1;fi;;
 esac
 route_status=
 if [ "$route_contract" = 1 ];then route_status=" route_contract=$route_state route_owned=$cluster_owned";fi
 if [ "$encoder_30fps" = 1 ];then route_status="$route_status encoder_rate=$rate_state encoder_fps=$rate_observed rate_owned=$rate_owned";fi
 if [ "$quality_profile" = 1 ];then route_status="$route_status quality_resolution=$quality_resolution quality_fps=$encoder_target_fps";fi
 printf 'state=%s helper_pid=%s frames=%s restarts=%s uptime=%s last_progress=%s tile_routed=%s cluster_routed=%s%s\n' \
  "$state" "$child" "$frames" "$restarts" "$now" "$last_change" "$tile_routed" "$bap_routed" "$route_status" >"$base/guard.status.tmp"
 mv -f "$base/guard.status.tmp" "$base/guard.status"
}
post_source() {
 current=$(curl -g -fsS -m3 "$url") || return 1
 if ! printf '%s\n' "$current" | python -B -c '
import json
import sys

try:
    response = json.load(sys.stdin)
    surface = response["data"]
    valid = (
        response["status"] == "ok"
        and surface["id"] == sys.argv[1]
        and surface["internalIdentifier"] == "33"
        and surface["display"]["name"] == "navi-kombi-display"
        and (surface["width"], surface["height"]) == (1280, 480)
        and surface["name"] in ("navi-kombi-renderingsurface", "surfaceid://7005")
    )
except (KeyError, TypeError, ValueError):
    valid = False
sys.exit(0 if valid else 1)
' "$uuid";then
  echo "GUARD_CLUSTER_TARGET_REJECTED uuid=$uuid"
  return 1
 fi
 answer=$(curl -g -s -m3 -H 'Content-Type: application/json' -X POST "$url" -d "$1") || return 1
 printf '%s' "$answer" | grep -q '"status":"ok"'
}
post_tile_source() {
 tile_answer=$(curl -g -s -m3 -H 'Content-Type: application/json' -X POST "$tile_url" -d "$1") || return 1
 printf '%s' "$tile_answer" | grep -q '"status":"ok"'
}
tile_attach() {
 [ "$tile_enabled" = 1 ] || return 0
 # Remember attempted writes too: a timed-out POST may have applied remotely.
 tile_owned=1
 if post_tile_source '{"name":"surfaceid://7005"}';then
  tile_routed=1;info "GUARD_TILE_ROUTED uuid=$tile_uuid uptime=$now"
 else
  tile_routed=0;echo "GUARD_TILE_ROUTE_FAILED uuid=$tile_uuid uptime=$now";return 1
 fi
}
carplay_route_matches() {
 python -c 'import json,sys
try:
 d=json.load(sys.stdin)
 surface=d["data"]
 valid=(d["status"]=="ok" and surface["id"]==sys.argv[2] and
        surface["internalIdentifier"]=="33" and surface["display"]["name"]=="navi-kombi-display" and
        (surface["width"],surface["height"])==(1280,480) and surface["name"]==sys.argv[1])
except (KeyError,TypeError,ValueError):
 valid=False
sys.exit(0 if valid else 1)' "$1" "$uuid"
}
cluster_route_live() {
 if [ "$provider" = carplay ];then carplay_route_matches surfaceid://7005
 else grep -q 'surfaceid:.*7005';fi
}
# Strict Android Auto route transaction. Python 2.7 and 3 compatible; the
# journal lives beside guard.lock and survives guard restarts within this boot.
# No mutation is made from an unreadable or mismatched display response.
route_transaction() {
 python - "$1" "$base" "$uuid" "$boot" "$encoder_30fps" "$encoder_target_fps" "$quality_profile" <<'PY'
from __future__ import print_function
import json, os, re, socket, stat, subprocess, sys, tempfile, time

action, base, surface_id, boot, encoder = sys.argv[1:6]
target_rate = int(sys.argv[6]) if len(sys.argv)>6 else 30
quality_enabled = len(sys.argv)>7 and sys.argv[7]=='1'
journal = os.path.join(base, 'cluster-route.owner')
rate_journal = os.path.join(base, 'cluster-rate.owner')
rate_enabled = encoder == '1'
rate_state = 'unknown' if rate_enabled else 'off'
rate_observed = 'unknown'
root = '/displaymanagement'
address = 'http://[::1]:49600'
url = address + root + '/renderingSurfaces/' + surface_id
native = 'navi-kombi-renderingsurface'
projected = 'surfaceid://7005'
guid = re.compile(r'^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\Z')
try:
    string_types = (basestring,)
except NameError:
    string_types = (str,)

class RouteError(Exception):
    pass

def valid_id(value):
    return isinstance(value, string_types) and bool(guid.match(value))

def load_record(path):
    if not os.path.lexists(path):
        return None
    fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    with os.fdopen(fd, 'rb') as handle:
        mode = os.fstat(handle.fileno())
        if not stat.S_ISREG(mode.st_mode) or mode.st_uid != os.geteuid() or mode.st_mode & 0o077 or mode.st_size > 512:
            raise ValueError('journal metadata')
        data = json.loads(handle.read(513).decode('ascii'))
        if not isinstance(data, dict):
            raise ValueError('journal object')
        return data

def receipt():
    try:
        data = load_record(journal)
        if data is None:
            return None
        if not isinstance(data, dict) or set(data) != set(('boot', 'surface', 'display', 'stream', 'phase')):
            raise ValueError('journal format')
        if not all(valid_id(data[key]) for key in ('boot', 'surface', 'display', 'stream')) or data['phase'] not in ('pending', 'active'):
            raise ValueError('journal identity')
        if data['boot'] != boot:
            os.unlink(journal)
            return None
        if data['surface'] != surface_id:
            raise ValueError('journal belongs to a different surface')
        return data
    except (IOError, OSError, TypeError, ValueError):
        raise RouteError('journal_blocked')

def save_record(path, data):
    fd, temporary = tempfile.mkstemp(prefix='.cluster-route.', dir=base)
    try:
        with os.fdopen(fd, 'w') as handle:
            json.dump(data, handle, separators=(',', ':'))
        os.rename(temporary, path)
    finally:
        if os.path.exists(temporary):
            os.unlink(temporary)
    return data

def remember(identity, phase):
    return save_record(journal, dict(boot=boot, surface=surface_id, display=identity[0], stream=identity[1], phase=phase))

def forget(record):
    if record is not None:
        os.unlink(journal)

def matches(record, identity):
    return record is not None and (record['display'], record['stream']) == identity

def read_resource(resource_url, timeout='-m2'):
    fd, headers = tempfile.mkstemp(prefix='.cluster-headers.', dir=base)
    os.close(fd)
    try:
        try:
            raw = subprocess.check_output(['curl', '-g', '-fsS', timeout, '--noproxy', '*', '-D', headers, resource_url])
            data = json.loads(raw.decode('utf-8'))
            if not isinstance(data, dict) or data.get('status') != 'ok' or not isinstance(data.get('data'), dict):
                raise ValueError('response envelope')
            item = data['data']
        except (IOError, OSError, ValueError, subprocess.CalledProcessError):
            raise RouteError('unknown')
        # If present, use only a bounded strong HTTP ETag for a conditional write.
        etag = None
        with open(headers, 'rb') as handle:
            for line in handle:
                if line.lower().startswith(b'etag:'):
                    try:
                        value = line.split(b':', 1)[1].strip().decode('ascii')
                        etag = value if re.match(r'^"[\x21\x23-\x7e]{0,128}"\Z', value) else None
                    except UnicodeError:
                        etag = None
        return item, etag
    finally:
        os.unlink(headers)

def read_route():
    item, etag = read_resource(url)
    display, stream = item.get('display'), item.get('streamParameters')
    if (item.get('id') != surface_id or str(item.get('internalIdentifier')) != '33' or
        (item.get('width'), item.get('height')) != (1280, 480) or
        not isinstance(display, dict) or display.get('name') != 'navi-kombi-display' or
        not isinstance(stream, dict) or stream.get('name') != 'navi-kombi-streamparameters' or
        not valid_id(display.get('id')) or not valid_id(stream.get('id'))):
        raise RouteError('identity_mismatch')
    for resource, path in ((item, root + '/renderingSurfaces/' + surface_id),
                           (display, root + '/displays/' + display['id']),
                           (stream, root + '/streamParameters/' + stream['id'])):
        if 'uri' in resource and resource['uri'] != path:
            raise RouteError('identity_mismatch')
    name = item.get('name')
    if not isinstance(name, string_types) or not name:
        raise RouteError('unknown')
    return ('native' if name == native else 'projected' if name == projected else 'foreign'), (display['id'], stream['id']), etag

def write_resource(resource_url, payload, etag, timeout='-m2', report_status=False):
    command = ['curl', '-g', '-fsS', timeout, '--noproxy', '*', '-H', 'Content-Type: application/json']
    if etag:
        command.extend(['-H', 'If-Match: ' + etag])
    if report_status:
        command.extend(['-w', '\n%{http_code}'])
    command.extend(['-X', 'POST', resource_url, '-d', json.dumps(payload, separators=(',', ':'))])
    # Even a timed-out request or a negative response may have applied.
    # Only the following independent GET decides whether we own the route.
    try:
        response = subprocess.check_output(command)
    except subprocess.CalledProcessError as exc:
        response = exc.output
    except OSError:
        response = b''
    if report_status and response:
        status = response.strip().split(b'\n')[-1]
        if re.match(br'^[1-5][0-9]{2}\Z', status):
            return int(status)
    return None

def write_route(name, etag):
    write_resource(url, {'name': name}, etag)

def stream_url(identity):
    return address + root + '/streamParameters/' + identity[1]

def valid_rate(value):
    return type(value) is int and 1 <= value <= 60

def valid_port(value):
    return type(value) is int and 1 <= value <= 65535

def valid_ip(value):
    if not isinstance(value, string_types) or not value or len(value) > 45:
        return False
    try:
        socket.inet_pton(socket.AF_INET6 if ':' in value else socket.AF_INET, str(value))
        return True
    except (ValueError, TypeError, socket.error):
        return False

def rate_receipt():
    try:
        data = load_record(rate_journal)
        if data is None:
            return None
        keys = ('boot', 'surface', 'display', 'stream', 'ip', 'port', 'native_rate', 'phase')
        if not isinstance(data, dict) or set(data) not in (set(keys),set(keys+('target_rate',))):
            raise ValueError('rate journal format')
        if (not all(valid_id(data[key]) for key in ('boot', 'surface', 'display', 'stream')) or
            not valid_ip(data['ip']) or not valid_port(data['port']) or not valid_rate(data['native_rate']) or
            data.get('target_rate',30) not in (10,20,30) or
            data['native_rate']==data.get('target_rate',30) or data['phase'] not in ('pending', 'active', 'released')):
            raise ValueError('rate journal identity')
        if data['boot'] != boot:
            os.unlink(rate_journal)
            return None
        if data['surface'] != surface_id:
            raise ValueError('rate journal belongs to a different surface')
        return data
    except (IOError, OSError, TypeError, ValueError):
        raise RouteError('journal_blocked')

def rate_forget(record):
    if record is not None:
        os.unlink(rate_journal)

def rate_read(identity):
    global rate_observed
    stream, etag = read_resource(stream_url(identity), '-m1')
    if (stream.get('id') != identity[1] or stream.get('name') != 'navi-kombi-streamparameters' or
        ('uri' in stream and stream['uri'] != root + '/streamParameters/' + identity[1]) or
        not valid_ip(stream.get('ip')) or not valid_port(stream.get('port')) or not valid_rate(stream.get('framerate'))):
        raise RouteError('identity_mismatch')
    rate_observed = str(stream['framerate'])
    return stream, etag

def rate_endpoint_matches(record, stream):
    return (record['ip'], record['port']) == (stream['ip'], stream['port'])

def rate_preflight(identity, observed, expected_source):
    # The stream ETag protects the resource itself when supported; the surface
    # must also still identify the same source immediately before mutation.
    kind, latest, unused = read_route()
    if kind != expected_source or latest != identity:
        raise RouteError('route_changed')
    current, etag = rate_read(identity)
    if (current['ip'], current['port']) != (observed['ip'], observed['port']):
        raise RouteError('identity_mismatch')
    if current['framerate'] != observed['framerate']:
        raise RouteError('rate_changed')
    return etag

def rate_ensure(identity, record):
    if not matches(record, identity):
        return 'unowned_projection'
    previous = rate_receipt()
    if previous is not None and not matches(previous, identity):
        rate_forget(previous)
        previous = None
    if previous is not None and previous['phase'] == 'released':
        return 'foreign'
    if previous is not None and previous.get('target_rate',30)!=target_rate:
        outcome = rate_release('projected', identity, record)
        if outcome not in ('restored','released','unowned'):
            return outcome
        previous = None
    stream, etag = rate_read(identity)
    if previous is not None and not rate_endpoint_matches(previous, stream):
        previous['phase'] = 'released'
        save_record(rate_journal, previous)
        return 'identity_mismatch'
    current = stream['framerate']
    if current == target_rate:
        if previous is None:
            return 'already%d' % target_rate
        if previous['phase'] != 'active':
            previous['phase'] = 'active'
            save_record(rate_journal, previous)
        return 'active%d' % target_rate
    if previous is not None and current not in (1, 10, previous['native_rate']):
        # A non-factory rate written by another owner is an explicit release.
        previous['phase'] = 'released'
        save_record(rate_journal, previous)
        return 'foreign'
    if previous is not None and previous['phase'] == 'active':
        # A verified rate other than thirty ends the previous override. Only
        # record ownership again after the new preflight is successful.
        rate_forget(previous)
    etag = rate_preflight(identity, stream, 'projected')
    # Capture the rate we are actually replacing. If native navigation has
    # reasserted its visible/hidden cadence, retain that latest factory value.
    pending = dict(boot=boot, surface=surface_id, display=identity[0], stream=identity[1],
                   ip=stream['ip'], port=stream['port'], native_rate=current, phase='pending')
    if quality_enabled:
        pending['target_rate'] = target_rate
    save_record(rate_journal, pending)
    status = write_resource(stream_url(identity), {'framerate': target_rate}, etag, '-m1', True)
    if status == 412:
        # The conditional write was refused. A thirty observed afterward may
        # belong to the concurrent writer, and must not be restored by us.
        pending['phase'] = 'released'
        save_record(rate_journal, pending)
        following = rate_read(identity)[0]
        if rate_endpoint_matches(pending, following) and following['framerate'] in (1, 10, current):
            rate_forget(pending)
            return 'pending'
        return 'foreign'
    following = rate_read(identity)[0]
    if not rate_endpoint_matches(pending, following):
        pending['phase'] = 'released'
        save_record(rate_journal, pending)
        return 'identity_mismatch'
    if following['framerate'] != target_rate:
        return 'pending'
    pending['phase'] = 'active'
    save_record(rate_journal, pending)
    return 'active%d' % target_rate

def rate_release(kind, identity, route_record):
    previous = rate_receipt()
    if previous is None:
        return 'unowned'
    owned_target = previous.get('target_rate',30)
    if not matches(previous, identity) or kind == 'foreign' or previous['phase'] == 'released':
        rate_forget(previous)
        return 'released'
    if kind == 'projected' and not matches(route_record, identity):
        return 'unowned_projection'
    stream, etag = rate_read(identity)
    if not rate_endpoint_matches(previous, stream):
        rate_forget(previous)
        return 'identity_mismatch'
    if stream['framerate'] != owned_target and previous['phase'] == 'pending':
        # A rate POST whose response was lost may still be taking effect.
        time.sleep(1)
        stream, etag = rate_read(identity)
        if not rate_endpoint_matches(previous, stream):
            rate_forget(previous)
            return 'identity_mismatch'
    if stream['framerate'] != owned_target:
        rate_forget(previous)
        return 'released'
    etag = rate_preflight(identity, stream, kind)
    write_resource(stream_url(identity), {'framerate': previous['native_rate']}, etag, '-m1', True)
    following = rate_read(identity)[0]
    if not rate_endpoint_matches(previous, following):
        rate_forget(previous)
        return 'identity_mismatch'
    if following['framerate'] == owned_target:
        return 'restore_pending'
    rate_forget(previous)
    return 'restored' if following['framerate'] == previous['native_rate'] else 'released'

def reconcile_rate(operation, kind, identity, record):
    global rate_state, rate_observed
    if not rate_enabled:
        return
    try:
        if operation == 'prepare':
            previous = rate_receipt()
            if previous is not None and (not matches(previous, identity) or previous['phase'] == 'released'):
                rate_forget(previous)
        elif operation == 'ensure':
            rate_state = rate_ensure(identity, record)
        else:
            rate_state = rate_release(kind, identity, record)
    except RouteError as exc:
        rate_state = str(exc)
        if rate_state == 'unknown':
            rate_observed = 'unknown'
    except (IOError, OSError, ValueError):
        rate_state = 'journal_blocked'

def transaction():
    record = receipt()
    rate_pending = rate_enabled and os.path.lexists(rate_journal)
    if action in ('restore', 'release_rate') and record is None and not rate_pending:
        return 'unowned', 0
    kind, identity, etag = read_route()

    if action == 'release_rate':
        reconcile_rate('release', kind, identity, record)
        return kind, int(record is not None)

    if action == 'restore':
        if kind == 'native' and matches(record, identity) and record['phase'] == 'pending':
            # A POST whose reply was lost may still be taking effect. Keep
            # the pending record until native is observed again.
            time.sleep(1)
            kind, identity, etag = read_route()
        reconcile_rate('release', kind, identity, record)
        if record is None:
            return 'unowned', 0
        if rate_pending and kind == 'projected':
            # Rate restoration is independent; refresh the surface contract
            # before a subsequent source write in case ownership changed.
            kind, identity, etag = read_route()
        if kind != 'projected':
            forget(record)
            return kind, 0
        if not matches(record, identity):
            return 'identity_mismatch', 1
        write_route(native, etag)
        try:
            kind, identity, etag = read_route()
        except RouteError as exc:
            if str(exc) == 'unknown':
                return 'restore_pending', 1
            raise
        if kind != 'projected':
            forget(record)
            return kind, 0
        return 'restore_pending' if matches(record, identity) else 'identity_mismatch', 1

    if kind == 'foreign':
        reconcile_rate('release', kind, identity, record)
        forget(record)
        return 'foreign', 0
    if kind == 'projected':
        if not matches(record, identity):
            reconcile_rate('release', kind, identity, record)
            return 'unowned_projection', int(record is not None)
    else:
        reconcile_rate('prepare', kind, identity, record)
        # Record ownership before the potential write, even on failure. A
        # verified native route also permits a fresh display/stream identity.
        if record is not None and record['phase'] == 'active':
            print('GUARD_ROUTE_NATIVE_RECLAIM', file=sys.stderr)
        record = remember(identity, 'pending')
        write_route(projected, etag)
        try:
            kind, identity, etag = read_route()
        except RouteError as exc:
            if str(exc) == 'unknown':
                return 'attach_pending', 1
            raise
        if kind == 'foreign':
            reconcile_rate('release', kind, identity, record)
            forget(record)
            return 'foreign', 0
        if not matches(record, identity):
            return 'identity_mismatch', 1
        if kind == 'native':
            reconcile_rate('release', kind, identity, record)
            return 'attach_pending', 1
    if record['phase'] != 'active':
        record = remember(identity, 'active')
    reconcile_rate('ensure', kind, identity, record)
    if rate_enabled and rate_state == 'route_changed':
        return 'route_changed', 1
    return 'attached', 1

try:
    result, owned = transaction()
except RouteError as exc:
    result, owned = str(exc), int(os.path.lexists(journal))
except (IOError, OSError, ValueError):
    result, owned = 'journal_blocked', int(os.path.lexists(journal))
print('%s %d %s %s %d' % (result, owned, rate_state, rate_observed,
                         int(rate_enabled and os.path.lexists(rate_journal))))
PY
}
route_clock() { read route_up route_rest < /proc/uptime; route_now=${route_up%%.*}; }
checked_cluster_attach() {
 previous_route=$route_state
 previous_rate=$rate_state
 route_result=$(route_transaction attach) || route_result="unknown $cluster_owned unknown unknown $rate_owned"
 read route_state cluster_owned rate_state rate_observed rate_owned <<EOF
$route_result
EOF
 if [ "$encoder_30fps" = 1 ] && [ "$previous_rate" != "$rate_state" ];then echo "GUARD_ENCODER_RATE state=$rate_state fps=$rate_observed uptime=$now";fi
 route_clock;route_next_check=$((route_now+1))
 if [ "$route_state" = attached ];then
  route_verified_at=$route_now
  if [ "$encoder_30fps" = 0 ] || [ "$rate_state" = "active$encoder_target_fps" ] || [ "$rate_state" = "already$encoder_target_fps" ] || [ "$rate_state" = foreign ];then
   route_next_check=$((route_now+5))
  fi
  if [ "$routed" = 0 ] || [ "$previous_route" != attached ];then info "GUARD_ROUTED helper_pid=$child frames=$frames uptime=$now";fi
  routed=1;return 0
 fi
 if [ "$previous_route" != "$route_state" ];then echo "GUARD_ROUTE_CONTRACT state=$route_state uptime=$now";fi
 # A failed GET conveys no ownership change. The previous confirmed route
 # remains usable briefly, but an explicit mismatch is never considered live.
 if [ "$route_state" = unknown ] && [ "$routed" = 1 ] && [ "$cluster_owned" = 1 ] && [ $((route_now-route_verified_at)) -lt 12 ];then return 0;fi
 routed=0;return 1
}
cluster_attach() {
 [ "$cluster_enabled" = 1 ] || return 0
 if [ "$route_contract" = 1 ];then checked_cluster_attach;return $?;fi
 cluster_owned=1
 if post_source '{"name":"surfaceid://7005"}' &&
    { [ "$provider" != carplay ] || curl -g -fsS -m3 "$url" | cluster_route_live; };then
  routed=1;info "GUARD_ROUTED helper_pid=$child frames=$frames uptime=$now"
 else
  if [ "$provider" = carplay ];then routed=0;fi
  echo "GUARD_ROUTE_FAILED uptime=$now";return 1
 fi
}
restore_tile() {
 [ "$tile_owned" = 1 ] || return 0
 if post_tile_source "{\"name\":\"$tile_native\"}";then
  info "GUARD_TILE_RESTORED uuid=$tile_uuid uptime=$now";tile_routed=0;tile_owned=0
 else echo "GUARD_TILE_RESTORE_FAILED uuid=$tile_uuid uptime=$now";return 1;fi
}
restore_cluster() {
 if [ "$route_contract" = 1 ];then
  previous_rate=$rate_state
  route_result=$(route_transaction restore) || route_result="unknown $cluster_owned unknown unknown $rate_owned"
  read route_state cluster_owned rate_state rate_observed rate_owned <<EOF
$route_result
EOF
  if [ "$encoder_30fps" = 1 ] && [ "$previous_rate" != "$rate_state" ];then echo "GUARD_ENCODER_RATE state=$rate_state fps=$rate_observed uptime=$now";fi
  route_clock;route_next_check=$((route_now+1));routed=0;route_verified_at=0
  if [ "$cluster_owned" = 0 ];then
   case "$route_state" in
    native) info "GUARD_RESTORED route=native uptime=$now";;
    foreign) info "GUARD_ROUTE_RELEASED foreign uptime=$now";;
   esac
   [ "$rate_owned" = 0 ] && return 0
   echo "GUARD_RATE_RESTORE_FAILED rate=$rate_state uptime=$now";return 1
  fi
  echo "GUARD_RESTORE_FAILED route=$route_state uptime=$now";return 1
 fi
 [ "$cluster_owned" = 1 ] || return 0
 if post_source '{"name":"navi-kombi-renderingsurface"}' &&
    { [ "$provider" != carplay ] || curl -g -fsS -m3 "$url" | carplay_route_matches navi-kombi-renderingsurface; };then
  info "GUARD_RESTORED uptime=$now";routed=0;cluster_owned=0
 else echo "GUARD_RESTORE_FAILED uptime=$now";return 1;fi
}
restore_encoder_only() {
 [ "$encoder_30fps" = 1 ] || return 0
 rate_result=$(route_transaction release_rate) || rate_result="unknown $cluster_owned unknown unknown $rate_owned"
 read unused_route unused_owned rate_state rate_observed rate_owned <<EOF
$rate_result
EOF
 echo "GUARD_ENCODER_RATE state=$rate_state fps=$rate_observed uptime=$now"
 [ "$rate_owned" = 0 ]
}
restore() {
 restore_failed=0
 # Restore each owned destination before destroying the shared producer.
 restore_tile || restore_failed=1
 restore_cluster || restore_failed=1
 [ "$restore_failed" = 0 ]
}
refresh_sources() {
 [ "$provider" = android_auto ] || return 0
 sources=$("$base/cluster-live" --map-sources) || return 0
 case "$sources" in '0 0'|'0 1'|'1 0'|'1 1') ;; *) echo 'MAP_SOURCES_REJECTED';return 0;; esac
 read next_cluster next_tile <<EOF
$sources
EOF
 cluster_enabled=$next_cluster
 tile_enabled=0
 if [ "$next_tile" = 1 ];then
  if [ "$tile_configured" = 1 ];then tile_enabled=1
  else echo 'MAP_TILE_UNAVAILABLE verified current-boot tile binding required';fi
 fi
 # Explicit selection of Native always restores, regardless of stop policy.
 if [ "$cluster_enabled" = 0 ];then restore_cluster || true
 elif [ "$frames" != 0 ] && [ "$stream_waiting" = 0 ] && { [ "$routed" = 0 ] || [ "${1:-0}" = 1 ]; };then cluster_attach || true;fi
 if [ "$tile_enabled" = 0 ];then restore_tile || true
 elif [ "$frames" != 0 ] && [ "$stream_waiting" = 0 ] && { [ "$tile_routed" = 0 ] || [ "${1:-0}" = 1 ]; };then tile_attach || true;fi
 echo "MAP_SOURCES_APPLIED cluster=$cluster_enabled tile=$tile_enabled requested_tile=$next_tile"
}
stop_child() {
 if [ "$child" != 0 ]; then
  if [ "$provider" = carplay ];then
   python "$base/carplay-receiver-control.py" disable "$$" || { echo 'CARPLAY_RECEIVER_DISABLE_FAILED collector retained';return 1; }
  fi
  if child_alive; then kill -TERM "$child" 2>/dev/null || true;fi
  remaining=10
  # Match the retained process start time before signalling a potentially reused PID.
  while child_alive && [ "$remaining" -gt 0 ]; do
   sleep 1;remaining=$((remaining-1))
  done
  if child_alive; then kill -KILL "$child" 2>/dev/null || true; fi
  wait "$child" 2>/dev/null || true
  child=0
  child_birth=
  if [ "$provider" = android_auto ] && [ -S "$base/live.sock" ]; then rm -f "$base/live.sock"; fi
 fi
}
# Settings refreshes are signalled by our helper's inotify event path, never polled.
refresh_live_guard() {
 [ "$provider" = android_auto ] || return 0
 live_settings=$("$helper" --guard-settings-live) || { echo 'GUARD_LIVE_SETTINGS_REJECTED';return 0; }
 read live_stall live_restore live_log <<EOF
$live_settings
EOF
 case "$live_stall:$live_restore:$live_log" in *[!0-9:]*|::*|*::*) return 0;; esac
 [ "$live_stall" -ge 2 ] && [ "$live_stall" -le 120 ] || return 0
 [ "$live_restore" = 0 ] || [ "$live_restore" = 1 ] || return 0
 [ "$live_log" -le 2 ] || return 0
 stall=${CLUSTER_STALL_SECONDS:-$live_stall};restore_on_stop=$live_restore;log_level=$live_log
 echo "GUARD_LIVE_SETTINGS_APPLIED stall_seconds=$stall restore=$restore_on_stop log=$log_level"
}
control_pending=0
trap 'control_pending=1' USR2
publish_map_state 0
if [ "$provider" = android_auto ] && [ "$base" = /tmp/moi3-aa-cluster ];then
 nav_input=$(mktemp "$base/.navigation.XXXXXX") || nav_input=
 if [ -n "$nav_input" ];then
  if chown 939:44 "$nav_input" && chmod 660 "$nav_input" && chsmack -a androidauto::app "$nav_input" &&
     mv -f "$nav_input" "$base/navigation.in";then :;else rm -f "$nav_input" || true;fi
 fi
fi
if [ "$route_contract" = 1 ];then restore_cluster || true;fi
refresh_sources
CLUSTER_LIVE_SETTINGS=1
[ "$provider" = android_auto ] || CLUSTER_LIVE_SETTINGS=0
export CLUSTER_LIVE_SETTINGS
clean_stop=0
cleanup() {
 publish_map_state 0
 state=stopping;status
 if [ -n "$bap_pid" ];then kill -TERM "$bap_pid" 2>/dev/null || true;fi
 if [ "$clean_stop" = 0 ] || [ "$restore_on_stop" = 1 ];then
  restore || restore || true
 else
  # The navigation tile always falls back when its AA producer is removed.
  restore_tile || restore_tile || true
  restore_encoder_only || restore_encoder_only || true
  echo "GUARD_NATIVE_RESTORE_DISABLED cluster only on requested stop"
 fi
 stop_child
 if [ -n "$bap_pid" ];then wait "$bap_pid" 2>/dev/null || true;fi
 state=stopped;status
 info "GUARD_STOPPED uptime=$now"
}
trap cleanup EXIT
trap 'clean_stop=1;exit 0' INT TERM HUP
chmod 755 "$helper"
chsmack -a common::bin "$helper"
# Only the original verified receiver predates the connection snapshot IPC.
CLUSTER_REQUIRE_CONFIG=1
if [ "${CLUSTER_RECEIVER_SHA256:-}" = 9f9ffc292cd6c5fa097ceb544360ceef45da0a057cfeeada2811b277af705d16 ];then
 CLUSTER_REQUIRE_CONFIG=0
fi
export CLUSTER_REQUIRE_CONFIG
export XDG_RUNTIME_DIR=/run/platform/weston WAYLAND_DISPLAY=wayland-0
# Boot-only opt-in: prepare the helper while AA is in ExecStartPre. After AA
# becomes active, retain the ordinary restore/stop behavior on any later stop.
bootstrap=${CLUSTER_BOOTSTRAP_AA_SECONDS:-0}
[ "$provider" = android_auto ] || bootstrap=0
case "$bootstrap" in ''|*[!0-9]*) exit 2;; esac
[ "$bootstrap" -le 120 ]
clock_now;bootstrap_deadline=$((now+bootstrap));aa_seen=0
if [ "$provider" = android_auto ] && [ "$base" = /tmp/moi3-aa-cluster ] && [ -f "$bap_publisher" ] && [ ! -L "$bap_publisher" ];then
 status
 python -Bu "$bap_publisher" "$base" "$$" 9>&- &
 bap_pid=$!
fi
info "GUARD_STARTED boot=$boot stall_seconds=$stall provider=$provider surface=7005"
while :; do
 if systemctl is-active --quiet "$projection_service";then
  aa_seen=1
 else
  clock_now
  if [ "$aa_seen" = 0 ] && [ "$bootstrap" -gt 0 ] && [ "$now" -lt "$bootstrap_deadline" ];then
   : # Bounded pre-AA helper preparation; never restart AA here.
  else
   if [ "$bootstrap" -gt 0 ] && [ "$aa_seen" = 0 ];then echo 'GUARD_BOOTSTRAP_TIMEOUT';exit 1;fi
   state=$stopping_state;status
   publish_map_state 0;restore || true;stop_child;state=$waiting_state;status;sleep 2;continue
  fi
 fi
 if [ "$child" = 0 ]; then
  if [ -f "$base/cluster-live.log" ]; then cp "$base/cluster-live.log" "$base/cluster-live.previous.log"; fi
  : >"$base/cluster-live.log"
  "$helper" --live-guarded "$base/live-frame.nv12" 250 --surface \
   9>&- >>"$base/cluster-live.log" 2>&1 &
  child=$!
  child_birth=$(awk '{print $22}' "/proc/$child/stat" 2>/dev/null || true)
  frames=0;last_idle_ms=0;stream_waiting=0;last_session_epoch=0
  state=starting;clock_now;last_change=$now;status
  ready=0;attempt=0
  while [ "$attempt" -lt 10 ]; do
   if [ -S "$socket_path" ]; then ready=1;break;fi
   child_alive || break
   attempt=$((attempt+1));sleep 1
  done
  if [ "$ready" = 1 ]; then
   chown "$socket_uid:44" "$socket_path"
   chsmack -a "$socket_label" "$socket_path"
   if [ "$provider" = carplay ];then
    python "$base/carplay-receiver-control.py" enable "$$" || { echo 'CARPLAY_RECEIVER_ENABLE_FAILED';exit 1; }
   fi
   state=waiting_stream;status
   info "GUARD_WAITING_STREAM helper_pid=$child restarts=$restarts"
  else
   echo 'GUARD_HELPER_START_FAILED';stop_child;restarts=$((restarts+1));sleep 3;continue
  fi
 fi
 clock_now
 if grep -q SURFACE_CLOSING "$base/cluster-live.log" || ! child_alive; then
  echo "GUARD_HELPER_CLOSING helper_pid=$child frames=$frames"
  state=helper_closing;status
  publish_map_state 0;restore || true;stop_child;restarts=$((restarts+1));sleep 1;continue
 fi
 # Read resets and progress together so a missed signal or an older frame
 # from before a reset cannot leave the old session routed.
 progress=$(awk '
  /^LIVE_SESSION_RESET epoch=[0-9]+ / {
   epoch=substr($2,7); latest=idle_frames=idle_submitted=idle_ms=0
  }
  /^PRESENTED frames=[0-9]+ / {latest=substr($2,8)}
  /^LIVE_IDLE frames=[0-9]+ submitted=[0-9]+ (boottime_ms|monotonic_ms)=[0-9]+$/ {
   idle_frames=substr($2,8); idle_submitted=substr($3,11)
   sub(/^[^=]+=/, "", $4); idle_ms=$4
  }
  END {printf "%.0f %.0f %.0f %.0f %.0f\n", epoch, latest, idle_frames, idle_submitted, idle_ms}
 ' "$base/cluster-live.log")
 read epoch latest idle_frames idle_submitted idle_ms <<EOF
$progress
EOF
 if [ "$epoch" -gt "$last_session_epoch" ];then
  last_session_epoch=$epoch;stream_waiting=1;publish_map_state 0;restore || true
  routed=0;tile_routed=0;state=waiting_stream
  echo "GUARD_SESSION_RESET epoch=$epoch"
 fi
 if [ "$control_pending" = 1 ];then
  control_pending=0;refresh_live_guard;refresh_sources 1
 fi
 if [ "$latest" -gt "$frames" ]; then
  first_presented=$stream_waiting;[ "$frames" != 0 ] || first_presented=1
  frames=$latest;last_change=$now;failures=0;stream_waiting=0
  publish_map_state 1
  if [ "$first_presented" = 1 ];then cluster_attach || true;tile_attach || true;fi
  if [ "$cluster_enabled" = 0 ];then state=native_cluster;elif [ "$routed" = 1 ];then state=live;else state=routing_failed;fi
  status
 fi
 # A static phone view may send no new frames. Accept only a fresh helper
 # main-loop heartbeat with all submitted frames presented; never an old log
 # line or a timer that runs while presentation is blocked.
 if [ "$stream_waiting" = 0 ] && [ "$frames" -gt 0 ] && [ "$idle_ms" -gt 0 ];then
  idle_seconds=$((idle_ms/1000))
  if [ "$idle_frames" -gt 0 ] && [ "$idle_frames" = "$idle_submitted" ] &&
     [ "$idle_frames" -ge "$frames" ] && [ "$idle_ms" -gt "$last_idle_ms" ] &&
     [ "$idle_seconds" -le "$now" ] && [ $((now-idle_seconds)) -lt "$stall" ];then
   last_idle_ms=$idle_ms;last_change=$idle_seconds;frames=$idle_frames
   if [ "$routed" = 1 ];then state=live_idle;status;fi
  fi
 fi
 if [ "$stream_waiting" = 0 ] && [ "$frames" != 0 ] && [ $((now-last_change)) -ge "$stall" ]; then
  echo "GUARD_STALLED helper_pid=$child frames=$frames idle_seconds=$((now-last_change))"
  state=stalled;status
  publish_map_state 0;restore || true;stop_child;restarts=$((restarts+1));failures=$((failures+1))
  if [ "$failures" -ge 3 ]; then sleep 30;else sleep 2;fi
  continue
 fi
 # A live producer whose route was changed can be reattached without touching
 # AA. Check the element itself, not the display UUID or collection entry.
 ticks=$((ticks+1))
 if [ "$log_level" = 2 ] && [ $((ticks%15)) = 0 ];then
  echo "GUARD_DEBUG state=$state frames=$frames idle_seconds=$((now-last_change))"
 fi
 if [ "$route_contract" = 1 ];then
  route_clock
  if { [ "$cluster_owned" = 1 ] || [ "$rate_owned" = 1 ]; } && [ "$route_now" -ge "$route_next_check" ] &&
     { [ "$cluster_enabled" = 0 ] || [ "$stream_waiting" = 1 ]; };then restore_cluster || true;fi
  if [ "$cluster_enabled" = 1 ] && [ "$stream_waiting" = 0 ] && [ "$frames" != 0 ] && [ "$route_now" -ge "$route_next_check" ];then
   if cluster_attach;then
    [ "$state" = live_idle ] || state=live
   else state=routing_failed;fi
  fi
 elif [ "$cluster_enabled" = 0 ] && [ "$cluster_owned" = 1 ];then restore_cluster || true;fi
 if [ "$tile_enabled" = 0 ] && [ "$tile_owned" = 1 ];then restore_tile || true;fi
 if [ "$stream_waiting" = 1 ] && [ $((ticks%15)) = 0 ];then
  if [ "$route_contract" = 1 ];then restore_tile || true;else restore || true;fi
 fi
 if [ "$route_contract" = 0 ] && [ "$cluster_enabled" = 1 ] && [ "$stream_waiting" = 0 ] && [ "$frames" != 0 ] && [ $((ticks%15)) = 0 ]; then
  current=$(curl -g -s -m3 "$url" || true)
  if [ "$routed" = 0 ] || ! printf '%s' "$current" | cluster_route_live; then
   if cluster_attach;then state=live
   else
    echo 'GUARD_ROUTE_REASSERT_FAILED';routed=0;state=routing_failed
   fi
  fi
 fi
 # The HMI can reassign its tile when Home opens/closes. Recheck the
 # separately configured destination only while actual video is available.
 if [ "$tile_enabled" = 1 ] && [ "$stream_waiting" = 0 ] && [ "$frames" != 0 ] && [ $((ticks%15)) = 0 ];then
  tile_current=$(curl -g -s -m3 "$tile_url" || true)
  if ! printf '%s' "$tile_current" | grep -q 'surfaceid:.*7005';then
   tile_attach || true
  fi
 fi
 if [ $((ticks%60)) = 0 ]; then
  for logfile in "$base/cluster-live.log" "$base/guard.log"; do
   bytes=$(wc -c <"$logfile")
   if [ "$bytes" -gt 1048576 ]; then cp "$logfile" "$logfile.previous";: >"$logfile";fi
  done
 fi
 if [ "$frames" -gt 0 ] && [ "$stream_waiting" = 0 ];then publish_navigation 1;else publish_navigation 0;fi
 status
 sleep "$poll"
done
