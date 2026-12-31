package com.dsh.jmdown.standalone;

import android.app.Activity;
import android.app.Dialog;
import android.app.Instrumentation;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONObject;
import java.util.zip.ZipFile;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** QA only. Launch MainActivity externally once the monitor is ready. No network or downloads. */
public final class ComponentSmoke extends Instrumentation {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final CountDownLatch release = new CountDownLatch(1);
    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch cancelled = new CountDownLatch(1);
    private final AlbumInfo album = AlbumInfo.from("41", null);
    private Activity activity;
    private Dialog dialog;
    private ImageView preview;
    private Bitmap thumb, large;
    private SearchDialog search;
    private boolean testIme, searchOnly;
    private final CountDownLatch detailClosed = new CountDownLatch(1);
    private final CountDownLatch searchClosed = new CountDownLatch(1);
    private final CountDownLatch destroyed = new CountDownLatch(1);

    @Override public void callActivityOnDestroy(Activity target) {
        super.callActivityOnDestroy(target);
        if (target == activity) destroyed.countDown();
    }

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        testIme = args != null && "true".equals(args.getString("ime"));
        searchOnly = args != null && "true".equals(args.getString("searchOnly"));
        start();
    }

    private static void check(boolean ok, String test) {
        if (!ok) throw new AssertionError(test);
    }

    private void onUi(Runnable test) throws Exception {
        FutureTask<Void> task = new FutureTask<>(test, null);
        runOnMainSync(task);
        task.get();
    }

    private static <T> T find(View v, Class<T> type) {
        if (type.isInstance(v)) return type.cast(v);
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                T found = find(group.getChildAt(i), type);
                if (found != null) return found;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Object owner, String name) {
        try {
            Class<?> type = owner instanceof Class ? (Class<?>) owner : owner.getClass();
            Field f = type.getDeclaredField(name);
            f.setAccessible(true);
            return (T) f.get(owner instanceof Class ? null : owner);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private View control(String name) { return field(activity, name); }

    private static View named(View v, String name) {
        if (name.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())
                || (v instanceof TextView && name.contentEquals(((TextView) v).getText()))) return v;
        if (v instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) v;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View found = named(parent.getChildAt(i), name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private UiKit.AnimatedBottomSheet sheet() {
        List<Dialog> dialogs = field(activity, "dialogs");
        return (UiKit.AnimatedBottomSheet) dialogs.get(dialogs.size() - 1);
    }

    private void clickTool(String label) {
        named(activity.getWindow().getDecorView(), "更多工具").performClick();
        View tile = named(sheet().getWindow().getDecorView(), label);
        while (!tile.isClickable()) tile = (View) tile.getParent();
        check(tile.performClick(), label);
    }

    private void waitForHistory() throws Exception {
        ExecutorService history = field(activity, "io");
        history.submit(() -> {}).get(3, TimeUnit.SECONDS);
        waitForIdleSync();
    }

    private void historyAndPermissions() throws Exception {
        String filename = new File(DownloadService.readState(activity).getString("logFile")).getName();
        onUi(() -> clickTool("历史日志"));
        waitForHistory();
        onUi(() -> {
            View log = named(sheet().getWindow().getDecorView(), filename);
            check(log != null, "history entry");
            while (!log.isClickable()) log = (View) log.getParent();
            check(log.performClick(), "open history");
        });
        waitForHistory();
        onUi(() -> {
            check(named(sheet().getWindow().getDecorView(), filename) != null, "log title");
            sheet().dismissImmediately();
            control("startButton").performClick();
            check(named(sheet().getWindow().getDecorView(), "请先授权存储访问") != null
                    && !DownloadService.isRunning(), "download blocked without storage");
            sheet().dismissImmediately();
        });
    }

    private void controls() {
        EditText ids = field(activity, "idsInput");
        MainActivity host = (MainActivity) activity;
        check(host.applyClip(ClipData.newPlainText("fixture", " 41\n42 "))
                && "41\n42".contentEquals(ids.getText()) && ids.getSelectionStart() == 5, "paste");
        check(!host.applyClip(null) && !host.applyClip(ClipData.newPlainText("empty", "  "))
                && ids.length() == 5, "ignore empty clipboard");
        control("clearInputChip").performClick();
        check(ids.length() == 0, "clear");
        ids.setText("42");
        SharedPreferences prefs = activity.getSharedPreferences("native-ui", 0);
        for (int mask = 0; mask <= 7; mask++) {
            ((CheckBox) control("imagesFormat")).setChecked((mask & 1) != 0);
            ((CheckBox) control("pdfFormat")).setChecked((mask & 2) != 0);
            ((CheckBox) control("zipFormat")).setChecked((mask & 4) != 0);
            check(control("startButton").isEnabled() == (mask != 0), "format gating " + mask);
            if (mask != 0) check(OutputFormats.resolve(true,
                    prefs.getInt(DownloadService.EXTRA_FORMATS, 0), false) == mask, "formats " + mask);
        }
        View log = control("logContainer");
        control("logToggleRow").performClick();
        UiKit.cancelHeightAnimation(log);
        check(log.getLayoutParams().height == -2 && log.getAlpha() == 1f, "interrupted log expansion");
        control("logToggleRow").performClick();
        UiKit.finishHeightAnimation(log);
        check(log.getVisibility() == View.GONE, "log collapse");
    }

    // V2.2 uses an inline ruler. Exercise every step and wait off-main for its debounced save.
    private void threadControls() throws Exception {
        SharedPreferences prefs = activity.getSharedPreferences("native-ui", 0);
        onUi(() -> check(control("threadChip").performClick(), "expand threads"));
        for (int n = 1; n <= 12; n++) {
            final int value = n;
            onUi(() -> {
                View ruler = control("threadRuler");
                Bundle args = new Bundle();
                args.putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value);
                check(ruler.isEnabled() && ruler.performAccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), args)
                        && (value + " 线程").contentEquals(((TextView) control("threadChipText")).getText()),
                        "select threads " + value);
            });
            long until = SystemClock.elapsedRealtime() + 2000;
            while (!Integer.toString(n).equals(prefs.getString(DownloadService.EXTRA_THREADS, ""))
                    && SystemClock.elapsedRealtime() < until) SystemClock.sleep(20);
            check(Integer.toString(n).equals(prefs.getString(DownloadService.EXTRA_THREADS, "")), "threads " + n);
        }
        onUi(() -> check(control("threadChip").performClick() && !control("threadRuler").isEnabled(), "collapse threads"));
    }

    private void offlineService() throws Exception {
        String priorTask = DownloadService.readState(activity).optString("taskId");
        onUi(() -> {
            named(activity.getWindow().getDecorView(), "更多工具").performClick();
            View tools = sheet().getWindow().getDecorView();
            for (String label : Arrays.asList("存储权限", "通知权限", "下载保存位置", "离线自检", "历史日志"))
                check(named(tools, label) != null, "tool " + label);
            View tile = named(tools, "离线自检");
            while (!tile.isClickable()) tile = (View) tile.getParent();
            check(tile.performClick(), "start self-test");
        });
        long until = SystemClock.elapsedRealtime() + 4000;
        while (SystemClock.elapsedRealtime() < until && (priorTask.equals(DownloadService.readState(activity).optString("taskId"))
                || DownloadService.readState(activity).optInt("done") < 2))
            SystemClock.sleep(40);
        check(DownloadService.isRunning() && DownloadService.readState(activity).optInt("threads") == 12,
                "offline progress and thread dispatch " + DownloadService.readState(activity));
        onUi(() -> ((MainActivity) activity).refreshState());
        SystemClock.sleep(400);
        onUi(() -> {
            check(control("progressPercent").getVisibility() == View.VISIBLE, "percentage visible");
            check(control("clearInputChip").getVisibility() == View.VISIBLE, "rapid clear and refill");
            check(!control("startButton").isEnabled() && !control("idsInput").isEnabled(), "busy lock");
            control("logToggleRow").performClick();
            check(control("cancelButton").isShown() && control("cancelButton").performClick(), "cancel click");
        });
        until = SystemClock.elapsedRealtime() + 4000;
        while (DownloadService.isRunning() && SystemClock.elapsedRealtime() < until) SystemClock.sleep(40);
        check(!DownloadService.isRunning() && "cancelled".equals(DownloadService.readState(activity).optString("status")),
                "cancelled state");
        SystemClock.sleep(1000);
        onUi(() -> {
            check(control("startButton").isEnabled() && control("idsInput").isEnabled(), "unlock after cancel");
            check(control("logContainer").getHeight() > 0 && control("logContainer").getLayoutParams().height == -2,
                    "log refresh after cancel");
        });
    }

    private void searchFilters() {
        View root = search.getWindow().getDecorView();
        EditText main = find(root, EditText.class);
        check(main != null && (main.getImeOptions() & android.view.inputmethod.EditorInfo.IME_MASK_ACTION)
                == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH, "main search editor first");
        View panel = field(search, "tagWorkbench");
        check(panel.getVisibility() == View.GONE, "workbench initially collapsed");
        check(named(root, "展开标签筛选，已选 0 项").performClick(), "open filters");
        UiKit.finishHeightAnimation(panel);
        View chip = named(root, "标签 純愛，点按设为必含");
        check(chip.performClick() && named(root, "必含标签 純愛，再点设为禁用") == chip, "include");
        check(chip.performClick() && named(root, "禁用标签 純愛，再点取消") == chip, "exclude");
        check(chip.performClick() && named(root, "标签 純愛，点按设为必含") == chip, "neutral");
        EditText tag = find(panel, EditText.class);
        tag.setText("－自定义");
        tag.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        check(tag.length() == 0 && named(root, "移除禁用标签 自定义").performClick(), "custom exclusion");
        check(field(search, "submitted") == null, "draft does not submit");
        check(named(root, "收起面板").performClick(), "collapse filters");
        UiKit.finishHeightAnimation(panel);
        check(panel.getVisibility() == View.GONE, "workbench collapsed");
    }

    static void searchData() throws Exception {
        JmSearchSpec.Query query = new JmSearchSpec.Query("Sketch", JmSearchSpec.Scope.AUTHOR,
                Collections.singletonList("A"), Collections.singletonList("B"),
                JmSearchSpec.Sort.VIEWS, JmSearchSpec.TimeRange.WEEK);
        List<SearchHistoryStore.Entry> entries = SearchHistoryStore.prepend(Collections.emptyList(), query, 1);
        entries = SearchHistoryStore.parseEntries(SearchHistoryStore.serializeEntries(entries));
        check(entries.size() == 1 && entries.get(0).query.requestKey().equals(query.requestKey()),
                "history restores scope, tags, sort and time");
        entries = SearchHistoryStore.parseEntries("[{\"keyword\":\"old\"}]");
        check(entries.size() == 1 && entries.get(0).query.sort == JmSearchSpec.Sort.LATEST
                && entries.get(0).query.timeRange == JmSearchSpec.TimeRange.ALL, "legacy history");
        JSONObject payload = new JSONObject("{\"total\":\"25\",\"content\":["
                + "{\"id\":\"001\",\"name\":\"First\",\"author\":[\"A\",\"B\"]},"
                + "{\"id\":1,\"name\":\"Duplicate\"},null,{\"id\":2,\"title\":\"Second\"}]}");
        JmClient.SearchPage page = JmClient.parseSearchPage(payload, 1, false);
        check(page.rawCount == 4 && page.total == 25 && page.hits.size() == 2, "search page deduplication");
        check(page.hits.get(0).author.equals("A · B") && page.hits.get(1).title.equals("Second"),
                "search metadata fallback");
    }

    // Exercise adapter reuse synchronously, without attaching synthetic hits or fetching covers.
    private void recycledResults() {
        ListView list = field(search, "scroll");
        ListAdapter adapter = field(search, "adapter");
        List<JmClient.SearchHit> hits = field(search, "hits");
        Set<String> selected = field(search, "selectedIds");
        hits.add(new JmClient.SearchHit("1", "First", "Author", "Group", "Sub", "2026-01-01"));
        hits.add(new JmClient.SearchHit("2", "Second", ""));
        selected.add("1");
        try {
            View row = adapter.getView(0, null, list);
            check(find(row, CheckBox.class).isChecked() && named(row, "Group") != null, "first result");
            check(adapter.getView(1, row, list) == row, "reuse card");
            check(!find(row, CheckBox.class).isChecked() && named(row, "Group") == null
                    && named(row, "立即下载 Second") != null, "reset metadata and actions");
            adapter.getView(0, row, list);
            check(find(row, CheckBox.class).isChecked() && selected.equals(Collections.singleton("1")),
                    "selection follows the ID");
        } finally {
            hits.clear();
            selected.clear();
        }
    }

    private void awaitPosition(ListView list, int position, boolean scrollForward) throws Exception {
        CountDownLatch laidOut = new CountDownLatch(1);
        int[] range = new int[2];
        onUi(() -> list.postOnAnimation(new Runnable() {
            @Override public void run() {
                range[0] = list.getFirstVisiblePosition();
                range[1] = list.getLastVisiblePosition();
                if (range[0] <= position && range[1] >= position) {
                    laidOut.countDown();
                } else if (list.isAttachedToWindow()) {
                    if (scrollForward && range[1] < position) list.scrollListBy(list.getHeight() / 2);
                    list.postOnAnimation(this);
                }
            }
        }));
        boolean reached = laidOut.await(6, TimeUnit.SECONDS);
        check(reached, "expected position " + position + " in visible range " + Arrays.toString(range));
    }

    private void searchScroll() throws Exception {
        ListView list = field(search, "scroll");
        onUi(() -> {
            List<JmClient.SearchHit> hits = field(search, "hits");
            Set<String> loaded = field(search, "loadedIds");
            android.util.LruCache<String, Bitmap> covers = field(search, "covers");
            Bitmap placeholder = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
            for (int i = 1; i <= 48; i++) {
                String id = Integer.toString(i);
                hits.add(new JmClient.SearchHit(id, "Item " + id, "Author " + id));
                loaded.add(id);
                covers.put(id, placeholder);
            }
            BaseAdapter adapter = field(search, "adapter");
            adapter.notifyDataSetChanged();
            list.setSelection(1); // position 0 is the filter header
        });
        awaitPosition(list, 1, false);
        onUi(() -> {
            check(list.getChildCount() < 48, "offscreen cards not attached");
            CheckBox item = (CheckBox) named(list, "选择下载 Item 1");
            item.performClick();
            Set<String> selected = field(search, "selectedIds");
            check(item.isChecked() && selected.equals(Collections.singleton("1")), "select first item");
        });
        awaitPosition(list, 30, true);
        onUi(() -> {
            CheckBox item = (CheckBox) named(list, "选择下载 Item 30");
            check(item != null && !item.isChecked() && named(list, "选择下载 Item 1") == null,
                    "scroll rebind and selection isolation");
            item.performClick();
            check(item.isChecked(), "select another item");
            View top = named(search.getWindow().getDecorView(), "回顶部");
            check(top.isShown() && top.performClick(), "back to top");
        });
        awaitPosition(list, 0, false);
        onUi(() -> list.setSelection(1));
        awaitPosition(list, 1, false);
        onUi(() -> {
            Set<String> selected = field(search, "selectedIds");
            check(((CheckBox) named(list, "选择下载 Item 1")).isChecked()
                    && selected.size() == 2 && selected.contains("30"), "restore offscreen selection");
        });
    }

    private void keyboard(Bundle report) throws Exception {
        int[] heights = new int[2];
        SystemClock.sleep(500);
        onUi(() -> {
            View root = search.getWindow().getDecorView();
            EditText input = find(root, EditText.class);
            heights[0] = root.findViewById(android.R.id.content).getHeight();
            check(input.requestFocus(), "focus search");
            activity.getSystemService(InputMethodManager.class).showSoftInput(input, 0);
        });
        SystemClock.sleep(1000);
        onUi(() -> {
            View root = search.getWindow().getDecorView();
            heights[1] = root.findViewById(android.R.id.content).getHeight();
            activity.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
        });
        report.putString("keyboard", heights[0] + " -> " + heights[1]);
        check(heights[1] > 0 && heights[1] < heights[0], "keyboard resize");
    }

    private static void expectInvalid(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("invalid path accepted");
    }

    static void downloadPaths() throws Exception {
        File root = Environment.getExternalStorageDirectory().getCanonicalFile();
        File defaults = new File(root, "Download/JM 下载");
        File custom = new File(root, "Documents/路径测试");
        check(defaults.equals(DownloadPaths.imagesRoot("")), "default images");
        check(new File(defaults, "JM PDF").equals(DownloadPaths.pdfDir("")), "default PDF");
        check(new File(defaults, "JM ZIP").equals(DownloadPaths.zipDir("")), "default ZIP");
        for (String path : Arrays.asList("Documents/路径测试", "/sdcard/Documents/路径测试",
                "/storage/emulated/0/Documents/路径测试", custom.getPath())) {
            check(custom.equals(DownloadPaths.imagesRoot(path)), "custom images");
            check(new File(custom, "JM PDF").equals(DownloadPaths.pdfDir(path)), "custom PDF");
            check(new File(custom, "JM ZIP").equals(DownloadPaths.zipDir(path)), "custom ZIP");
        }
        String segment = new String(new char[85]).replace('\0', '界');
        check(DownloadPaths.normalizeUserPath(segment) != null, "255-byte segment");
        StringBuilder longPath = new StringBuilder();
        for (int index = 0; index < 16; index++) longPath.append(segment).append('/');
        for (String path : Arrays.asList("../outside", "dir/./child", "/sdcard2/test", "/data/local/tmp",
                "bad:name", "\tDownload", "Download\n", "\0", "   ", segment + "a", longPath.toString())) {
            check(DownloadPaths.normalizeUserPath(path) == null, "invalid input");
            expectInvalid(() -> DownloadPaths.imagesRoot(path));
            expectInvalid(() -> DownloadPaths.pdfDir(path));
            expectInvalid(() -> DownloadPaths.zipDir(path));
        }
        for (String child : Arrays.asList("..", "../sibling", "sub/dir", "sub\\dir", segment + "a")) {
            expectInvalid(() -> DownloadPaths.checkedChild(custom, child));
        }
        String tree = "content://com.android.externalstorage.documents/tree/";
        String primary = tree + "primary%3ADocuments%2F" + Uri.encode("路径测试");
        String home = tree + "home%3A" + Uri.encode("路径测试");
        check(custom.equals(new File(DownloadPaths.resolveTreeUri(Uri.parse(primary)))), "primary tree");
        check(custom.equals(new File(DownloadPaths.resolveTreeUri(Uri.parse(home)))), "home tree");
        check(root.equals(new File(DownloadPaths.resolveTreeUri(Uri.parse(tree + "primary%3A")))), "root tree");
        for (String uri : Arrays.asList(primary.replace("content:", "file:"), primary.replace("com.", "%63om."),
                primary.replace("/tree/", "/document/"), primary + "/document/primary%3Aother", primary + "?x",
                primary + "#x", tree, tree + "ABCD%3Atest", tree + "primary%3A%2Fsdcard%2Fx",
                tree + "home%3A..%2Fx", tree + "primary%3A%5Cx", tree + "primary%3A%20x",
                tree + "primary%3Ax%2F%2Fy", tree + "home%3Ax%2F",
                tree + "primary%3Ax%0A", tree + "primary%3A%FF", tree + "primary%3A" + Uri.encode(segment + "a"))) {
            check(DownloadPaths.resolveTreeUri(Uri.parse(uri)) == null, "invalid tree: " + uri);
        }
        Intent request = new Intent(DownloadService.ACTION_DOWNLOAD);
        String key = DownloadService.EXTRA_OUTPUT_DIR;
        check("".equals(DownloadService.requestedOutputDir(request)), "no directory extra");
        check("".equals(DownloadService.requestedOutputDir(request.putExtra(key, ""))), "explicit default");
        check(DownloadService.requestedOutputDir(request.putExtra(key, (String) null)) == null, "null extra");
        check(DownloadService.requestedOutputDir(request.putExtra(key, "../bad")) == null, "invalid extra");
        check(DownloadService.requestedOutputDir(request.putExtra(key, longPath.toString())) == null, "long extra");
        check(custom.equals(new File(DownloadService.requestedOutputDir(request.putExtra(key, "Documents/路径测试")))),
                "custom directory extra");
    }

    private void offlineFiles() throws Exception {
        downloadPaths();
        File cache = activity.getCacheDir().getCanonicalFile();
        File link = new File(cache, "qa-link-" + System.nanoTime());
        android.system.Os.symlink(cache.getPath(), link.getPath());
        try {
            expectInvalid(() -> DownloadPaths.checkedChild(cache, link.getName()));
            expectInvalid(() -> DownloadPaths.checkedChild(link, "chapter"));
        } finally {
            check(link.delete(), "cleanup directory link");
        }
        String input = "0041，https://example.org/album/42?x=1\nhttps://example.org/photo/41/";
        check(DownloadEngine.parsePreviewIds(input).equals(Arrays.asList("41","42","41")), "preview order");
        check(DownloadEngine.parseIds(input).equals(Arrays.asList("41","42")), "download deduplication");
        File dir = activity.getCacheDir();
        File page = File.createTempFile("test", ".jpg", dir);
        try (FileOutputStream stream = new FileOutputStream(page)) {
            check(thumb.compress(Bitmap.CompressFormat.JPEG, 90, stream), "JPEG");
        }
        File pdf = ComicPdf.export(dir, "qa", Arrays.asList(page, page), () -> false, i -> {});
        try (PdfRenderer renderer = new PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY))) {
            check(renderer.getPageCount() == 2, "PDF");
        }
        File zip = ComicZip.export(dir, "qa", Arrays.asList(new ComicZip.Page(1, page), new ComicZip.Page(2, page)),
                () -> false, i -> {}, ComicZip::publishReserved);
        try (ZipFile archive = new ZipFile(zip)) { check(archive.size() == 2, "ZIP"); }
        check(pdf.delete() && zip.delete() && page.delete(), "fixture cleanup");
    }

    private void pauseAndResume() {
        named(activity.getWindow().getDecorView(), "搜索作品").performClick();
        SearchDialog open = field(activity, "searchDialog");
        check(open.isShowing() && (open.getWindow().getAttributes().softInputMode
                & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST) == WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
                "search keyboard mode");
        UiKit.PulsingDotView dot = field(activity, "pulsingDot");
        dot.setState(0xff00ff00, true);
        control("logToggleRow").performClick();
        BatchCoverList list = field(activity, "batchResults");
        list.bind(AlbumBatchPreview.resolve(Collections.singletonList("41"), id -> album, i -> {}).rows, a -> {}, () -> {});
        list.setAllSelected(false);
        callActivityOnPause(activity);
        check(!open.isShowing() && field(activity, "searchDialog") == null, "search paused");
        check(field(dot, "animator") == null && field(activity, "progressAnimator") == null, "pulse paused");
        check(((Map<?,?>) field(UiKit.class, "HEIGHT_ANIMATORS")).isEmpty()
                && ((Map<?,?>) field(UiKit.class, "SELECTION_ANIMATORS")).isEmpty(), "animation cleanup");
        list.clear();
        callActivityOnResume(activity);
        dot.stopPulse();
    }

    private void selectionAndCover() {
        AlbumBatchPreview.Result data = AlbumBatchPreview.resolve(Arrays.asList("1","2","3","4"),
                id -> id.equals("4") ? null : id.equals("2") ? AlbumInfo.from("42", null) : album, i -> {});
        BatchCoverList list = new BatchCoverList(activity, 0, 0, 0, 0);
        int[] changes = {0};
        list.bind(data.rows, ignored -> {}, () -> changes[0]++);
        CheckBox first = find(list.getChildAt(0), CheckBox.class);
        CheckBox last = find(list.getChildAt(2), CheckBox.class);
        check(list.availableCount() == 2 && find(list.getChildAt(3), CheckBox.class) == null, "failed row");
        last.performClick();
        check(!first.isChecked() && changes[0] == 2 && list.selectedIds().equals(Collections.singletonList("42")), "alias off");
        first.performClick();
        check(last.isChecked() && list.selectedIds().equals(Arrays.asList("41","42")), "alias on and order");
        list.setAllSelected(false);
        check(!first.isChecked() && !last.isChecked() && list.selectedIds().isEmpty(), "clear selection");
        list.setAllSelected(true);
        check(first.isChecked() && last.isChecked() && list.selectedIds().size() == 2, "select all");
        list.restoreSelection(Arrays.asList("41","41","999"));
        list.setSelectionEnabled(false);
        check(!last.isEnabled() && first.isChecked() && last.isChecked() && changes[0] == 6
                && list.selectedIds().equals(Collections.singletonList("41")), "restore and disable");
        thumb = Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888);
        large = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888);
        list.setCover("41", thumb);
        ImageView alias = find(list.getChildAt(2), ImageView.class);
        check(((BitmapDrawable)alias.getDrawable()).getBitmap() == thumb, "shared cover");
        dialog = AlbumDetails.show(activity, album, list.thumbnail("41"), io, () -> {
            try { release.await(); } catch (InterruptedException e) { return null; }
            return large;
        });
        preview = find(dialog.getWindow().getDecorView(), ImageView.class);
        list.clear();
        check(alias.getDrawable() == null && list.thumbnail("41") == null && !thumb.isRecycled()
                && ((BitmapDrawable)preview.getDrawable()).getBitmap() == thumb, "borrowed cover");
        check(preview.performClick(), "open zoom");
        MascotView badge = new MascotView(activity);
        badge.layout(0, 0, 80, 120);
        badge.draw(new Canvas(Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888)));
    }

    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            ActivityMonitor monitor = addMonitor(MainActivity.class.getName(), null, false);
            activity = waitForMonitorWithTimeout(monitor, 15000);
            check(activity != null, "launch");
            waitForIdleSync();
            if (searchOnly) {
                onUi(() -> {
                    search = new SearchDialog(activity, id -> false);
                    search.show();
                });
                waitForIdleSync();
                onUi(this::searchFilters);
                searchData();
                onUi(this::recycledResults);
                searchScroll();
                report.putString("result", "PASS search filters, history, result parsing, recycling and scrolling");
                return;
            }
            onUi(this::controls);
            threadControls();
            offlineService();
            historyAndPermissions();
            onUi(this::selectionAndCover);
            release.countDown();
            io.submit(() -> {}).get(3, TimeUnit.SECONDS);
            onUi(() -> {
                check(((BitmapDrawable)preview.getDrawable()).getBitmap() == large, "HD replacement");
                dialog.setOnDismissListener(d -> detailClosed.countDown());
                dialog.dismiss();
            });
            check(detailClosed.await(4, TimeUnit.SECONDS), "detail exit animation");
            offlineFiles();
            onUi(() -> {
                check(preview.getDrawable() == null && !large.isRecycled() && !thumb.isRecycled(), "dispose");
                dialog = AlbumDetails.show(activity, album, thumb, io, () -> {
                    started.countDown();
                    try { Thread.sleep(10000); } catch (InterruptedException e) { cancelled.countDown(); }
                    return large;
                });
                preview = find(dialog.getWindow().getDecorView(), ImageView.class);
            });
            check(started.await(3, TimeUnit.SECONDS), "supplier started");
            CountDownLatch secondClosed = new CountDownLatch(1);
            onUi(() -> {
                dialog.setOnDismissListener(d -> secondClosed.countDown());
                dialog.dismiss();
                dialog.dismiss();
            });
            check(cancelled.await(3, TimeUnit.SECONDS), "cancel on dismissal");
            io.submit(() -> {}).get(3, TimeUnit.SECONDS);
            check(secondClosed.await(4, TimeUnit.SECONDS), "second detail exit");
            onUi(() -> {
                check(preview.getDrawable() == null, "stale delivery");
                search = new SearchDialog(activity, id -> false);
                search.setOnDismissListener(d -> searchClosed.countDown());
                search.show();
                check(search.isShowing(), "search show");
            });
            waitForIdleSync();
            onUi(this::searchFilters);
            searchData();
            onUi(this::recycledResults);
            if (testIme) keyboard(report);
            search.dismiss();
            check(searchClosed.await(4, TimeUnit.SECONDS), "search exit animation");
            onUi(() -> {
                search.show();
                check(!search.isShowing(), "dismiss from worker");
                pauseAndResume();
                named(activity.getWindow().getDecorView(), "更多工具").performClick();
                check(sheet().isShowing(), "sheet before finish");
                activity.finish();
                SearchDialog rejected = new SearchDialog(activity, id -> false);
                rejected.show();
                check(!rejected.isShowing(), "finishing search");
                check(AlbumDetails.show(activity, album, thumb, io, null) == null, "finishing");
            });
            check(destroyed.await(5, TimeUnit.SECONDS), "onDestroy callback");
            onUi(() -> check(activity.isDestroyed() && ((List<?>) field(activity, "dialogs")).isEmpty(),
                    "activity destroyed"));
            report.putString("result", "PASS paste/clear, IDs, selection, formats, JPEG/PDF/ZIP, threads, tools, self-test, progress, history, storage gating, cancel, cover, zoom, search, pause/resume/destroy, mascot");
        } catch (Throwable error) {
            android.util.Log.e("JMComponentQA", "component failure", error);
            report.putString("result", "FAIL " + error);
        } finally {
            release.countDown();
            io.shutdownNow();
            if (activity != null) runOnMainSync(() -> {
                if (dialog != null) ((UiKit.AnimatedBottomSheet) dialog).dismissImmediately();
                if (search != null) search.dismissImmediately();
                if (!activity.isFinishing()) activity.finish();
            });
            finish(report.getString("result").startsWith("PASS") ? Activity.RESULT_OK : Activity.RESULT_CANCELED, report);
        }
    }
}
