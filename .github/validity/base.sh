#!/usr/bin/env bash
set -euo pipefail
mkdir -p base
cd base
fetch() {
  curl -fsSL --retry 2 --retry-all-errors --connect-timeout 10 --max-time 60 -o "$2" "$1"
}
rom=crDroidAndroid-17.0-20261223-kebab-v13.2.zip
digest=8c7245f078c84a2a52df53fbd69c998d4baef8c651dc2f1d3f78c016601140f6
check_boot() {
  test "$(stat -c %s boot.img)" -le 100663296 &&
    test "$(head -c 8 boot.img)" = 'ANDROID!' &&
    sha256sum -c boot.sha256
}
if [[ -f boot.img && -f boot.sha256 ]] && check_boot; then
  echo "Verified cached boot.img for $rom; skipping OTA download"
else
  echo "Fetching $rom (1.45 GB) in parallel, with resume"
  path="project/crdroid/kebab/13.x/$rom"
  urls=("https://downloads.sourceforge.net/$path")
  for mirror in netix pilotfiber phoenixnap; do
    urls+=("https://$mirror.dl.sourceforge.net/$path")
  done
  if ! timeout 480 aria2c --no-conf --file-allocation=none --continue=true \
      --auto-file-renaming=false --allow-overwrite=true --max-tries=4 --retry-wait=2 \
      --connect-timeout=8 --timeout=20 --lowest-speed-limit=128K \
      --split=8 --max-connection-per-server=2 --min-split-size=8M \
      --summary-interval=10 --console-log-level=notice \
      --checksum="sha-256=$digest" --out=rom.zip "${urls[@]}"; then
    echo "::warning::Parallel download failed; trying the official SourceForge redirect"
    url="https://sourceforge.net/projects/crdroid/files/kebab/13.x/$rom/download"
    curl -fL --connect-timeout 10 --max-time 240 --speed-limit 262144 --speed-time 20 \
      --progress-bar -o rom.zip "$url"
  fi
  test "$(stat -c %s rom.zip)" = 1453507798
  echo "$digest  rom.zip" | sha256sum -c -
  echo "OTA verified. Extracting boot partition"
  fetch https://github.com/ssut/payload-dumper-go/releases/download/2.1.0/payload-dumper-go_2.1.0_linux_amd64.tar.gz dumper.tgz
  echo "bbbb53a71955c69272afdef7bc7e83a1bb1770f453d0c21dcaf61a3ba0463c11  dumper.tgz" | sha256sum -c -
  tar xzf dumper.tgz payload-dumper-go
  unzip -p rom.zip payload.bin >payload.bin
  ./payload-dumper-go -p boot -o extracted payload.bin
  mv extracted/boot.img boot.img
  sha256sum boot.img > boot.sha256
  check_boot
  rm rom.zip payload.bin
fi
if [[ ! -s avbtool.py ]] || ! echo "fc5332131a907ae22978e16a84fa12a14d277a60d8e2ad77c31a0097dafeb657  avbtool.py" | sha256sum -c --status -; then
  fetch https://raw.githubusercontent.com/LineageOS/android_external_avb/1119a81aa94fc4f6d9fc22ec19cb58808f9a63f2/avbtool.py avbtool.py
fi
echo "fc5332131a907ae22978e16a84fa12a14d277a60d8e2ad77c31a0097dafeb657  avbtool.py" | sha256sum -c -
