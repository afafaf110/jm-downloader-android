package com.dsh.jmdown.standalone;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Locale;

/** JM horizontal-strip restoration. All output from decode() is JPEG, so use .jpg.
 * The hash consumes the filename WITHOUT its extension or query string and the
 * chapter/photo ID (not the album ID). Hash last character is its ASCII value,
 * not its numeric hexadecimal value. These details match jmcomic.JmImageTool.
 */
public final class ImageDecoder {
    private ImageDecoder() { }

    public static int segmentCount(long scrambleId, long chapterId, String filename) throws Exception {
        if (scrambleId < 0 || chapterId <= 0) throw new IllegalArgumentException("无效还原参数");
        if (chapterId < scrambleId) return 0;
        if (chapterId < 268850L) return 10;
        String name = filename == null ? "" : filename;
        int query = name.indexOf('?');
        if (query >= 0) name = name.substring(0, query);
        int fragment = name.indexOf('#');
        if (fragment >= 0) name = name.substring(0, fragment);
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        int dot = name.lastIndexOf('.');
        if (dot >= 0) name = name.substring(0, dot);
        if (name.isEmpty()) throw new IllegalArgumentException("图片文件名为空");
        String hash = JmClient.md5(Long.toString(chapterId) + name);
        int modulus = chapterId < 421926L ? 10 : 8;
        return (hash.charAt(hash.length() - 1) % modulus) * 2 + 2;
    }

    /** Returns source itself for 0 strips, otherwise a new Bitmap. Does not recycle source.
     * For h = q*n+r, source strip i starts at h-q*(i+1)-r;
     * destination starts at q*i+(i==0?0:r); first strip has height q+r.
     */
    public static Bitmap restore(Bitmap source, int segments) throws IOException {
        if (source == null || source.isRecycled()) throw new IOException("原始图片为空");
        if (segments == 0) return source;
        if (segments < 0 || segments > 1024) throw new IOException("图片分段数超限");
        int width = source.getWidth(), height = source.getHeight();
        Bitmap result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        result.setHasAlpha(source.hasAlpha());
        try {
            Canvas canvas = new Canvas(result);
            Paint paint = new Paint();
            paint.setFilterBitmap(false);
            paint.setDither(false);
            int base = height / segments, remainder = height % segments;
            for (int i = 0; i < segments; i++) {
                if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException("图片还原已取消");
                int length = base + (i == 0 ? remainder : 0);
                if (length == 0) continue;
                int srcY = height - base * (i + 1) - remainder;
                int dstY = base * i + (i == 0 ? 0 : remainder);
                canvas.drawBitmap(source, new Rect(0, srcY, width, srcY + length), new Rect(0, dstY, width, dstY + length), paint);
            }
            return result;
        } catch (Exception e) { result.recycle(); throw e; }
    }

    /** Decode, restore, encode JPEG at quality 95. Serializes bitmap-heavy work to
     * bound memory while HTTP downloading remains concurrent. Animated formats
     * are deliberately represented by the first frame in the JPEG album.
     */
    public static synchronized byte[] decode(byte[] encoded, long scrambleId, long chapterId, String filename) throws Exception {
        if (encoded == null || encoded.length < 12) throw new IOException("图片内容过短");
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(encoded, 0, encoded.length, bounds);
        validateBounds(bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        options.inScaled = false;
        options.inMutable = true;
        Bitmap source = null, restored = null;
        try {
            source = BitmapFactory.decodeByteArray(encoded, 0, encoded.length, options);
            if (source == null) throw new IOException("响应不是可解码图片");
            int count = segmentCount(scrambleId, chapterId, filename);
            // JM GIFs are not scrambled; retain their first frame, not shuffled strips.
            if (bounds.outMimeType != null && bounds.outMimeType.equalsIgnoreCase("image/gif")) count = 0;
            restored = restore(source, count);
            // Composite behind existing pixels in-place, without RGB565 quantization
            // or a third full-size bitmap. Pixel alpha is then known to be opaque.
            if (restored.hasAlpha()) {
                Canvas canvas = new Canvas(restored);
                canvas.drawColor(Color.WHITE, android.graphics.PorterDuff.Mode.DST_OVER);
                restored.setHasAlpha(false);
            }
            try (ByteArrayOutputStream output = new ByteArrayOutputStream(Math.max(32768, encoded.length))) {
                if (!restored.compress(Bitmap.CompressFormat.JPEG, 95, output)) throw new IOException("JPEG 编码失败");
                return output.toByteArray();
            }
        } catch (OutOfMemoryError e) {
            throw new IOException("图片超过当前可用内存，请减小并发后重试", e);
        } finally {
            if (restored != null && restored != source && !restored.isRecycled()) restored.recycle();
            if (source != null && !source.isRecycled()) source.recycle();
        }
    }

    /** Validates encoded format/length markers, dimensions and full bitmap decoding.
     * .part files are never considered. Used before resume-skipping final pages.
     */
    public static synchronized boolean valid(File file) {
        if (file == null || !file.isFile() || file.length() < 16 || file.getName().endsWith(".part")) return false;
        try {
            String lower = file.getName().toLowerCase(Locale.ROOT);
            try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
                int a = in.readUnsignedByte(), b = in.readUnsignedByte();
                if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
                    if (a != 255 || b != 216) return false;
                    in.seek(in.length() - 2);
                    if (in.readUnsignedByte() != 255 || in.readUnsignedByte() != 217) return false;
                } else if (lower.endsWith(".webp")) {
                    in.seek(0);
                    if (in.readInt() != 0x52494646) return false;
                    // RIFF length is unsigned little-endian. toUnsignedLong requires API 26.
                    long size = Integer.reverseBytes(in.readInt()) & 0xffff_ffffL;
                    if (size + 8 != in.length() || in.readInt() != 0x57454250) return false;
                } else if (lower.endsWith(".png")) {
                    in.seek(0);
                    if (in.readLong() != 0x89504e470d0a1a0aL) return false;
                    in.seek(in.length() - 12);
                    if (in.readInt() != 0 || in.readInt() != 0x49454e44 || in.readInt() != 0xae426082) return false;
                } else return false;
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            validateBounds(bounds);
            Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath());
            if (decoded == null) return false;
            boolean result = decoded.getWidth() == bounds.outWidth && decoded.getHeight() == bounds.outHeight;
            decoded.recycle();
            return result;
        } catch (Exception e) { return false; }
        catch (OutOfMemoryError e) { return false; }
    }

    private static void validateBounds(BitmapFactory.Options bounds) throws IOException {
        long pixels = (long) bounds.outWidth * bounds.outHeight;
        long limit = Math.min(32000000L, Runtime.getRuntime().maxMemory() / 16L);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || pixels > limit) throw new IOException("图片尺寸无效或过大：" + bounds.outWidth + "x" + bounds.outHeight);
    }
}
