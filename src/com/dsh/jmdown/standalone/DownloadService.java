package com.dsh.jmdown.standalone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.AtomicFile;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

public final class DownloadService extends Service {
    public static final String ACTION_CANCEL = "com.dsh.jmdown.standalone.CANCEL";
    public static final String ACTION_DOWNLOAD = "com.dsh.jmdown.standalone.DOWNLOAD";
    public static final String ACTION_SELFTEST = "com.dsh.jmdown.standalone.SELFTEST";
    private static final String CHANNEL = "jm_downloads";
    public static final String EXTRA_IDS = "ids";
    public static final String EXTRA_EXPORT_PDF = "export_pdf";
    public static final String EXTRA_FORMATS = "output_formats";
    public static final String EXTRA_OUTPUT_DIR = "output_dir";
    public static final String EXTRA_SELFTEST_FAIL = "selftest_fail";
    public static final String EXTRA_SELFTEST_STEPS = "selftest_steps";
    public static final String EXTRA_THREADS = "threads";
    private static final int NOTIFICATION_ID = 6101;
    private static final long TASK_LIMIT_MS = 7200000;
    private static JSONObject state;
    private volatile boolean destroyed;
    private long lastNotification;
    private long lastPersist;
    private FileOutputStream taskLog;
    private volatile boolean timedOut;
    private PowerManager.WakeLock wakeLock;
    private volatile Thread worker;
    private static final Object STATE_LOCK = new Object();
    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable deadline = () -> {
        this.timedOut = true;
        requestCancel("任务达到两小时时限，正在取消。");
    };

    public static boolean isRunning() {
        return RUNNING.get();
    }

    public static File getLogDir(Context context) {
        return new File(context.getFilesDir(), "tasks");
    }

    /** Both atomic-file IO and in-memory state are guarded by the same lock. */
    public static JSONObject readState(Context context) {
        synchronized (STATE_LOCK) {
            if (state == null) {
                try {
                    AtomicFile file = new AtomicFile(new File(getLogDir(context), "state.json"));
                    try (FileInputStream in = file.openRead(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                        byte[] buffer = new byte[4096];
                        int n;
                        while ((n = in.read(buffer)) != -1) {
                            out.write(buffer, 0, n);
                            if (out.size() > 65536) throw new IOException("State file too large");
                        }
                        state = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
                    }
                    if (state.optBoolean("running") && !RUNNING.get()) {
                        state.put("running", false);
                        state.put("status", "interrupted");
                        state.put("title", "上次任务因进程退出而中断，请检查文件后重试。");
                        state.put("updatedAt", System.currentTimeMillis());
                        persistLocked(context);
                    }
                } catch (Exception ignored) {
                    state = new JSONObject();
                }
            }
            try { return new JSONObject(state.toString()); }
            catch (Exception ignored) { return new JSONObject(); }
        }
    }

    private static void persistLocked(Context context) throws IOException {
        File directory = getLogDir(context);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Task directory unavailable");
        AtomicFile file = new AtomicFile(new File(directory, "state.json"));
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            out.write(state.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (IOException error) {
            if (out != null) file.failWrite(out);
            throw error;
        }
    }

    public static boolean hasStorageAccess(Context context) {
        return Build.VERSION.SDK_INT >= 30 ? Environment.isExternalStorageManager()
                : context.checkSelfPermission("android.permission.WRITE_EXTERNAL_STORAGE") == 0
                && context.checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE") == 0;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel notificationChannel = new NotificationChannel(CHANNEL, "漫画下载进度", 2);
            notificationChannel.setDescription("后台任务进度及取消操作");
            ((NotificationManager) getSystemService(NotificationManager.class)).createNotificationChannel(notificationChannel);
        }
    }

    static String requestedOutputDir(Intent intent) {
        if (!ACTION_DOWNLOAD.equals(intent.getAction()) || !intent.hasExtra(EXTRA_OUTPUT_DIR)) return "";
        String raw = intent.getStringExtra(EXTRA_OUTPUT_DIR);
        return raw == null ? null : DownloadPaths.normalizeUserPath(raw);
    }

    @Override
    public int onStartCommand(Intent intent, int i, int i2) {
        String action = intent == null ? "" : intent.getAction();
        if (ACTION_CANCEL.equals(action)) {
            if (RUNNING.get()) {
                requestCancel("用户请求取消，正在等待任务清理。");
            } else {
                stopSelfResult(i2);
            }
            return 2;
        }
        if (!ACTION_DOWNLOAD.equals(action) && !ACTION_SELFTEST.equals(action)) {
            if (!RUNNING.get()) {
                stopSelfResult(i2);
            }
            return 2;
        }
        if (!RUNNING.compareAndSet(false, true)) {
            return 2;
        }
        this.cancelled.set(false);
        this.timedOut = false;
        this.destroyed = false;
        String trim = intent.getStringExtra(EXTRA_IDS) == null ? "" : intent.getStringExtra(EXTRA_IDS).trim();
        final int max = Math.max(1, Math.min(12, intent.getIntExtra(EXTRA_THREADS, 4)));
        final int max2 = Math.max(1, Math.min(200, intent.getIntExtra(EXTRA_SELFTEST_STEPS, 12)));
        final boolean booleanExtra = intent.getBooleanExtra(EXTRA_SELFTEST_FAIL, false);
        final int formats = ACTION_DOWNLOAD.equals(action) ? OutputFormats.resolve(intent.hasExtra(EXTRA_FORMATS),
                intent.getIntExtra(EXTRA_FORMATS, 0), intent.getBooleanExtra(EXTRA_EXPORT_PDF, false)) : 0;
        final String outputDir = requestedOutputDir(intent);
        final String mode = ACTION_SELFTEST.equals(action) ? "selftest" : "download";
        try {
            beginState(mode, trim, max, formats, outputDir);
            Notification notification = notification("准备任务…");
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, 1);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            PowerManager.WakeLock newWakeLock = ((PowerManager) getSystemService("power")).newWakeLock(1, getPackageName() + ":download");
            this.wakeLock = newWakeLock;
            newWakeLock.setReferenceCounted(false);
            this.wakeLock.acquire(TASK_LIMIT_MS);
            this.main.postDelayed(this.deadline, TASK_LIMIT_MS);
            final String ids = trim;
            this.worker = new Thread(() -> execute(mode, ids, max, max2, booleanExtra, formats, outputDir), "jm-native-task");
            this.worker.start();
        } catch (Exception e) {
            finishTask("failed", "启动失败：" + errorText(e));
            cleanup();
        }
        return 2;
    }

