package com.dsh.jmdown.standalone;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.system.Os;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/** Writes one full-bleed PDF page per image in downloader order. JPEG pages are
 * copied as compressed streams. Other formats use a single temporary JPEG per page. */
final class ComicPdf {
    private static final int MAX_BITMAP_PIXELS = 12_000_000;
    private static final double POINTS_PER_PIXEL = 72.0 / 150.0;
    private static final int MAX_POINTS = 14400;
    private static final long XREF_LIMIT = 9_999_999_999L;

    static File outputDirectory() {
        return DownloadPaths.pdfDir("");
    }

    static File export(File outputDir, String stem, List<File> pages, BooleanSupplier cancelled,
                       IntConsumer progress) throws Exception {
        if (pages.isEmpty()) throw new IOException("没有可导出的漫画图片");
        if (pages.size() > 100_000) throw new IOException("PDF 页数超过上限");
        check(cancelled);
        if (!outputDir.isDirectory() && !outputDir.mkdirs() && !outputDir.isDirectory()) {
            throw new IOException("创建 PDF 目录失败：" + outputDir);
        }
        // Use only the last component of the existing, sanitized album directory name.
        stem = new File(stem).getName();
        if (stem.isEmpty() || ".".equals(stem) || "..".equals(stem)) throw new IOException("PDF 文件名无效");
        File temporary = File.createTempFile(".jm-pdf-", ".part", outputDir);
        try {
            try (FileOutputStream file = new FileOutputStream(temporary);
                 Counter out = new Counter(new BufferedOutputStream(file, 65536))) {
                write(out, pages, outputDir, cancelled, progress);
                out.flush();
                file.getFD().sync();
            }
            check(cancelled);
            File destination = new File(outputDir, stem + ".pdf");
            for (int i = 2; destination.exists(); i++) {
                destination = new File(outputDir, stem + " (" + i + ").pdf");
            }
            Os.rename(temporary.getAbsolutePath(), destination.getAbsolutePath());
            return destination;
        } finally {
            temporary.delete();
        }
    }

