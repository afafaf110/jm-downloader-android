package com.dsh.jmdown.standalone;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.system.Os;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

public final class DownloadEngine {
    private static final AtomicBoolean ACTIVE = new AtomicBoolean(false);
    public static final String ROOT_PATH = "/storage/emulated/0/Download/JM 下载";
    private final Context context;

    public interface Listener {
        boolean cancelled();

        void log(String str);

        void progress(int i, int i2, String str);
    }

    public DownloadEngine(Context context) {
        if (context == null) {
            throw new IllegalArgumentException("Context 为空");
        }
        Context applicationContext = context.getApplicationContext();
        this.context = applicationContext != null ? applicationContext : context;
    }

    /** ids accepts numeric IDs, whitespace/Chinese or ASCII commas, /album/ID and
     * /photo/ID links. IDs are deduplicated; chapter input resolves to its album.
     * Image retries are 5 attempts (or enough to visit every configured CDN),
     * concurrency is clamped to 1..12 and bitmap restoration is memory-serialized.
     * Existing valid pages count as done. Failed pages remain missing for resume;
     * all other pages continue, then an aggregate IOException is thrown.
     */
    public void download(String ids, int threads, Listener listener) throws Exception {
        DownloadReport report = download(ids, threads, listener, OutputFormats.IMAGES);
        if (report.incompleteAlbums > 0 || report.imageFailures > 0) {
            throw new IOException("下载未全部完成；重试会跳过完整图片。详情见日志。");
        }
    }

    static final class CompletedAlbum {
        final String name;
        final List<ComicZip.Page> pages;
        private final File stage;
        final boolean imageFailed;

        CompletedAlbum(AlbumPlan album, List<ComicZip.Page> pages) {
            this.name = album.name;
            this.pages = Collections.unmodifiableList(pages);
            this.stage = album.stage;
            this.imageFailed = album.imageFailed;
        }

        boolean hasStage() {
            return stage != null && stage.exists();
        }

        boolean cleanStage() throws IOException {
            return !hasStage() || deleteStage(stage);
        }
    }

    static final class DownloadReport {
        final List<CompletedAlbum> complete = new ArrayList<>();
        int incompleteAlbums;
        int imageSuccesses;
        int imageFailures;
    }

    DownloadReport download(String ids, int threads, Listener listener, int formats) throws Exception {
        return download(ids, threads, listener, formats, null);
    }

