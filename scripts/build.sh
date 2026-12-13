#!/usr/bin/env bash
set -euo pipefail
server="$(realpath "${1:?指定例: ./scripts/build.sh /path/to/paper-server}")"
cd "$(dirname "$0")/.."
libs="$server/libraries"
bento="$server/plugins/BentoBox-3.25.1.jar"
[[ -f "$bento" && -d "$libs" ]] || { echo 'Paper起動後のlibrariesとBentoBox-3.25.1.jarが必要です。' >&2; exit 1; }
mkdir -p build
pick() { find "$libs/$1" -type f -name "$2" -print -quit; }
paper="$(pick io/papermc/paper/paper-api 'paper-api-26.2.build.135-stable.jar')"
adventure="$(pick net/kyori/adventure-api 'adventure-api-*.jar')"
key="$(pick net/kyori/adventure-key 'adventure-key-*.jar')"
bungee="$(pick net/md-5/bungeecord-chat 'bungeecord-chat-*.jar')"
guava="$(pick com/google/guava/guava 'guava-*.jar')"
for dep in "$paper" "$adventure" "$key" "$bungee" "$guava"; do
  [[ -f "$dep" ]] || { echo 'Paper 26.2 build 135 のライブラリを確認してください。' >&2; exit 1; }
done
temp="$(mktemp -d)"
trap 'rm -r -- "$temp"' EXIT
annotations="$temp/annotations.jar"
curl -fsSL https://repo.maven.apache.org/maven2/org/jetbrains/annotations/26.0.2/annotations-26.0.2.jar -o "$annotations"
printf '%s  %s\n' 2037be378980d3ba9333e97955f3b2cde392aa124d04ca73ce2eee6657199297 "$annotations" | sha256sum --check --status
javac -encoding UTF-8 -cp "$paper:$adventure:$key:$bungee:$guava:$annotations:$bento" -d "$temp" bootstrap/src/net/noasaba/skyblock/*.java
jar --create --file build/NoasabaSkyLobby.jar -C "$temp" net -C bootstrap plugin.yml -C bootstrap config.yml
sha256sum build/NoasabaSkyLobby.jar > build/SHA256SUMS
