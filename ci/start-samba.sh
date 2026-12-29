#!/usr/bin/env bash
# Starts a Samba server with sample media for the integration tests. For CI machines only.
set -euo pipefail

DIR=/srv/umbra-media
sudo apt-get update -qq
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq samba ffmpeg >/dev/null
sudo mkdir -p "$DIR/Folder with ünïcode"
sudo chown -R "$USER" "$DIR"

head -c 268435456 /dev/urandom > "$DIR/blob.bin"
printf 'hello' > "$DIR/Folder with ünïcode/100% #1 what & why.mkv"
touch "$DIR/movie.nfo" "$DIR/readme.txt" "$DIR/.hidden.mkv"
printf '1\n00:00:01,000 --> 00:01:50,000\nSubtitle over SMB\n' > "$DIR/sample.srt"
ffmpeg -loglevel error -y \
  -f lavfi -i testsrc2=size=1920x1080:rate=24000/1001:duration=120 \
  -f lavfi -i sine=frequency=440:duration=120 -i "$DIR/sample.srt" \
  -map 0 -map 1 -map 2 -c:v libx264 -preset ultrafast -b:v 12M -pix_fmt yuv420p -g 24 \
  -c:a aac -c:s srt "$DIR/sample.mkv"
chmod -R a+rX "$DIR"

sudo tee /etc/samba/smb.conf >/dev/null <<EOF
[global]
  server min protocol = SMB2
  map to guest = Bad User
  guest account = nobody
  disable netbios = yes
[media]
  path = $DIR
  valid users = smbtest
[encrypted]
  path = $DIR
  valid users = smbtest
  smb encrypt = required
[public]
  path = $DIR
  guest ok = yes
EOF
id smbtest >/dev/null 2>&1 || sudo useradd -M -s /usr/sbin/nologin smbtest
printf 'smbtest\nsmbtest\n' | sudo smbpasswd -s -a smbtest
sudo systemctl restart smbd
ls -la "$DIR"
