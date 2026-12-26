package com.validity.bootslotmirror;

import java.io.*;
import java.security.MessageDigest;
import java.util.Locale;

final class Images {
    static long capacity(String name) {
        switch (name) {
            case "boot": case "recovery": return 100663296L;
            case "dtbo": return 25165824L;
            default: throw new IllegalArgumentException("Раздел заблокирован");
        }
    }

    static void slot(String s) {
        if (!"a".equals(s) && !"b".equals(s)) throw new IllegalArgumentException("Неизвестный слот");
    }

    static String digest(File file) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[131072];
            for (int n; (n = in.read(buf)) >= 0;) sha.update(buf, 0, n);
        }
        StringBuilder out = new StringBuilder();
        for (byte b : sha.digest()) out.append(String.format(Locale.ROOT, "%02x", b & 255));
        return out.toString();
    }

    static long le(RandomAccessFile r, int pos) throws IOException {
        r.seek(pos);
        return Integer.reverseBytes(r.readInt()) & 0xffffffffL;
    }

    static long page(long n) { return (n + 4095) & ~4095L; }

    static void validate(File file, String part) throws IOException {
        long size = file.length();
        if (size < 4096 || size > capacity(part)) throw new IOException("Недопустимый размер образа");
        try (RandomAccessFile r = new RandomAccessFile(file, "r")) {
            if ("dtbo".equals(part)) {
                if (r.readInt() != 0xd7b7ab1e) throw new IOException("Нужен raw DTBO");
                long total = r.readInt(), header = r.readInt(), entry = r.readInt();
                long count = r.readInt(), offset = r.readInt();
                if (total > size || header != 32 || entry != 32 || count < 1 ||
                        offset < header || offset + count * entry > total)
                    throw new IOException("Повреждена таблица DTBO");
                for (int i = 0; i < count; i++) {
                    r.seek(offset + i * entry);
                    long len = r.readInt(), pos = r.readInt();
                    if (len < 40 || pos < offset + count * entry || pos + len > total)
                        throw new IOException("Ошибка размера DTBO");
                    r.seek(pos);
                    if (r.readInt() != 0xd00dfeed) throw new IOException("Ошибка FDT");
                }
            } else {
                if (r.readLong() != 0x414e44524f494421L || le(r,36) != 4096 ||
                        le(r,40) != 2 || le(r,1644) != 1660 || le(r,8) == 0 || le(r,16) == 0)
                    throw new IOException("Нужен образ Android boot v2 для kebab");
                long end = 4096 + page(le(r,8)) + page(le(r,16)) + page(le(r,24));
                if (le(r,1632) > 0 && (le(r,1636) != end || le(r,1640) != 0))
                    throw new IOException("Неверное смещение recovery DTBO");
                if (end + page(le(r,1632)) + le(r,1648) > size)
                    throw new IOException("Образ обрезан");
            }
        }
    }

    static long copy(InputStream in, File file, String part) throws IOException {
        long limit = capacity(part), size = 0;
        try (OutputStream out = new FileOutputStream(file)) {
            byte[] buf = new byte[131072];
            for (int n; (n = in.read(buf)) >= 0;) {
                if ((size += n) > limit) throw new IOException("Образ больше раздела");
                out.write(buf,0,n);
            }
        }
        validate(file, part);
        return size;
    }

    static String defaultSlot(String mode, String current) {
        slot(current);
        if ("flash".equals(mode)) return current;
        return "a".equals(current) ? "b" : "a";
    }

    static String seal(File image, String part) throws Exception {
        validate(image, part);
        try (RandomAccessFile out = new RandomAccessFile(image, "rw")) {
            out.setLength(capacity(part));
            out.getFD().sync();
        }
        return digest(image);
    }

    static String command(File dir, String mode, String part, String from, String to, String hash) {
        slot(from);
        slot(to);
        long bytes = capacity(part);
        String path = dir.getAbsolutePath();
        if (!path.matches("/data/(user/[0-9]+|data)/com[.]validity[.]slotswitcher/files"))
            throw new IllegalArgumentException("Неизвестный каталог приложения");
        if (!mode.matches("probe|mirror|flash|check|switch") || !hash.matches("[a-f0-9]{64}|none"))
            throw new IllegalArgumentException("Неверная операция");
        if ((mode.equals("switch") || mode.equals("mirror")) && (from.equals(to) || !part.equals("boot")))
            throw new IllegalArgumentException("Неверный слот");
        if ((mode.equals("flash") || mode.equals("check")) && hash.equals("none")) throw new IllegalArgumentException("Нет SHA-256");
        return "cd " + path + " || exit 1\nmode=" + mode + "\npart=" + part + "\nexpected=" + from
            + "\ndest=" + to + "\nbytes=" + bytes + "\nwant=" + hash + "\n";
    }
}