    private static void write(Counter out, List<File> pages, File tempDir, BooleanSupplier cancelled,
                              IntConsumer progress) throws IOException {
        int count = pages.size();
        long[] offsets = new long[3 + 3 * count];
        text(out, "%PDF-1.4\n");
        out.write(new byte[]{'%', (byte) 0xe2, (byte) 0xe3, (byte) 0xcf, (byte) 0xd3, '\n'});
        object(out, offsets, 1, "<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        object(out, offsets, 2, "<< /Type /Pages /Count " + count + " /Kids [\n");
        for (int i = 0; i < count; i++) text(out, (3 + 3 * i) + " 0 R\n");
        text(out, "] >>\nendobj\n");
        byte[] buffer = new byte[65536];
        for (int i = 0; i < count; i++) {
            check(cancelled);
            File source = pages.get(i);
            if (source == null || !source.isFile()) throw new IOException("缺少第 " + (i + 1) + " 页图片");
            File converted = null;
            try {
                Jpeg jpeg = Jpeg.read(source);
                if (jpeg == null) {
                    converted = File.createTempFile(".jm-page-", ".part", tempDir);
                    reencode(source, converted, cancelled);
                    source = converted;
                    jpeg = Jpeg.read(source);
                    if (jpeg == null) throw new IOException("JPEG 转换结果无效");
                }
                try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(source))) {
                    check(cancelled);
                    final int page = 3 + 3 * i, content = page + 1, image = page + 2;
                    final double scale = Math.min(POINTS_PER_PIXEL, MAX_POINTS / (double) Math.max(jpeg.width, jpeg.height));
                    final String width = String.format(Locale.ROOT, "%.4f", jpeg.width * scale);
                    final String height = String.format(Locale.ROOT, "%.4f", jpeg.height * scale);
                    object(out, offsets, page, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + width + " " + height
                            + "] /Resources << /XObject << /Im " + image + " 0 R >> >> /Contents " + content + " 0 R >>\nendobj\n");
                    String drawing = "q\n" + width + " 0 0 " + height + " 0 0 cm\n/Im Do\nQ\n";
                    object(out, offsets, content, "<< /Length " + drawing.length() + " >>\nstream\n" + drawing + "endstream\nendobj\n");
                    final long size = source.length();
                    object(out, offsets, image, "<< /Type /XObject /Subtype /Image /Width " + jpeg.width + " /Height " + jpeg.height
                            + " /ColorSpace " + (jpeg.components == 1 ? "/DeviceGray" : "/DeviceRGB")
                            + " /BitsPerComponent 8 /Filter /DCTDecode /Length " + size + " >>\nstream\n");
                    long copied = 0;
                    for (int n; (n = in.read(buffer)) != -1;) {
                        check(cancelled);
                        copied += n;
                        if (copied > size) throw new IOException("导出期间图片大小发生变化");
                        out.write(buffer, 0, n);
                    }
                    if (copied != size) throw new IOException("导出期间图片大小发生变化");
                    text(out, "\nendstream\nendobj\n");
                }
            } catch (IOException error) {
                throw new IOException("第 " + (i + 1) + " 页（" + pages.get(i).getName() + "）：" + error.getMessage(), error);
            } finally {
                if (converted != null) converted.delete();
            }
            progress.accept(i + 1);
        }
        check(cancelled);
        long xref = out.position;
        if (xref > XREF_LIMIT) throw new IOException("PDF 文件超过支持的大小");
        text(out, "xref\n0 " + offsets.length + "\n0000000000 65535 f \n");
        for (int i = 1; i < offsets.length; i++) {
            if ((i & 255) == 0) check(cancelled);
            String offset = Long.toString(offsets[i]);
            text(out, "0000000000".substring(offset.length()) + offset + " 00000 n \n");
        }
        text(out, "trailer\n<< /Size " + offsets.length + " /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
    }

    private static void reencode(File source, File converted, BooleanSupplier cancelled) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(source.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("图片损坏或格式不受支持");
        if ("image/jpeg".equals(bounds.outMimeType)) throw new IOException("JPEG 图片不完整或编码不受支持");
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inSampleSize = 1;
        while ((long) ceilDiv(bounds.outWidth, options.inSampleSize)
                * ceilDiv(bounds.outHeight, options.inSampleSize) > MAX_BITMAP_PIXELS) options.inSampleSize *= 2;
        check(cancelled);
        Bitmap image = BitmapFactory.decodeFile(source.getAbsolutePath(), options);
        if (image == null) throw new IOException("图片解码失败");
        Bitmap opaque = image;
        try {
            check(cancelled);
            if (image.hasAlpha()) {
                opaque = Bitmap.createBitmap(image.getWidth(), image.getHeight(), Bitmap.Config.ARGB_8888);
                opaque.eraseColor(Color.WHITE);
                new Canvas(opaque).drawBitmap(image, 0, 0, null);
                opaque.setHasAlpha(false);
            }
            try (FileOutputStream write = new FileOutputStream(converted)) {
                if (!opaque.compress(Bitmap.CompressFormat.JPEG, 94, write)) throw new IOException("JPEG 转换失败");
            }
        } finally {
            if (opaque != image) opaque.recycle();
            image.recycle();
        }
    }

    private static int ceilDiv(int value, int divisor) { return 1 + (value - 1) / divisor; }
    private static void check(BooleanSupplier cancelled) {
        if (Thread.currentThread().isInterrupted() || cancelled.getAsBoolean()) throw new CancellationException("PDF 导出已取消");
    }
    private static void object(Counter out, long[] offsets, int index, String data) throws IOException {
        offsets[index] = out.position;
        text(out, index + " 0 obj\n" + data);
    }
    private static void text(Counter out, String value) throws IOException { out.write(value.getBytes(StandardCharsets.US_ASCII)); }

    private static final class Counter extends OutputStream {
        private final OutputStream sink;
        long position;
        Counter(OutputStream sink) { this.sink = sink; }
        @Override public void write(int value) throws IOException { sink.write(value); position++; }
        @Override public void write(byte[] data, int offset, int count) throws IOException { sink.write(data, offset, count); position += count; }
        @Override public void flush() throws IOException { sink.flush(); }
        @Override public void close() throws IOException { sink.close(); }
    }

    private static final class Jpeg {
        final int width, height, components;
        Jpeg(int width, int height, int components) { this.width = width; this.height = height; this.components = components; }

        // Validate the downloaded JPEG framing and read dimensions/component count without a bitmap.
        static Jpeg read(File source) throws IOException {
            try (RandomAccessFile jpeg = new RandomAccessFile(source, "r")) {
                if (jpeg.length() < 4 || jpeg.readUnsignedShort() != 0xffd8) return null;
                long length = jpeg.length();
                jpeg.seek(length - 2);
                if (jpeg.readUnsignedShort() != 0xffd9) throw new IOException("JPEG 图片不完整");
                jpeg.seek(2);
                Jpeg frame = null;
                while (jpeg.getFilePointer() < length - 2) {
                    if (jpeg.readUnsignedByte() != 0xff) throw new IOException("JPEG 段标记无效");
                    int marker;
                    do { marker = jpeg.readUnsignedByte(); } while (marker == 0xff);
                    int segment = jpeg.readUnsignedShort();
                    long next = jpeg.getFilePointer() + segment - 2;
                    if (segment < 2 || next > length - 2) throw new IOException("JPEG 段不完整");
                    if (marker == 0xda) {
                        if (frame == null || segment < 6 || next >= length - 2) throw new IOException("JPEG 缺少图像数据");
                        return frame;
                    }
                    if (marker == 0xc0 || marker == 0xc1 || marker == 0xc2) {
                        if (segment < 8) throw new IOException("JPEG 帧不完整");
                        int depth = jpeg.readUnsignedByte(), height = jpeg.readUnsignedShort(), width = jpeg.readUnsignedShort();
                        int components = jpeg.readUnsignedByte();
                        if (depth != 8 || width <= 0 || height <= 0 || (components != 1 && components != 3)
                                || segment < 8 + 3 * components) throw new IOException("JPEG 编码不受支持");
                        frame = new Jpeg(width, height, components);
                    }
                    jpeg.seek(next);
                }
                throw new IOException("JPEG 缺少图像数据");
            } catch (EOFException error) {
                throw new IOException("JPEG 文件不完整", error);
            }
        }
    }
}