    DownloadReport download(String ids, int threads, Listener listener, int formats, String customOutputDir) throws Exception {
        if (listener == null) throw new IllegalArgumentException("Listener 为空");
        final boolean keepImages = OutputFormats.includes(formats, OutputFormats.IMAGES);
        final boolean export = (formats & (OutputFormats.PDF | OutputFormats.ZIP)) != 0;
        if (!keepImages && !export) throw new IllegalArgumentException("请至少选择一种输出格式");
        final File root = DownloadPaths.imagesRoot(customOutputDir);
        final DownloadReport report = new DownloadReport();
        final List<String> requested = parseIds(ids);
        if (!ACTIVE.compareAndSet(false, true)) throw new IOException("已有下载任务正在运行");
        final Callbacks callbacks = new Callbacks(listener);
        final AtomicBoolean stopping = new AtomicBoolean(false);
        final JmClient client = new JmClient(new JmClient.Logger() {
            @Override public void log(String text) { callbacks.log(text); }
        }, new JmClient.Cancellation() {
            @Override public boolean cancelled() { return stopping.get() || callbacks.cancelled(); }
        });
        ExecutorService pool = null;
        List<Future<PageResult>> running = new ArrayList<Future<PageResult>>();
        Exception pendingFailure = null;
        try {
            client.checkCancelled();
            callbacks.log("[保存目录] " + root.getAbsolutePath());
            File stageRoot = export ? DownloadPaths.checkedChild(context.getFilesDir().getCanonicalFile(), "output-pages") : null;
            client.initialize();
            LinkedHashMap<String, AlbumPlan> uniqueAlbums = new LinkedHashMap<>();
            int total = 0;
            for (String requestedId : requested) {
                client.checkCancelled();
                try {
                    JSONObject album = client.album(requestedId);
                    String albumId = album.optString("id", requestedId);
                    if (!albumId.matches("[0-9]{1,12}")) throw new IOException("相册 ID 无效");
                    if (uniqueAlbums.containsKey(albumId)) continue;
                    AlbumPlan plan = planAlbum(album, albumId, root, stageRoot, keepImages, client, callbacks);
                    if (plan.pages.size() > Integer.MAX_VALUE - total) throw new IOException("图片总数超限");
                    uniqueAlbums.put(albumId, plan);
                    total += plan.pages.size();
                } catch (Exception e) {
                    client.checkCancelled();
                    report.incompleteAlbums++;
                    callbacks.log("[相册失败] " + requestedId + "：" + e);
                }
            }
            if (total == 0) return report;
            List<Page> pages = new ArrayList<>(total);
            for (AlbumPlan album : uniqueAlbums.values()) pages.addAll(album.pages);
            int concurrency = Math.max(1, Math.min(12, threads));
            callbacks.log("[下载] " + uniqueAlbums.size() + " 本，" + total + " 张，并发 " + concurrency);
            callbacks.progress(0, total, "准备下载");
            pool = Executors.newFixedThreadPool(concurrency);
            CompletionService<PageResult> completions = new ExecutorCompletionService<PageResult>(pool);
            int submitted = 0, completed = 0, succeeded = 0, failed = 0, skipped = 0;
            // At most 2*threads jobs (and therefore bounded HTTP buffers) are live.
            while (completed < pages.size()) {
                client.checkCancelled();
                while (submitted < pages.size() && running.size() < concurrency * 2) {
                    final Page page = pages.get(submitted++);
                    running.add(completions.submit(new Callable<PageResult>() {
                        @Override public PageResult call() throws Exception { return process(page, client, callbacks); }
                    }));
                }
                Future<PageResult> ready = completions.poll(200, TimeUnit.MILLISECONDS);
                if (ready == null) continue;
                running.remove(ready);
                completed++;
                try {
                    PageResult result = ready.get();
                    succeeded++;
                    if (result.skipped) skipped++;
                    if (result.imageFailure) result.page.album.imageFailed = true;
                    callbacks.progress(succeeded, total, result.page.album.title + " · " + result.page.chapterId + " · " + result.page.index);
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    client.checkCancelled();
                    failed++;
                    callbacks.log("[下载失败] " + (cause == null ? e : cause));
                }
            }
            for (AlbumPlan album : uniqueAlbums.values()) {
                client.checkCancelled();
                if (keepImages) {
                    try {
                        ensureCover(album, client);
                    } catch (Exception e) {
                        client.checkCancelled();
                        album.imageFailed = true;
                        callbacks.log("[原图封面失败] " + album.name + "：" + e);
                    }
                }
                // Collect in plan order, not in asynchronous completion order. Never
                // export an incomplete album, even if partial files exist on disk.
                boolean complete = true;
                List<ComicZip.Page> ordered = export ? new ArrayList<>(album.pages.size()) : null;
                for (Page page : album.pages) {
                    client.checkCancelled();
                    if (page.completedFile == null) {
                        complete = false;
                        break;
                    }
                    if (ordered != null) ordered.add(new ComicZip.Page(page.chapterOrder, page.completedFile));
                }
                if (!complete) {
                    report.incompleteAlbums++;
                    callbacks.log("[相册未完成] " + album.name + "；已保留完整图片供重试。");
                } else {
                    if (ordered != null) report.complete.add(new CompletedAlbum(album, ordered));
                    if (keepImages && !album.imageFailed) report.imageSuccesses++;
                }
                if (album.imageFailed) report.imageFailures++;
            }
            callbacks.log("[下载结束] 成功 " + succeeded + " 张（已有 " + skipped + "），失败 " + failed + " 张");
            callbacks.progress(succeeded, total, failed == 0 ? "下载结束" : "部分图片下载失败");
            return report;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pendingFailure = new InterruptedIOException("下载已取消");
            throw pendingFailure;
        } catch (Exception e) {
            pendingFailure = e;
            throw e;
        } finally {
            stopping.set(true);
            for (Future<PageResult> future : running) future.cancel(true);
            boolean interrupted = Thread.interrupted();
            if (pool != null) {
                pool.shutdownNow();
                // HTTP reads have finite timeouts; do not release ACTIVE until all writers exit.
                boolean terminated = false;
                while (!terminated) {
                    try { terminated = pool.awaitTermination(1, TimeUnit.SECONDS); }
                    catch (InterruptedException e) { interrupted = true; }
                }
            }
            ACTIVE.set(false);
            if (interrupted || pendingFailure instanceof InterruptedIOException) Thread.currentThread().interrupt();
        }
    }

