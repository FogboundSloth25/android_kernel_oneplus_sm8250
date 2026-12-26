#!/usr/bin/env bash
set -euo pipefail
mkdir -p base
cd base
fetch() { curl --fail --silent --show-error --location --retry 3 --connect-timeout 30 --max-time 900 -o "$2" "$1"; }
rom=crDroidAndroid-17.0-20261223-kebab-v13.2.zip
for url in "https://downloads.sourceforge.net/project/crdroid/kebab/13.x/$rom" "https://sourceforge.net/projects/crdroid/files/kebab/13.x/$rom/download"; do
  if fetch "$url" rom.zip && test "$(stat -c %s rom.zip)" = 1453507798 && echo "8c7245f078c84a2a52df53fbd69c998d4baef8c651dc2f1d3f78c016601140f6  rom.zip" | sha256sum -c -; then
    mv rom.zip verified.zip
    break
  fi
done
test -s verified.zip || { echo "::error::Failed to fetch verified kebab OTA"; exit 1; }
fetch https://github.com/ssut/payload-dumper-go/releases/download/2.1.0/payload-dumper-go_2.1.0_linux_amd64.tar.gz dumper.tgz
echo "bbbb53a71955c69272afdef7bc7e83a1bb1770f453d0c21dcaf61a3ba0463c11  dumper.tgz" | sha256sum -c -
tar xzf dumper.tgz payload-dumper-go
unzip -p verified.zip payload.bin >payload.bin
./payload-dumper-go -p boot -o extracted payload.bin
mv extracted/boot.img boot.img
rm verified.zip payload.bin
fetch https://raw.githubusercontent.com/LineageOS/android_external_avb/1119a81aa94fc4f6d9fc22ec19cb58808f9a63f2/avbtool.py avbtool.py
echo "fc5332131a907ae22978e16a84fa12a14d277a60d8e2ad77c31a0097dafeb657  avbtool.py" | sha256sum -c -