    private void beginState(String mode, String ids, int threads, int formats, String outputDir) throws Exception {
        synchronized (STATE_LOCK) {
            File logDir = getLogDir(this);
            if (!logDir.isDirectory() && !logDir.mkdirs()) {
                throw new IOException("创建任务日志目录失败");
            }
            String format = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(new Date());
            File file = new File(logDir, format + "-" + mode + ".log");
            this.taskLog = new FileOutputStream(file, true);
            JSONObject jSONObject = new JSONObject();
            state = jSONObject;
            jSONObject.put("taskId", format);
            state.put("mode", mode);
            state.put(EXTRA_IDS, ids);
            state.put(EXTRA_THREADS, threads);
            if ("download".equals(mode)) {
                state.put(EXTRA_FORMATS, formats);
                if (outputDir != null && !outputDir.isEmpty()) {
                    state.put(EXTRA_OUTPUT_DIR, outputDir);
                }
            }
            state.put("running", true);
            state.put("status", "preparing");
            state.put("title", "准备任务…");
            state.put("done", 0);
            state.put("total", 0);
            state.put("logFile", file.getAbsolutePath());
            state.put("startedAt", System.currentTimeMillis());
            state.put("updatedAt", System.currentTimeMillis());
            persistLocked(this);
        }
    }

    private void execute(String mode, String ids, int threads, int steps, boolean failTest, int formats, String outputDir) {
        try {
            log("原生任务启动：" + mode + "；线程 " + threads);
            checkCancelled();
            if ("selftest".equals(mode)) {
                runSelftest(steps, failTest);
                checkCancelled();
                finishTask("completed", "离线自检完成");
                return;
            }
            if (!hasStorageAccess(this)) throw new IOException("请在应用中打开「存储授权」，手动允许所有文件访问后重试。");
            runDownload(ids, threads, formats, outputDir);
        } catch (Throwable error) {
            boolean wasCancelled = cancelled.get() || Thread.currentThread().isInterrupted()
                    || error instanceof CancellationException || error instanceof InterruptedException;
            finishTask(wasCancelled ? "cancelled" : "failed", wasCancelled
                    ? (timedOut ? "任务到达时限，已取消" : "任务已取消") : "任务失败：" + errorText(error));
        } finally {
            cleanup();
        }
    }

