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
  # SourceForge can redirect every mirror to master. Avoid flooding it.
  urls=("https://downloads.sourceforge.net/$path"
        "https://netix.dl.sourceforge.net/$path"
        "https://pilotfiber.dl.sourceforge.net/$path")
  verified_rom() {
    [[ -s rom.zip ]] && [[ $(stat -c %s rom.zip) == 1453507798 ]] &&
      echo "$digest  rom.zip" | sha256sum -c -
  }
  if command -v aria2c >/dev/null; then
    timeout 600 aria2c --no-conf --file-allocation=none --continue=true \
      --auto-file-renaming=false --allow-overwrite=true --max-tries=5 --retry-wait=15 \
      --connect-timeout=12 --timeout=45 --split=3 --max-connection-per-server=1 \
      --min-split-size=8M --summary-interval=10 --console-log-level=notice \
      --checksum="sha-256=$digest" --out=rom.zip "${urls[@]}" ||
      echo "::warning::Segmented transfer interrupted, checking downloaded data"
  fi
  if ! verified_rom; then
    # Segmented downloads may contain holes. Never append curl data to them.
    rm -f rom.zip rom.zip.aria2
    urls=("https://sourceforge.net/projects/crdroid/files/kebab/13.x/$rom/download"
          "https://downloads.sourceforge.net/$path" "https://master.dl.sourceforge.net/$path")
    deadline=$((SECONDS + 360))
    delay=10
    for url in "${urls[@]}"; do
      echo "Retrying via ${url%%/project*} in ${delay}s"
      sleep "$delay"
      delay=$((delay * 2))
      left=$((deadline - SECONDS))
      if (( left <= 0 )); then break; fi
      rc=0
      curl -fL --connect-timeout 12 --max-time "$left" --speed-limit 1 --speed-time 45 \
        --continue-at - --progress-bar -o rom.zip "$url" || rc=$?
      if verified_rom; then break; fi
      echo "::warning::OTA incomplete (curl $rc), trying next source"
      if (( rc == 0 || rc == 33 )) || [[ -f rom.zip && $(stat -c %s rom.zip) -ge 1453507798 ]]; then
        rm -f rom.zip
      fi
    done
    verified_rom || { echo "::error::Could not obtain the exact crDroid 13.2 OTA from SourceForge"; exit 1; }
  fi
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