    private AlbumPlan planAlbum(JSONObject album, String albumId, File root, File stageRoot,
                                boolean keepImages, JmClient client, Callbacks callbacks) throws Exception {
        String title = album.optString("name", albumId);
        String name = cleanTitle(title, albumId) + " [" + albumId + "]";
        File imageDirectory = DownloadPaths.checkedChild(root, name);
        File stage = stageRoot == null ? null : DownloadPaths.checkedChild(stageRoot, albumId);
        AlbumPlan plan = new AlbumPlan(albumId, title, name, keepImages, keepImages ? imageDirectory : stage, stage);
        callbacks.log("[相册] " + title + " [" + albumId + "]");
        List<JSONObject> chapters = chapters(album, albumId);
        LinkedHashSet<String> seenChapters = new LinkedHashSet<>();
        LinkedHashSet<String> seenDirectories = new LinkedHashSet<>();
        JSONArray chapterMetadata = new JSONArray();
        for (int chapterIndex = 0; chapterIndex < chapters.size(); chapterIndex++) {
            client.checkCancelled();
            JSONObject episode = chapters.get(chapterIndex);
            String chapterId = episode.optString("id", albumId);
            if (!seenChapters.add(chapterId)) continue;
            JSONObject chapter = client.chapter(chapterId);
            JSONArray images = chapter.getJSONArray("images");
            if (images.length() == 0) throw new IOException("章节无图片：" + chapterId);
            long scramble = client.scrambleId(chapterId);
            int sort = positiveInt(episode.optString("sort"), chapterIndex + 1);
            String directory = Integer.toString(sort);
            if (!seenDirectories.add(directory)) {
                directory += " [" + chapterId + "]";
                seenDirectories.add(directory);
            }
            File lookupDirectory = DownloadPaths.checkedChild(imageDirectory, directory);
            File stageDirectory = stage == null ? null : DownloadPaths.checkedChild(stage, chapterId);
            File chapterDirectory = keepImages ? lookupDirectory : stageDirectory;
            if (keepImages) {
                chapterMetadata.put(new JSONObject().put("id", chapterId)
                        .put("name", chapter.optString("name", episode.optString("name")))
                        .put("sort", sort).put("directory", directory).put("pages", images.length())
                        .put("scramble_id", scramble));
            }
            for (int page = 0; page < images.length(); page++) {
                String filename = images.optString(page, "");
                if (filename.isEmpty()) throw new IOException("章节 " + chapterId + " 第 " + (page + 1) + " 页缺少文件名");
                client.imageUrls(chapterId, filename);
                plan.pages.add(new Page(plan, chapterId, filename, scramble, page + 1, seenChapters.size(),
                        chapterDirectory, keepImages ? null : lookupDirectory, stageDirectory));
            }
            callbacks.log("[章节] " + directory + "：" + images.length() + " 张");
        }
        if (plan.pages.isEmpty()) throw new IOException("相册无图片：" + albumId);
        if (keepImages) {
            try {
                JSONObject metadata = metadata(album, plan, chapterMetadata);
                atomicWrite(new File(plan.directory, "album.json"), metadata.toString(2).getBytes(StandardCharsets.UTF_8), client);
            } catch (Exception e) {
                client.checkCancelled();
                plan.imageFailed = true;
                callbacks.log("[原图索引失败] " + plan.name + "：" + e);
            }
        }
        return plan;
    }