    private void runDownload(String ids, int threads, int formats, String customOutputDir) throws Exception {
        if (ids.isEmpty()) throw new IllegalArgumentException("请输入 ID 或链接");
        if (formats == 0) throw new IllegalArgumentException("请至少选择一种输出格式");
        if (customOutputDir == null) throw new IllegalArgumentException("保存目录无效，请重新选择内部存储目录");
        boolean keepImages = OutputFormats.includes(formats, OutputFormats.IMAGES);
        boolean exportPdf = OutputFormats.includes(formats, OutputFormats.PDF);
        boolean exportZip = OutputFormats.includes(formats, OutputFormats.ZIP);
        if (exportPdf) DownloadPaths.pdfDir(customOutputDir);
        if (exportZip) DownloadPaths.zipDir(customOutputDir);
        update("downloading", "正在下载", 0, 0, true);
        DownloadEngine.DownloadReport report = new DownloadEngine(getApplicationContext()).download(ids, threads,
                new DownloadEngine.Listener() {
                    @Override public void log(String text) { DownloadService.this.log(text); }
                    @Override public void progress(int done, int total, String title) {
                        update("downloading", title, done, total, false);
                    }
                    @Override public boolean cancelled() { return cancelled.get() || Thread.currentThread().isInterrupted(); }
                }, formats, customOutputDir);
        checkCancelled();
        int pdfSuccesses = 0, pdfFailures = 0, zipSuccesses = 0, zipFailures = 0;
        for (DownloadEngine.CompletedAlbum album : report.complete) {
            checkCancelled();
            boolean exportsSucceeded = true;
            if (exportPdf) {
                if (tryExport(album, false, customOutputDir)) pdfSuccesses++;
                else { pdfFailures++; exportsSucceeded = false; }
            }
            if (exportZip) {
                if (tryExport(album, true, customOutputDir)) zipSuccesses++;
                else { zipFailures++; exportsSucceeded = false; }
            }
            checkCancelled();
            if (exportsSucceeded && !album.imageFailed) {
                try {
                    if (!album.cleanStage()) log("[暂存清理未完成] " + album.name);
                } catch (IOException | SecurityException error) {
                    log("[暂存清理未完成] " + album.name + "：" + errorText(error));
                }
            } else if (album.hasStage()) {
                log("[已保留暂存] " + album.name + " · 可重试");
            }
        }
        checkCancelled();
        int successes = report.imageSuccesses + pdfSuccesses + zipSuccesses;
        boolean failed = report.incompleteAlbums > 0 || report.imageFailures > 0 || pdfFailures > 0 || zipFailures > 0;
        String status = failed ? (successes > 0 ? "partial" : "failed") : "completed";
        List<String> results = new ArrayList<>();
        if (keepImages) results.add(formatResult("原图", report.imageSuccesses, report.imageFailures));
        if (exportPdf) results.add(formatResult("PDF", pdfSuccesses, pdfFailures));
        if (exportZip) results.add(formatResult("ZIP", zipSuccesses, zipFailures));
        if (report.incompleteAlbums > 0) results.add("下载失败 " + report.incompleteAlbums + " 本");
        finishTask(status, (failed ? (successes > 0 ? "部分完成" : "任务失败") : "完成")
                + " · " + android.text.TextUtils.join(" · ", results) + (failed ? "（见日志）" : ""));
    }

    private static String formatResult(String label, int successes, int failures) {
        return label + " " + successes + " 本" + (failures > 0 ? "，失败 " + failures : "");
    }

