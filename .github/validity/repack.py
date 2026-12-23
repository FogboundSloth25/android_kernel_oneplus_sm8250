"""Replace only the kernel in a kebab Android v2 boot image."""
import hashlib
from pathlib import Path
import struct
import sys

PAGE = 4096

def aligned(n):
    return (n + PAGE - 1) // PAGE * PAGE

def parts(data):
    def u32(i):
        return struct.unpack_from('<I', data, i)[0]
    if (data[:8] != b'ANDROID!' or len(data) < PAGE or u32(36) != PAGE
            or u32(40) != 2 or u32(1644) != 1660):
        raise ValueError('Expected Android boot header v2, page size 4096')
    offset = PAGE
    result = []
    for field in (8, 16, 24, 1632, 1648):
        size = u32(field)
        if field == 1632 and size and struct.unpack_from('<Q', data, 1636)[0] != offset:
            raise ValueError('Nonstandard recovery DTBO offset')
        if offset + size > len(data):
            raise ValueError('Truncated image')
        result.append(data[offset:offset+size])
        offset += aligned(size)
    if not result[0] or not result[1] or not result[4]:
        raise ValueError('Missing kernel, ramdisk or DTB')
    return result

def repack(base, kernel):
    if kernel[56:60] != b'ARM\x64' or b'-Validity_KVM' not in kernel:
        raise ValueError('Expected a raw Validity_KVM ARM64 Image')
    sections = parts(base)
    sections[0] = kernel
    out = bytearray(base[:PAGE])
    struct.pack_into('<I', out, 8, len(kernel))
    digest = hashlib.sha1()
    for i, blob in enumerate(sections):
        if i == 3:
            struct.pack_into('<Q', out, 1636, len(out) if blob else 0)
        digest.update(blob)
        digest.update(struct.pack('<I', len(blob)))
        out.extend(blob)
        out.extend(bytes(aligned(len(blob)) - len(blob)))
    out[576:608] = digest.digest().ljust(32, b'\0')
    if len(out) > 100663296 - 69632 or parts(out) != sections:
        raise ValueError('Partition overflow or component mismatch')
    return out

if __name__ == '__main__':
    source, image, dest = map(Path, sys.argv[1:])
    dest.write_bytes(repack(source.read_bytes(), image.read_bytes()))