    private PageResult process(Page page, JmClient client, Callbacks callbacks) throws Exception {
        client.checkCancelled();
        File existing = existingPage(page.directory, page.index);
        if (existing == null && page.sharedLookup != null) {
            existing = existingPage(page.sharedLookup, page.index);
        }
        if (existing != null) {
            page.completedFile = existing;
            return new PageResult(page, true, false);
        }
        File stage = page.stagedFile();
        if (page.album.keepImages && stage != null && ImageDecoder.valid(stage)) {
            try {
                File destination = page.destination();
                atomicWrite(destination, client, output -> {
                    try (FileInputStream input = new FileInputStream(stage)) {
                        byte[] buffer = new byte[65536];
                        for (int n; (n = input.read(buffer)) != -1;) {
                            client.checkCancelled();
                            output.write(buffer, 0, n);
                        }
                    }
                });
                scan(destination);
                page.completedFile = destination;
                return new PageResult(page, true, false);
            } catch (Exception error) {
                return fallback(page, stage, client, callbacks, error, true);
            }
        }
        Exception last = null;
        int attempts = Math.max(5, client.imageDomains().size());
        for (int attempt = 0; attempt < attempts; attempt++) {
            client.checkCancelled();
            try {
                byte[] encoded = client.image(page.chapterId, page.filename, attempt);
                client.checkCancelled();
                byte[] jpeg = ImageDecoder.decode(encoded, page.scrambleId, Long.parseLong(page.chapterId), page.filename);
                encoded = null;
                client.checkCancelled();
                File destination = page.destination();
                try {
                    atomicWrite(destination, jpeg, client);
                } catch (Exception sharedError) {
                    client.checkCancelled();
                    if (!page.album.keepImages || stage == null) throw sharedError;
                    try {
                        atomicWrite(stage, jpeg, client);
                    } catch (Exception stageError) {
                        stageError.addSuppressed(sharedError);
                        throw stageError;
                    }
                    return fallback(page, stage, client, callbacks, sharedError, false);
                }
                if (page.album.keepImages) scan(destination);
                page.completedFile = destination;
                return new PageResult(page, false, false);
            } catch (Exception e) {
                client.checkCancelled();
                last = e;
                if (attempt + 1 < attempts) {
                    callbacks.log("[重试 " + (attempt + 1) + "/" + attempts + "] " + page.chapterId + "/" + page.filename + "：" + e.getMessage());
                    client.backoff(Math.min(5000L, 400L << Math.min(attempt, 4)));
                }
            }
        }
        throw new IOException(page.chapterId + "/" + page.filename + " 重试耗尽", last);
    }

    private static PageResult fallback(Page page, File stage, JmClient client, Callbacks callbacks,
                                       Exception error, boolean reused) throws InterruptedIOException {
        client.checkCancelled();
        callbacks.log("[原图保存失败，改用暂存导出] " + page.chapterId + "/" + page.index + "：" + error);
        page.completedFile = stage;
        return new PageResult(page, reused, true);
    }

    private static File existingPage(File directory, int index) {
        String name = String.format(Locale.ROOT, "%05d", index);
        for (String extension : new String[]{".jpg", ".webp", ".jpeg", ".png"}) {
            File file = DownloadPaths.checkedChild(directory, name + extension);
            if (ImageDecoder.valid(file)) return file;
        }
        return null;
    }