    private boolean tryExport(DownloadEngine.CompletedAlbum album, boolean zip, String customOutputDir) throws Exception {
        checkCancelled();
        String label = zip ? "ZIP" : "PDF";
        String status = zip ? "exporting_zip" : "exporting_pdf";
        String title = "正在导出 " + label + " · " + album.name;
        int total = album.pages.size();
        update(status, title, 0, total, true);
        try {
            File output;
            if (zip) {
                File directory = DownloadPaths.zipDir(customOutputDir);
                output = ComicZip.export(directory, album.name, album.pages, cancelled::get,
                        page -> update(status, title, page, total, false), DownloadService::publishZip);
            } else {
                List<File> pdfPages = new ArrayList<>(total);
                for (ComicZip.Page page : album.pages) pdfPages.add(page.source);
                output = ComicPdf.export(DownloadPaths.pdfDir(customOutputDir), album.name, pdfPages, cancelled::get,
                        page -> update(status, title, page, total, false));
            }
            log("[" + label + "] " + total + " 页：" + output.getAbsolutePath());
            try {
                android.media.MediaScannerConnection.scanFile(this, new String[]{output.getAbsolutePath()},
                        new String[]{zip ? "application/zip" : "application/pdf"}, null);
            } catch (RuntimeException ignored) { /* The export is already on disk. */ }
            return true;
        } catch (CancellationException | InterruptedException error) {
            throw error;
        } catch (Exception error) {
            checkCancelled();
            log("[" + label + " 失败] " + album.name + "：" + errorText(error));
            return false;
        }
    }

    private static boolean publishZip(File temporary, File destination) throws IOException {
        try {
            Os.link(temporary.getAbsolutePath(), destination.getAbsolutePath());
            return true;
        } catch (ErrnoException error) {
            if (error.errno == OsConstants.EEXIST) return false;
            if (error.errno == OsConstants.EPERM || error.errno == OsConstants.EACCES
                    || error.errno == OsConstants.EOPNOTSUPP || error.errno == OsConstants.ENOSYS
                    || error.errno == OsConstants.EXDEV) {
                return ComicZip.publishReserved(temporary, destination);
            }
            throw new IOException("发布 ZIP 失败：" + destination, error);
        }
    }

    private void runSelftest(int steps, boolean failTest) throws Exception {
        File probe = new File(getCacheDir(), "native-selftest-" + System.nanoTime());
        try {
            log("离线自检：仅使用应用缓存，不联网、不读取漫画文件。");
            update("selftest", "验证任务状态与进度", 0, steps, true);
            try (FileOutputStream out = new FileOutputStream(probe)) {
                out.write("native-service-selftest".getBytes(StandardCharsets.UTF_8));
            }
            try (FileInputStream in = new FileInputStream(probe)) {
                if (in.read() != 'n') throw new IOException("Selftest cache read mismatch");
            }
            for (int i = 1; i <= steps; i++) {
                checkCancelled();
                Thread.sleep(150);
                if (failTest && i >= Math.max(1, steps / 2)) throw new IOException("Selftest injected failure");
                update("selftest", "离线自检 " + i + "/" + steps, i, steps, false);
                log("自检步骤 " + i + "/" + steps);
            }
            log("已验证缓存读写、日志与进度；可用取消按钮验证清理路径。");
        } finally {
            if (probe.exists() && !probe.delete()) log("自检缓存待系统清理：" + probe.getName());
        }
    }

    private void checkCancelled() {
        if (this.cancelled.get() || Thread.currentThread().isInterrupted()) {
            throw new CancellationException("Task cancelled");
        }
    }

    private void requestCancel(String str) {
        if (this.cancelled.compareAndSet(false, true)) {
            log(str);
            JSONObject readState = readState(this);
            update("cancelling", "正在取消，请等待清理…", readState.optInt("done"), readState.optInt("total"), true);
            Thread thread = this.worker;
            if (thread != null) {
                thread.interrupt();
            }
        }
    }

