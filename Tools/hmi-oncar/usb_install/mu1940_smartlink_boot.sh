#!/bin/sh
# Stage exact MU1940 fixes at service start without modifying factory files.
set -eu
folder=${0%/*}
cluster=${folder%/smartlink-fixes}
release=${cluster%/cluster}
case "$release" in /vw/hmiplus/releases/*) ;; *) exit 0 ;; esac
case "${release#/vw/hmiplus/releases/}" in ''|*[!A-Za-z0-9-]*) exit 0 ;; esac
[ "$(id -u)" = 0 ] && [ ! -L "$release" ] && [ ! -L "$cluster" ] && [ ! -L "$folder" ] || exit 0
[ "$(cat /run/hmiplus/release 2>/dev/null)" = "$release" ] || exit 0
grep -Fqx "allow $release" /run/hmiplus/boot-health.gate || exit 0
[ -f "$cluster/COMPATIBLE" ] && [ ! -L "$cluster/COMPATIBLE" ] || exit 0
(cd "$cluster" && sha256sum -c SHA256SUMS >/dev/null) || exit 0

hash(){ sha256sum "$1" | cut -d ' ' -f1; }
regular(){ [ -f "$1" ] && [ ! -L "$1" ]; }
installed_context(){
    label=$(chsmack "$1") || return 1
    case "$label" in "$1"*) printf '%s\n' "${label#"$1"}" ;; *) return 1 ;; esac
}

register(){
    directory=/run/systemd/system/$name.service.d
    mkdir -p "$directory"
    [ ! -L "$directory" ] || return 1
    dropin=$directory/86-hmiplus-mu1940-smartlink.conf
    command="[Service]
ExecStartPre=-+/bin/sh $folder/boot.sh prepare $name"
    if [ -e "$dropin" ] || [ -L "$dropin" ]; then
        regular "$dropin" && [ "$(cat "$dropin")" = "$command" ] || return 1
    else
        temporary=$(mktemp "$directory/.hmiplus-mu1940.XXXXXX")
        if ! (printf '%s\n' "$command" >"$temporary" && chmod 644 "$temporary" &&
              ln "$temporary" "$dropin"); then
            rm -f "$temporary"
            return 1
        fi
        rm -f "$temporary"
    fi
    echo "MU1940 SmartLink: registered $name for its next start"
    registered=1
}

prepare(){
    [ "$(systemctl show "$name.service" -p MainPID)" = MainPID=0 ] || return 1
    digest=$(hash "$target")
    [ "$digest" != "$patched" ] || return 0
    [ "$digest" = "$stock" ] || return 1
    if awk -v target="$target" '$5 == target { found=1 } END { exit !found }' /proc/self/mountinfo; then
        return 1
    fi
    temporary=$(mktemp -d "${release%/releases/*}/.smartlink-$name.XXXXXX")
    staged=$temporary/$name
    trap 'rm -f "$staged"; rmdir "$temporary"' EXIT
    cp -a "$target" "$staged"
    regular "$staged" && [ "$(hash "$staged")" = "$stock" ] || return 1
    original_context=$(installed_context "$target") || return 1
    case "$original_context" in *"access=\"$name::app\""*) ;; *) return 1 ;; esac
    case "$original_context" in *"execute=\"$name::app\""*) ;; *) return 1 ;; esac
    cat "$folder/$name" >"$staged"
    [ "$(hash "$staged")" = "$patched" ] || return 1
    chsmack -a "$name::app" -e "$name::app" "$staged"
    [ "$original_context" = "$(installed_context "$staged")" ] || return 1
    [ "$(stat -c '%u:%g:%a' "$staged")" = "$(stat -c '%u:%g:%a' "$target")" ] || return 1
    [ "$(hash "$target")" = "$stock" ] || return 1
    mount --bind "$staged" "$target"
    if [ "$(hash "$target")" != "$patched" ]; then
        umount "$target"
        return 1
    fi
    echo "MU1940 SmartLink: enabled $name"
}

registered=0
while read -r name stock patched unit_sha; do
    case "$name" in simplenav|carplay) ;; *) exit 1 ;; esac
    target=/lge/app_rw/smartlink/$name/$name
    unit=/lib/systemd/system/$name.service
    regular "$target" && regular "$unit" && regular "$folder/$name" || continue
    [ "$(hash "$unit")" = "$unit_sha" ] && [ "$(hash "$folder/$name")" = "$patched" ] || continue
    case "${1:-}" in
        register)
            [ "$(hash "$target")" = "$stock" ] || continue
            register
            ;;
        prepare)
            [ "${2:-}" = "$name" ] || continue
            prepare
            exit $?
            ;;
        *) exit 1 ;;
    esac
done <"$folder/profile"
if [ "$registered" = 1 ]; then systemctl daemon-reload; fi
