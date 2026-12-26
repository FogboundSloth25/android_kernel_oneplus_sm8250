set -eu
export PATH=/system/bin:/system/xbin
fail() { echo "ОШИБКА • $*" >&2; exit 1; }
[ "$(id -u)" = 0 ] || fail "Нужен root"
case "$(getprop ro.product.device):$(getprop ro.product.vendor.device)" in
  kebab:*|*:kebab|OnePlus8T:*|*:OnePlus8T) ;;
  *) fail "Поддерживается только OnePlus 8T (kebab)" ;;
esac
case "$(getprop ro.boot.slot_suffix)" in
  _a) current=a ;;
  _b) current=b ;;
  *) fail "Неизвестный текущий слот" ;;
esac
case "$part:$bytes" in
  boot:100663296|recovery:100663296|dtbo:25165824) ;;
  *) fail "Раздел запрещён" ;;
esac
case "$dest" in a) num=0 ;; b) num=1 ;; *) fail "Неверная цель" ;; esac

resolve() {
  node=$(readlink -f "/dev/block/by-name/$1") || fail "Нет $1"
  [ -b "$node" ] || fail "Нет блочного устройства $1"
  grep -Fxq "PARTNAME=$1" "/sys/class/block/${node##*/}/uevent" || fail "Подмена раздела $1"
  [ "$(blockdev --getsize64 "$node")" = "$bytes" ] || fail "Размер $1 не совпал"
  echo "$node"
}
hash() {
  line=$(sha256sum "$1") || fail "Ошибка SHA-256"
  result=${line%% *}
  [ "${#result}" = 64 ] || fail "Нет SHA-256"
  echo "$result"
}
if [ "$mode" = probe ]; then
  resolve boot_a >/dev/null
  resolve boot_b >/dev/null
  echo "SLOT=$current"
  exit 0
fi
[ "$current" = "$expected" ] || fail "Слот изменился"
target=$(resolve "${part}_$dest")
other=a
[ "$dest" = a ] && other=b
peer=$(resolve "${part}_$other")
[ "$peer" != "$target" ] || fail "Разделы совпали"
case "$mode" in
  switch)
    [ "$dest" != "$current" ] && [ "$part" = boot ] || fail "Неверный слот"
    bootctl is-slot-bootable "$num" || fail "Слот не загрузочный"
    bootctl set-active-boot-slot "$num" || fail "Не удалось переключить слот"
    [ "$(bootctl get-active-boot-slot)" = "$num" ] || fail "Не удалось подтвердить смену слота"
    echo "Следующая загрузка • $dest"
    exit 0 ;;
  mirror)
    [ "$dest" != "$current" ] && [ "$part" = boot ] || fail "Неверная цель OTA"
    echo "Чтение boot_$current"
    dd if="$peer" of=stage.img bs=1048576
    want=$(hash "$peer") ;;
  flash) ;;
  *) fail "Операция запрещена" ;;
esac
[ -f stage.img ] && [ ! -L stage.img ] || fail "Нет образа"
[ "$(stat -c %s stage.img)" = "$bytes" ] || fail "Размер образа изменился"
[ "$(hash stage.img)" = "$want" ] || fail "Образ изменился"
echo "Источник SHA-256 • $want"
backup="${part}_$dest.bak"
echo "Сохранение копии • $backup"
[ -f backup.tmp ] && [ ! -L backup.tmp ] || fail "Нет файла копии"
dd if="$target" of=backup.tmp bs=1048576
sync
[ "$(stat -c %s backup.tmp)" = "$bytes" ] || fail "Копия неполная"
before=$(hash backup.tmp)
[ "$before" = "$(hash "$target")" ] || fail "Ошибка проверки копии"
if [ "$before" = "$want" ]; then echo "Образы уже совпадают"; exit 0; fi
mv -f backup.tmp "$backup"
sync
echo "Копия SHA-256 • $before"
write_verify() {
  dd if="$1" of="$target" bs=1048576 || return 1
  sync || return 1
  actual=$(hash "$target") || return 1
  echo "Чтение SHA-256 • $actual"
  [ "$actual" = "$2" ]
}
echo "Запись • ${part}_$dest"
if ! write_verify stage.img "$want"; then
  echo "Сбой записи. Восстанавливаю копию…"
  write_verify "$backup" "$before" || fail "Сбой восстановления! Не перезагружайте устройство"
  fail "Восстановлен исходный раздел"
fi
echo "Запись проверена • $bytes байт"
