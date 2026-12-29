package com.dsh.jmdown.standalone;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Packages only the completed pages, in download-plan order and without recompression. */
final class ComicZip {
    static final String OUTPUT_SUBDIRECTORY = "JM 下载/JM ZIP";

    static final class Page {
        final int chapter;
        final File source;

        Page(int chapter, File source) {
            this.chapter = chapter;
            this.source = source;
        }
    }

    interface Publisher {
        /** Publish a finished temp file; return false if the name is already taken. */
        boolean publish(File temporary, File destination) throws IOException;
    }

    static File export(File outputDir, String stem, List<Page> pages, BooleanSupplier cancelled,
                       IntConsumer progress, Publisher publisher) throws IOException {
        check(cancelled);
        if (pages.isEmpty()) throw new IOException("没有可导出的漫画图片");
        stem = new File(stem).getName();
        if (stem.isEmpty() || ".".equals(stem) || "..".equals(stem)) throw new IOException("ZIP 文件名无效");
        if (!outputDir.isDirectory() && !outputDir.mkdirs() && !outputDir.isDirectory()) {
            throw new IOException("创建 ZIP 目录失败：" + outputDir);
        }
        File temporary = File.createTempFile(".jm-zip-", ".part", outputDir);
        try {
            try (FileOutputStream file = new FileOutputStream(temporary);
                 ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(file, 65536))) {
                byte[] buffer = new byte[65536];
                int chapter = 0, pageNumber = 0, done = 0;
                for (Page page : pages) {
                    check(cancelled);
                    if (page.chapter <= 0 || page.chapter < chapter) throw new IOException("ZIP 章节顺序无效");
                    if (page.chapter != chapter) {
                        chapter = page.chapter;
                        pageNumber = 0;
                    }
                    if (page.source == null || !page.source.isFile()) throw new IOException("缺少第 " + (done + 1) + " 页图片");
                    String entryName = String.format(Locale.ROOT, "%010d/%010d%s", chapter, ++pageNumber,
                            imageExtension(page.source));
                    addPage(zip, entryName, page.source, buffer, cancelled);
                    progress.accept(++done);
                }
                check(cancelled);
                zip.finish();
                zip.flush();
                file.getFD().sync();
            }
            for (int i = 1; ; i++) {
                check(cancelled);
                File destination = new File(outputDir, stem + (i == 1 ? "" : " (" + i + ")") + ".zip");
                if (publisher.publish(temporary, destination)) return destination;
            }
        } finally {
            temporary.delete();
        }
    }

    private static void addPage(ZipOutputStream zip, String name, File source, byte[] buffer,
                                BooleanSupplier cancelled) throws IOException {
        try (FileInputStream in = new FileInputStream(source)) {
            long size = in.getChannel().size();
            if (size == 0) throw new IOException("图片为空：" + source.getName());
            CRC32 crc = new CRC32();
            long read = 0;
            for (int n; (n = in.read(buffer)) != -1;) {
                check(cancelled);
                read += n;
                if (read > size) throw new IOException("导出期间图片大小发生变化：" + source.getName());
                crc.update(buffer, 0, n);
            }
            if (read != size) throw new IOException("导出期间图片大小发生变化：" + source.getName());
            in.getChannel().position(0);
            ZipEntry entry = new ZipEntry(name);
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(size);
            entry.setCompressedSize(size);
            entry.setCrc(crc.getValue());
            zip.putNextEntry(entry);
            for (int n; (n = in.read(buffer)) != -1;) {
                check(cancelled);
                zip.write(buffer, 0, n);
            }
            zip.closeEntry(); // Verifies the CRC and size against the first pass.
        }
    }

    private static String imageExtension(File file) throws IOException {
        String name = file.getName().toLowerCase(Locale.ROOT);
        for (String extension : new String[]{".jpg", ".jpeg", ".webp", ".png"}) {
            if (name.endsWith(extension)) return extension;
        }
        throw new IOException("不支持的图片扩展名：" + file.getName());
    }

    // Shared Android storage may disallow hard links. In that case reserve the exact
    // name with O_EXCL (createNewFile), then atomically replace only our reservation.
    static boolean publishReserved(File temporary, File destination) throws IOException {
        if (!destination.createNewFile()) return false;
        boolean renamed = false;
        try {
            renamed = temporary.renameTo(destination);
            if (!renamed) throw new IOException("发布 ZIP 失败：" + destination);
            return true;
        } finally {
            if (!renamed) destination.delete();
        }
    }

    private static void check(BooleanSupplier cancelled) {
        if (Thread.currentThread().isInterrupted() || cancelled.getAsBoolean()) {
            throw new CancellationException("ZIP 导出已取消");
        }
    }
}
