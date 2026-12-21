#!/bin/sh
set -eu

bin="$(dirname "$0")/../module/bin"
work=$(mktemp -d)
trap 'rm -f "$work/bin/control.sh" "$work/bin/targets.sh" "$work/curl" "$work/requests"; rmdir "$work/bin" "$work/state" "$work"' EXIT
mkdir "$work/bin" "$work/state"
sed "s|/system/bin/curl|$work/curl|g" "$bin/control.sh" > "$work/bin/control.sh"
sed "s|^DATA_ROOT=.*|DATA_ROOT='$work/state'|" "$bin/targets.sh" > "$work/bin/targets.sh"

# Stand in for Android curl so a regression cannot contact the old host.
cat > "$work/curl" <<'EOF'
#!/bin/sh
echo "$*" >> "${0%/*}/requests"
case "$*" in *--location*|*-L*) exit 1 ;; esac
printf 'h=%s\nip=8.8.4.4\nloc=JP\n' "$HOST_FIELD"
case "$*" in *'%{http_code}'*) printf '\n%s' "$HTTP_CODE" ;; esac
EOF
chmod +x "$work/curl"

check() {
  : > "$work/requests"
  status=0
  result=$(HOST_FIELD=$1 HTTP_CODE=$2 sh "$work/bin/control.sh" lookup-ip 2>/dev/null) || status=$?
  [ "$(wc -l < "$work/requests")" -eq 1 ]
  grep -q 'https://www\.cloudflare\.com/cdn-cgi/trace$' "$work/requests"
  [ "$status" -eq "$3" ] && [ "$result" = "$4" ] || {
    echo "Unexpected response for $1 ($2): $status $result" >&2
    exit 1
  }
}

check www.cloudflare.com 200 0 '{"ip":"8.8.4.4","countryCode":"JP"}'
check claude.ai 200 1 ''
check www.cloudflare.com 302 1 ''