    private static boolean deleteStage(File file) throws IOException {
        // Leave any unexpected symbolic link alone, including linked ancestors.
        if (!file.getAbsoluteFile().equals(file.getCanonicalFile())) return false;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) return false;
            for (File child : children) if (!deleteStage(child)) return false;
        }
        return file.delete() || !file.exists();
    }

    private void ensureCover(AlbumPlan album, JmClient client) throws Exception {
        File cover = DownloadPaths.checkedChild(album.directory, "cover.jpg");
        if (ImageDecoder.valid(cover)) return;
        File first = album.pages.get(0).completedFile;
        if (first == null) return; // failed first page: let resume fill it in
        android.graphics.Bitmap image = null;
        android.graphics.Bitmap resized = null;
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(first.getAbsolutePath(), bounds);
            android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= 800) sample *= 2;
            options.inSampleSize = sample;
            image = android.graphics.BitmapFactory.decodeFile(first.getAbsolutePath(), options);
            if (image == null) throw new IOException("封面解码失败");
            resized = image.getWidth() > 800 ? android.graphics.Bitmap.createScaledBitmap(image, 800, Math.max(1, (int) ((long) image.getHeight() * 800 / image.getWidth())), true) : image;
            try (java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
                if (!resized.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, output)) throw new IOException("封面编码失败");
                atomicWrite(cover, output.toByteArray(), client);
            }
            scan(cover);
        } finally {
            if (resized != null && resized != image) resized.recycle();
            if (image != null) image.recycle();
        }
    }

    /** Same-directory temp + fsync + POSIX rename. Existing final files survive
     * network/encoding/storage failures. Cancellation removes only our own temp.
     */
    private static void atomicWrite(File destination, byte[] data, JmClient client) throws Exception {
        atomicWrite(destination, client, output -> {
            for (int offset = 0; offset < data.length;) {
                client.checkCancelled();
                int count = Math.min(65536, data.length - offset);
                output.write(data, offset, count);
                offset += count;
            }
        });
    }

    private interface FileWriter {
        void write(FileOutputStream output) throws IOException;
    }

    private static void atomicWrite(File destination, JmClient client, FileWriter writer) throws Exception {
        File parent = destination.getParentFile();
        DownloadPaths.checkedChild(parent, destination.getName());
        ensureDirectory(parent);
        File temporary = File.createTempFile(".jm-image-", ".part", parent);
        try {
            client.checkCancelled();
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                writer.write(output);
                output.flush();
                output.getFD().sync();
            }
            client.checkCancelled();
            DownloadPaths.checkedChild(parent, destination.getName());
            Os.rename(temporary.getAbsolutePath(), destination.getAbsolutePath());
        } finally { if (temporary.exists()) temporary.delete(); }
    }

    private static JSONObject metadata(JSONObject jSONObject, AlbumPlan albumPlan, JSONArray jSONArray) throws Exception {
        JSONObject jSONObject2 = new JSONObject();
        jSONObject2.put("id", albumPlan.id).put("name", albumPlan.title).put("author", array(jSONObject.opt("author"))).put("tags", array(jSONObject.opt("tags"))).put("works", array(jSONObject.opt("works"))).put("actors", array(jSONObject.opt("actors"))).put("description", jSONObject.optString("description", "")).put("likes", jSONObject.opt("likes")).put("views", jSONObject.opt("total_views")).put("comments", jSONObject.opt("comment_total")).put("total_photos", albumPlan.pages.size()).put("addtime", jSONObject.opt("addtime")).put("chapters", jSONArray).put("image_format", "JPEG").put("source", "JM native Android");
        return jSONObject2;
    }

    private static JSONArray array(Object obj) {
        if (obj instanceof JSONArray) {
            return (JSONArray) obj;
        }
        JSONArray jSONArray = new JSONArray();
        if (obj instanceof String) {
            for (String str : ((String) obj).split("[,\\s]+")) {
                if (!str.isEmpty()) {
                    jSONArray.put(str);
                }
            }
        }
        return jSONArray;
    }

    private static List<JSONObject> chapters(JSONObject jSONObject, String str) throws Exception {
        ArrayList<JSONObject> arrayList = new ArrayList<>();
        JSONArray optJSONArray = jSONObject.optJSONArray("series");
        if (optJSONArray != null) {
            for (int i = 0; i < optJSONArray.length(); i++) {
                JSONObject optJSONObject = optJSONArray.optJSONObject(i);
                if (optJSONObject != null && optJSONObject.optString("id").matches("[0-9]{1,12}")) {
                    arrayList.add(optJSONObject);
                }
            }
        }
        if (arrayList.isEmpty()) {
            arrayList.add(new JSONObject().put("id", str).put("sort", 1).put("name", jSONObject.optString("name")));
        }
        Collections.sort(arrayList, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject jSONObject2, JSONObject jSONObject3) {
                return Integer.compare(DownloadEngine.positiveInt(jSONObject2.optString("sort"), 1), DownloadEngine.positiveInt(jSONObject3.optString("sort"), 1));
            }
        });
        return arrayList;
    }

    public static int positiveInt(String str, int i) {
        try {
            int parseInt = Integer.parseInt(str);
            return parseInt > 0 ? parseInt : i;
        } catch (Exception e) {
            return i;
        }
    }

    private static void ensureDirectory(File file) throws IOException {
        if (file == null || (!file.isDirectory() && !file.mkdirs() && !file.isDirectory())) {
            throw new IOException("创建目录失败：" + String.valueOf(file));
        }
    }

    private static String cleanTitle(String str, String str2) {
        String trim = str == null ? "" : str.replaceAll("[/\\\\:*?\"<>|\\p{Cntrl}]", "｜").replaceAll("\\s+", " ").trim();
        StringBuilder sb = new StringBuilder();
        int i = 0;
        int i2 = 0;
        int i3 = 0;
        while (i < trim.length() && i2 < 60) {
            int codePointAt = trim.codePointAt(i);
            String str3 = new String(Character.toChars(codePointAt));
            i3 += str3.getBytes(StandardCharsets.UTF_8).length;
            if (i3 > 180) {
                break;
            }
            sb.append(str3);
            i2++;
            i += Character.charCount(codePointAt);
        }
        String trim2 = sb.toString().trim();
        return (trim2.isEmpty() || trim2.equals(".") || trim2.equals("..")) ? str2 : trim2;
    }

    public static List<String> parseIds(String str) throws IOException {
        return new ArrayList<>(new LinkedHashSet<>(parsePreviewIds(str)));
    }

    // Preview preserves input order and multiplicity. Downloads use parseIds above.
    static List<String> parsePreviewIds(String str) throws IOException {
        if (str == null || str.trim().isEmpty()) {
            throw new IOException("请填写 JM ID");
        }
        List<String> ids = new ArrayList<>();
        Pattern link = Pattern.compile("https?://[^/?#\\s]+/(?:album|photo)/([0-9]{1,12})(?:[/?#].*)?", Pattern.CASE_INSENSITIVE);
        for (String str2 : str.split("[,，;；\\s\\p{Z}]+")) {
            if (str2.isEmpty()) continue;
            Matcher matcher = link.matcher(str2);
            if (!str2.matches("[0-9]{1,12}")) {
                if (!matcher.matches()) {
                    throw new IOException("无效 ID 或链接：" + str2);
                }
                str2 = matcher.group(1);
            }
            if (Long.parseLong(str2) <= 0) {
                throw new IOException("ID 须大于 0");
            }
            ids.add(Long.toString(Long.parseLong(str2)));
        }
        if (ids.isEmpty()) {
            throw new IOException("未找到 JM ID");
        }
        return ids;
    }

    private void scan(File file) {
        try {
            MediaScannerConnection.scanFile(this.context, new String[]{file.getAbsolutePath()}, new String[]{"image/jpeg"}, null);
        } catch (RuntimeException e) {
        }
    }

    private static final class AlbumPlan {
        final File directory;
        final String id;
        final List<Page> pages = new ArrayList<>();
        final String title;
        final String name;
        final boolean keepImages;
        final File stage;
        boolean imageFailed;

        AlbumPlan(String id, String title, String name, boolean keepImages, File directory, File stage) {
            this.id = id;
            this.title = title;
            this.name = name;
            this.keepImages = keepImages;
            this.directory = directory;
            this.stage = stage;
        }
    }

    private static final class Page {
        File completedFile; // Published through Future.get() before output collection.
        final AlbumPlan album;
        final String chapterId;
        final File directory;
        final File sharedLookup;
        final File stageDirectory;
        final String filename;
        final int index;
        final int chapterOrder;
        final long scrambleId;

        Page(AlbumPlan album, String chapterId, String filename, long scrambleId, int index,
             int chapterOrder, File directory, File sharedLookup, File stageDirectory) {
            this.album = album;
            this.chapterId = chapterId;
            this.filename = filename;
            this.scrambleId = scrambleId;
            this.index = index;
            this.chapterOrder = chapterOrder;
            this.directory = directory;
            this.sharedLookup = sharedLookup;
            this.stageDirectory = stageDirectory;
        }

        File destination() {
            return new File(directory, String.format(Locale.ROOT, "%05d.jpg", index));
        }

        File stagedFile() {
            return stageDirectory == null ? null : DownloadPaths.checkedChild(stageDirectory, String.format(Locale.ROOT, "%05d.jpg", index));
        }
    }

    private static final class PageResult {
        final Page page;
        final boolean skipped;
        final boolean imageFailure;

        PageResult(Page page, boolean skipped, boolean imageFailure) {
            this.page = page;
            this.skipped = skipped;
            this.imageFailure = imageFailure;
        }
    }

    private static final class Callbacks {
        final Listener listener;

        Callbacks(Listener listener) {
            this.listener = listener;
        }

        synchronized void log(String str) {
            this.listener.log(str);
        }

        synchronized void progress(int i, int i2, String str) {
            this.listener.progress(i, i2, str);
        }

        synchronized boolean cancelled() {
            return this.listener.cancelled();
        }
    }
}