    public void log(String str) {
        if (str == null) {
            return;
        }
        if (str.length() > 8000) {
            str = str.substring(0, 8000) + "…";
        }
        synchronized (STATE_LOCK) {
            try {
                if (this.taskLog != null) {
                    this.taskLog.write((new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  " + str + "\n").getBytes(StandardCharsets.UTF_8));
                    this.taskLog.flush();
                }
                JSONObject jSONObject = state;
                if (jSONObject != null) {
                    jSONObject.put("lastLog", str);
                    state.put("updatedAt", System.currentTimeMillis());
                    long elapsedRealtime = SystemClock.elapsedRealtime();
                    if (elapsedRealtime - this.lastPersist > 500) {
                        persistLocked(this);
                        this.lastPersist = elapsedRealtime;
                    }
                }
            } catch (Exception e) {
                Log.e("JMDownload", "Task log/state write failed", e);
            }
        }
    }

    public void update(String str, String str2, int i, int i2, boolean z) {
        synchronized (STATE_LOCK) {
            JSONObject jSONObject = state;
            if (jSONObject == null || !jSONObject.optBoolean("running")) {
                return;
            }
            try {
                JSONObject jSONObject2 = state;
                if (this.cancelled.get()) {
                    str = "cancelling";
                }
                jSONObject2.put("status", str);
                state.put("title", str2 == null ? "" : str2);
                state.put("done", Math.max(0, i));
                state.put("total", Math.max(0, i2));
                state.put("updatedAt", System.currentTimeMillis());
                long elapsedRealtime = SystemClock.elapsedRealtime();
                if (z || elapsedRealtime - this.lastPersist > 500) {
                    persistLocked(this);
                    this.lastPersist = elapsedRealtime;
                }
                if (z || elapsedRealtime - this.lastNotification > 1000) {
                    if (!this.destroyed) {
                        ((NotificationManager) getSystemService(NotificationManager.class)).notify(NOTIFICATION_ID, notification(str2));
                    }
                    this.lastNotification = elapsedRealtime;
                }
            } catch (Exception e) {
                Log.e("JMDownload", "Progress publication failed", e);
            }
        }
    }

    private void finishTask(String str, String str2) {
        log(str2);
        synchronized (STATE_LOCK) {
            try {
                if (state == null) {
                    state = new JSONObject();
                }
                state.put("status", str);
                state.put("title", str2);
                state.put("running", false);
                state.put("finishedAt", System.currentTimeMillis());
                state.put("updatedAt", System.currentTimeMillis());
                persistLocked(this);
            } catch (Exception e) {
                Log.e("JMDownload", "Final task state write failed", e);
            }
        }
    }

    private Notification notification(String str) {
        boolean z = false;
        PendingIntent activity = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).addFlags(536870912), 201326592);
        PendingIntent service = PendingIntent.getService(this, 1, new Intent(this, DownloadService.class).setAction(ACTION_CANCEL), 201326592);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Notification.Builder contentTitle = builder.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("JM 下载独立版");
        if (str == null) {
            str = "后台任务进行中";
        }
        contentTitle.setContentText(str).setContentIntent(activity).setOngoing(true).setOnlyAlertOnce(true).setCategory("progress").addAction(android.R.drawable.ic_menu_close_clear_cancel, "取消", service);
        JSONObject jSONObject = state;
        int optInt = jSONObject == null ? 0 : jSONObject.optInt("total");
        int optInt2 = jSONObject == null ? 0 : jSONObject.optInt("done");
        int max = Math.max(1, optInt);
        int min = Math.min(Math.max(0, optInt2), Math.max(1, optInt));
        if (optInt <= 0) {
            z = true;
        }
        builder.setProgress(max, min, z);
        return builder.build();
    }

    private void cleanup() {
        this.main.removeCallbacks(this.deadline);
        synchronized (STATE_LOCK) {
            FileOutputStream fileOutputStream = this.taskLog;
            if (fileOutputStream != null) {
                try {
                    fileOutputStream.close();
                } catch (IOException e) {
                }
                this.taskLog = null;
            }
        }
        PowerManager.WakeLock wakeLock = this.wakeLock;
        if (wakeLock != null) {
            try {
                if (wakeLock.isHeld()) {
                    this.wakeLock.release();
                }
            } catch (RuntimeException e2) {
            }
            this.wakeLock = null;
        }
        this.main.post(() -> {
            stopForeground(1);
            stopSelf();
        });
    }

    @Override
    public void onDestroy() {
        this.destroyed = true;
        this.main.removeCallbacks(this.deadline);
        if (RUNNING.get()) {
            this.cancelled.set(true);
            Thread thread = this.worker;
            if (thread != null && thread.isAlive()) {
                thread.interrupt();
            }
            if (readState(this).optBoolean("running")) {
                finishTask("interrupted", "服务已退出；任务已中断，请检查日志。");
            }
        }
        PowerManager.WakeLock wakeLock = this.wakeLock;
        if (wakeLock != null) {
            try {
                if (wakeLock.isHeld()) {
                    this.wakeLock.release();
                }
            } catch (RuntimeException e) {
            }
            this.wakeLock = null;
        }
        if (this.worker == null || !this.worker.isAlive()) {
            RUNNING.set(false);
        } else {
            new Thread(() -> {
                try {
                    this.worker.join();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                RUNNING.set(false);
            }, "jm-task-join").start();
        }
        super.onDestroy();
    }

    private static String errorText(Throwable th) {
        String message = th.getMessage();
        return th.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }
}
