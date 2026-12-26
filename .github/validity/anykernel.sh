### AnyKernel3 Ramdisk Mod Script
## osm0sis @ xda-developers

### AnyKernel setup
# global properties
properties() { '
kernel.string=Validity for OnePlus 8T (kebab)
do.devicecheck=1
do.modules=0
do.systemless=1
do.cleanup=1
do.cleanuponabort=0
device.name1=kebab
device.name2=OnePlus8T
device.name3=KB2001
supported.versions=17
supported.patchlevels=
supported.vendorpatchlevels=
'; } # end properties


### AnyKernel install
BLOCK=/dev/block/by-name/boot;
IS_SLOT_DEVICE=1;
RAMDISK_COMPRESSION=auto;
PATCH_VBMETA_FLAG=auto;

. tools/ak3-core.sh;
# Keep the installed boot ramdisk and DTB intact.
split_boot;
flash_boot;
