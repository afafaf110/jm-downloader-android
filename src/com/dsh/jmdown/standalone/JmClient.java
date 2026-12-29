package com.dsh.jmdown.standalone;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/* loaded from: classes.dex */
public final class JmClient {
    public static final String DATA_SECRET = "185Hcomic3PAPP7R";
    public static final String DOMAIN_SECRET = "diosfjckwpqpdfjkvnqQjsik";
    private static final String[] DOMAIN_SERVERS = {"https://rup4a04-c01.tos-ap-southeast-1.bytepluses.com/newsvr-2025.txt", "https://rup4a04-c02.tos-cn-hongkong.bytepluses.com/newsvr-2025.txt", "https://rup4a04-c03.tos-cn-beijing.bytepluses.com.cn/newsvr-2025.txt"};
    public static final String TEMPLATE_SECRET = "18comicAPPContent";
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 9; V1938CT Build/PQ3A.190705.11211812; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/91.0.4472.114 Safari/537.36";
    private final List<String> apiHosts;
    private final Cancellation cancellation;
    private final Map<String, String> cookies;
    private final List<String> imageHosts;
    private volatile boolean initialized;
    private final Logger logger;
    private final Map<String, Long> scrambleCache;
    private volatile String version;

    public interface Cancellation {
        boolean cancelled();
    }

    public interface Logger {
        void log(String str);
    }

    public JmClient() {
        this(null, null);
    }

    public JmClient(Logger logger, Cancellation cancellation) {
        ArrayList<String> arrayList = new ArrayList<>();
        this.apiHosts = arrayList;
        ArrayList<String> arrayList2 = new ArrayList<>();
        this.imageHosts = arrayList2;
        this.cookies = new ConcurrentHashMap<>();
        this.scrambleCache = new ConcurrentHashMap<>();
        this.version = "2.1.13";
        this.logger = logger;
        this.cancellation = cancellation;
        Collections.addAll(arrayList, "www.cdngwc.net", "www.cdngwc.club", "www.cdngwc.cc", "www.cdnhjk.net", "www.cdnutc.cc");
        Collections.addAll(arrayList2, "cdn-msp.jmapiproxy1.cc", "cdn-msp.jmapiproxy2.cc", "cdn-msp2.jmapiproxy2.cc", "cdn-msp3.jmapiproxy2.cc", "cdn-msp.jmapinodeudzn.net", "cdn-msp3.jmapinodeudzn.net");
    }

    public synchronized void initialize() throws Exception {
        if (this.initialized) {
            return;
        }
        checkCancelled();
        for (String str : DOMAIN_SERVERS) {
            List<String> hostsFrom;
            try {
                String trim = new String(request(str, null, false, 1048576), StandardCharsets.UTF_8).trim();
                while (!trim.isEmpty() && trim.charAt(0) > 127) {
                    trim = trim.substring(1);
                }
                hostsFrom = hostsFrom(new JSONObject(decodeData(trim, "", DOMAIN_SECRET)).opt("Server"));
            } catch (Exception e) {
                checkCancelled();
                log("[域名] 发现节点暂不可达：" + shortError(e));
                continue;
            }
            if (!hostsFrom.isEmpty()) {
                prepend(this.apiHosts, hostsFrom);
                log("[域名] 已更新 " + hostsFrom.size() + " 个 API 节点");
                break;
            }
        }
        JSONObject api = api("/setting", false);
        String optString = api.optString("jm3_version", "");
        if (optString.matches("[0-9]+(?:\\.[0-9]+){1,3}") && newer(optString, this.version)) {
            this.version = optString;
        }
        List<String> hostsFrom2 = hostsFrom(api.opt("img_host"));
        if (!hostsFrom2.isEmpty()) {
            prepend(this.imageHosts, hostsFrom2);
        }
        String str2 = this.cookies.get("ipcountry");
        if (str2 != null) {
            log("[出口] " + str2);
        }
        this.initialized = true;
    }

    private static final long TAG_TTL_MS = 30L * 60 * 1000;
    private static volatile List<JmSearchSpec.TagGroup> cachedTagGroups;
    private static long tagsFetchedAt;
    private static final Pattern DATE_PREFIX = Pattern.compile("^[0-9]{4}-[0-9]{2}-[0-9]{2}(?:$|[ T])");
    private static final Pattern DIGITS = Pattern.compile("[0-9]+");

    static final class SearchHit {
        final String id;
        final String title;
        final String author;
        final String categoryTitle;
        final String subCategoryTitle;
        final String displayDate;

        SearchHit(String id, String title, String author) {
            this(id, title, author, "", "", "");
        }

        SearchHit(String id, String title, String author,
                  String categoryTitle, String subCategoryTitle, String displayDate) {
            this.id = id;
            this.title = title;
            this.author = author;
            this.categoryTitle = categoryTitle;
            this.subCategoryTitle = subCategoryTitle;
            this.displayDate = displayDate;
        }

        AlbumInfo toFallbackAlbumInfo() {
            JSONObject album = new JSONObject();
            try {
                album.put("name", title);
                album.put("author", author);
            } catch (JSONException impossible) {
                throw new IllegalStateException(impossible);
            }
            return AlbumInfo.from(id, album);
        }
    }

    static final class SearchPage {
        final int page;
        final long total;
        final int rawCount;
        final List<SearchHit> hits;
        final String redirectAid;
        final boolean browseMode;
        final boolean hasMore;

        SearchPage(int page, long total, int rawCount, List<SearchHit> hits,
                   String redirectAid, boolean browseMode, boolean hasMore) {
            this.page = page;
            this.total = total;
            this.rawCount = rawCount;
            this.hits = Collections.unmodifiableList(new ArrayList<>(hits));
            this.redirectAid = redirectAid;
            this.browseMode = browseMode;
            this.hasMore = hasMore;
        }
    }

    SearchPage searchPage(JmSearchSpec.Query query, int page) throws Exception {
        if (query == null || page < 1) throw new IllegalArgumentException("搜索条件不能为空，页码须大于 0");
        checkCancelled();
        initialize();
        checkCancelled();
        boolean browse = query.isBrowseMode();
        String directId = page == 1 ? query.directAlbumId() : "";
        String path;
        if (browse) {
            path = "/categories/filter?page=" + page + "&o=" + query.sort.apiValue + "&c=0";
        } else if (!directId.isEmpty()) {
            path = "/search?main_tag=0&search_query=" + directId + "&page=1&o=mr&t=a";
        } else {
            path = "/search?main_tag=" + query.scope.apiValue
                    + "&search_query=" + URLEncoder.encode(query.buildSearchQuery(), "UTF-8")
                    + "&page=" + page + "&o=" + query.sort.apiValue + "&t=" + query.timeRange.apiValue;
        }

        JSONObject response;
        try {
            response = api(path, false);
        } catch (IOException failure) {
            checkCancelled();
            if (directId.isEmpty()) throw failure;
            return directPage(directId);
        }
        checkCancelled();
        String redirect = searchId(response.opt("redirect_aid"));
        if (!redirect.isEmpty()) return directPage(redirect);
        if (!directId.isEmpty()) return directPage(directId);
        SearchPage result = parseSearchPage(response, page, browse);
        checkCancelled();
        return result;
    }

    private SearchPage directPage(String id) throws Exception {
        checkCancelled();
        JSONObject resolved = album(id);
        checkCancelled();
        SearchHit hit = parseSearchHit(resolved);
        if (hit == null) throw new IOException("作品资料不完整：" + id);
        return new SearchPage(1, 1, 1, Collections.singletonList(hit), hit.id, false, false);
    }

    static SearchPage parseSearchPage(JSONObject response, int page, boolean browseMode) {
        JSONArray content = response == null ? null : response.optJSONArray("content");
        int rawCount = content == null ? 0 : content.length();
        long total = response == null ? -1 : unsignedLong(response.opt("total"));
        String redirect = response == null ? "" : searchId(response.opt("redirect_aid"));
        List<SearchHit> hits = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        SimpleDateFormat dates = searchDateFormat();
        for (int i = 0; i < rawCount; i++) {
            SearchHit hit = parseSearchHit(content.optJSONObject(i), dates);
            if (hit != null && seen.add(hit.id)) hits.add(hit);
        }
        boolean hasMore = redirect.isEmpty() && rawCount > 0
                && (total > 0 ? page * 80L < total : rawCount >= 20);
        return new SearchPage(page, total, rawCount, hits, redirect, browseMode, hasMore);
    }

    static SearchHit parseSearchHit(JSONObject row) {
        return parseSearchHit(row, searchDateFormat());
    }

    private static SearchHit parseSearchHit(JSONObject row, SimpleDateFormat dates) {
        if (row == null) return null;
        String id = searchId(row.opt("id"));
        String title = text(row.opt("name"));
        if (title.isEmpty()) title = text(row.opt("title"));
        if (id.isEmpty() || title.isEmpty()) return null;
        Object author = row.opt("author");
        String authors = text(author);
        if (author instanceof JSONArray) {
            JSONArray names = (JSONArray) author;
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < names.length(); i++) {
                String name = text(names.opt(i));
                if (name.isEmpty()) continue;
                if (joined.length() > 0) joined.append(" · ");
                joined.append(name);
            }
            authors = joined.toString();
        }
        String category = categoryName(row.opt("category"));
        String sub = categoryName(row.opt("category_sub"));
        String date = searchDate(row.opt("update_at"), dates);
        if (date.isEmpty()) date = searchDate(row.opt("adddate"), dates);
        return new SearchHit(id, title, authors, category, category.equals(sub) ? "" : sub, date);
    }

    private static String text(Object value) {
        String text = value instanceof String ? ((String) value).trim() : "";
        return "null".equalsIgnoreCase(text) ? "" : text;
    }

    private static String categoryName(Object value) {
        if (!(value instanceof JSONObject)) return text(value);
        JSONObject item = (JSONObject) value;
        String title = text(item.opt("title"));
        return title.isEmpty() ? text(item.opt("name")) : title;
    }

    private static String searchId(Object value) {
        String id = String.valueOf(value).trim();
        if (id.length() > 12) return "";
        long number = unsignedLong(id);
        return number > 0 ? Long.toString(number) : "";
    }

    private static long unsignedLong(Object value) {
        String digits = String.valueOf(value).trim();
        if (!DIGITS.matcher(digits).matches()) return -1;
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException overflow) {
            return -1;
        }
    }

    // One formatter per page, never shared between request threads.
    private static SimpleDateFormat searchDateFormat() {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("GMT+08:00"));
        format.setLenient(false);
        return format;
    }

    private static String searchDate(Object value, SimpleDateFormat format) {
        if (!(value instanceof String || value instanceof Number)) return "";
        String raw = value.toString().trim();
        long timestamp = unsignedLong(raw);
        if (timestamp <= 0 && !DATE_PREFIX.matcher(raw).find()) return "";
        if (timestamp > 0) {
            long millis = timestamp > 1_000_000_000_000L ? timestamp : timestamp * 1000L;
            String date = format.format(new Date(millis));
            return date.length() == 10 ? date : "";
        }
        String date = raw.substring(0, 10);
        try {
            format.parse(date);
            return date;
        } catch (ParseException invalid) {
            return "";
        }
    }

    List<JmSearchSpec.TagGroup> fetchTagGroups() throws InterruptedIOException {
        checkCancelled();
        synchronized (JmClient.class) {
            if (cachedTagGroups != null && SystemClock.elapsedRealtime() - tagsFetchedAt < TAG_TTL_MS) {
                return cachedTagGroups;
            }
        }
        JSONObject response;
        try {
            initialize();
            checkCancelled();
            response = api("/categories", false);
        } catch (Exception failure) {
            checkCancelled();
            return JmSearchSpec.defaultTagGroups();
        }
        checkCancelled();
        List<JmSearchSpec.TagGroup> groups = parseTagGroups(response);
        checkCancelled();
        if (groups.isEmpty()) return JmSearchSpec.defaultTagGroups();
        synchronized (JmClient.class) {
            tagsFetchedAt = SystemClock.elapsedRealtime();
            cachedTagGroups = groups;
        }
        return groups;
    }

    // Keep empty responses distinct from the offline defaults so they never enter the cache.
    static List<JmSearchSpec.TagGroup> parseTagGroups(JSONObject response) {
        JSONArray blocks = response == null ? null : response.optJSONArray("blocks");
        if (blocks == null) return Collections.emptyList();
        Map<String, List<String>> byTitle = new LinkedHashMap<>();
        for (int i = 0; i < blocks.length(); i++) {
            JSONObject block = blocks.optJSONObject(i);
            if (block == null) continue;
            String title = categoryName(block);
            JSONArray tags = block.optJSONArray("content");
            if (title.isEmpty() || tags == null) continue;
            List<String> values = byTitle.computeIfAbsent(title, key -> new ArrayList<>());
            for (int j = 0; j < tags.length(); j++) {
                String tag = text(tags.opt(j));
                if (!tag.isEmpty()) values.add(tag);
            }
        }
        List<JmSearchSpec.TagGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : byTitle.entrySet()) {
            JmSearchSpec.TagGroup group = new JmSearchSpec.TagGroup(entry.getKey(), entry.getValue());
            if (!group.tags.isEmpty()) groups.add(group);
        }
        return Collections.unmodifiableList(groups);
    }

    static Bitmap loadCoverBitmap(JmClient client, String id, int maxPixels) {
        if (client == null || maxPixels <= 0) return null;
        try {
            client.checkCancelled();
            int attempts = Math.min(3, client.imageDomains().size());
            for (int i = 0; i < attempts; i++) {
                client.checkCancelled();
                try {
                    byte[] bytes = client.albumCover(id, i);
                    client.checkCancelled();
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                    if (options.outWidth <= 0 || options.outHeight <= 0) continue;
                    options.inJustDecodeBounds = false;
                    options.inSampleSize = 1;
                    int edge = Math.max(options.outWidth, options.outHeight);
                    while (edge / options.inSampleSize > maxPixels) options.inSampleSize *= 2;
                    client.checkCancelled();
                    Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                    client.checkCancelled();
                    if (decoded != null) return decoded;
                } catch (Exception failure) {
                    // Socket timeouts can also be InterruptedIOExceptions. Retry only if still active.
                    client.checkCancelled();
                }
            }
        } catch (InterruptedIOException | OutOfMemoryError stopped) {
            return null;
        }
        return null;
    }

    List<SearchHit> search(String title, String author, int limit) throws Exception {
        String titleFilter = searchable(title);
        String authorFilter = searchable(author);
        if (titleFilter.isEmpty() && authorFilter.isEmpty()) throw new IOException("请输入标题或作者");
        if (limit < 1 || limit > 200) throw new IOException("结果上限须为 1–200");
        initialize();
        String query = URLEncoder.encode(titleFilter.isEmpty() ? author.trim() : title.trim(), "UTF-8");
        List<SearchHit> hits = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        long scanned = 0;
        for (int page = 1; hits.size() < limit; page++) {
            JSONObject response = api("/search?main_tag=0&search_query=" + query + "&page=" + page + "&o=mr&t=a", false);
            String redirect = response.optString("redirect_aid", "");
            if (redirect.matches("[0-9]{1,12}") && Long.parseLong(redirect) > 0) {
                if (page == 1) {
                    SearchHit hit = toSearchHit(album(redirect));
                    if (hit != null && matches(hit, titleFilter, authorFilter)) hits.add(hit);
                }
                break;
            }
            JSONArray entries = response.optJSONArray("content");
            if (entries == null) throw new IOException("搜索服务未返回结果列表");
            int before = seen.size();
            for (int i = 0; i < entries.length() && hits.size() < limit; i++) {
                SearchHit hit = toSearchHit(entries.optJSONObject(i));
                if (hit != null && seen.add(hit.id) && matches(hit, titleFilter, authorFilter)) hits.add(hit);
            }
            scanned += entries.length();
            if (entries.length() == 0 || seen.size() == before || scanned >= response.optLong("total", Long.MAX_VALUE)) break;
        }
        return hits;
    }

    private static SearchHit toSearchHit(JSONObject jSONObject) {
        if (jSONObject == null) {
            return null;
        }
        String str = "";
        String optString = jSONObject.optString("id", "");
        String trim = jSONObject.isNull("name") ? "" : jSONObject.optString("name").trim();
        if (!optString.matches("[0-9]{1,12}") || Long.parseLong(optString) <= 0 || trim.isEmpty()) {
            return null;
        }
        Object opt = jSONObject.opt("author");
        if (opt instanceof String) {
            str = ((String) opt).trim();
        } else if (opt instanceof JSONArray) {
            JSONArray jSONArray = (JSONArray) opt;
            ArrayList<String> arrayList = new ArrayList<>();
            for (int i = 0; i < jSONArray.length(); i++) {
                Object opt2 = jSONArray.opt(i);
                if (opt2 instanceof String) {
                    String str2 = (String) opt2;
                    if (!str2.trim().isEmpty()) {
                        arrayList.add(str2.trim());
                    }
                }
            }
            str = TextUtils.join(" · ", arrayList);
        }
        return new SearchHit(Long.toString(Long.parseLong(optString)), trim, str);
    }

    private static boolean matches(SearchHit searchHit, String str, String str2) {
        return searchable(searchHit.title).contains(str) && searchable(searchHit.author).contains(str2);
    }

    private static String searchable(String str) {
        return Normalizer.normalize(str, Normalizer.Form.NFKC).trim().toLowerCase(Locale.ROOT);
    }

    public JSONObject album(String str) throws Exception {
        initialize();
        String numericId = numericId(str);
        LinkedHashSet<String> linkedHashSet = new LinkedHashSet<>();
        while (linkedHashSet.add(numericId) && linkedHashSet.size() <= 8) {
            JSONObject api = api("/album?id=" + numericId, false);
            requireEntity(api, numericId);
            String optString = api.optString("series_id", "0");
            if (optString.isEmpty() || "0".equals(optString) || numericId.equals(optString)) {
                // Preserve the final series ID even when the response omits its id field.
                if (!api.has("id")) api.put("id", numericId);
                return api;
            }
            numericId = numericId(optString);
        }
        throw new IOException("相册系列重定向循环：" + str);
    }

    public JSONObject chapter(String str) throws Exception {
        initialize();
        String numericId = numericId(str);
        JSONObject api = api("/chapter?id=" + numericId, true);
        requireEntity(api, numericId);
        return api;
    }

    public long scrambleId(String str) throws Exception {
        initialize();
        String numericId = numericId(str);
        Long l = this.scrambleCache.get(numericId);
        if (l != null) {
            return l.longValue();
        }
        if (Long.parseLong(numericId) < 220980) {
            return 220980L;
        }
        Exception e = null;
        for (String str2 : apiDomains()) {
            checkCancelled();
            try {
                String timestamp = timestamp();
                String str3 = new String(request("https://" + str2 + ("/chapter_view_template?id=" + numericId + "&mode=vertical&page=0&app_img_shunt=1&express=off&v=" + timestamp), signedHeaders(timestamp, true), true, 8388608), StandardCharsets.UTF_8);
                Matcher matcher = Pattern.compile("(?:var\\s+)?scramble_id\\s*=\\s*[\"']?(\\d+)").matcher(str3);
                if (!matcher.find()) {
                    try {
                        Object opt = new JSONObject(str3).opt("data");
                        if (opt instanceof String) {
                            str3 = decodeData((String) opt, timestamp, DATA_SECRET);
                        }
                        matcher = Pattern.compile("scramble_id[\"']?\\s*[:=]\\s*[\"']?(\\d+)").matcher(str3);
                    } catch (Exception e2) {
                    }
                    if (!matcher.find(0)) {
                        throw new IOException("模板缺少 scramble_id，节点 " + str2);
                    }
                }
                long parseLong = Long.parseLong(matcher.group(1));
                if (parseLong <= 0) {
                    throw new IOException("无效 scramble_id");
                }
                this.scrambleCache.put(numericId, Long.valueOf(parseLong));
                return parseLong;
            } catch (Exception e3) {
                e = e3;
                checkCancelled();
            }
        }
        throw new IOException("读取图片还原参数失败：" + numericId, e);
    }

    public byte[] image(String str, String str2, int i) throws Exception {
        initialize();
        List<String> imageUrls = imageUrls(str, str2);
        String str3 = imageUrls.get(Math.floorMod(i, imageUrls.size()));
        LinkedHashMap<String, String> linkedHashMap = new LinkedHashMap<>();
        linkedHashMap.put("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8");
        linkedHashMap.put("X-Requested-With", "com.JMComic3.app");
        linkedHashMap.put("Referer", "https://" + apiDomains().get(0) + "/");
        return request(str3, linkedHashMap, false, 50331648);
    }

    /** Keeps dynamically discovered hosts for previews without sharing task cancellation. */
    JmClient forCoverRequests(Cancellation cancel) {
        JmClient copy = new JmClient(null, cancel);
        prepend(copy.imageHosts, imageDomains());
        prepend(copy.apiHosts, apiDomains());
        return copy;
    }

    byte[] albumCover(String str, int i) throws Exception {
        String numericId = numericId(str);
        List<String> imageDomains = imageDomains();
        if (imageDomains.isEmpty()) {
            throw new IOException("图床列表为空");
        }
        String str2 = imageDomains.get(Math.floorMod(i, imageDomains.size()));
        LinkedHashMap<String, String> linkedHashMap = new LinkedHashMap<>();
        linkedHashMap.put("Accept", "image/avif,image/webp,image/jpeg,image/*");
        linkedHashMap.put("Referer", "https://" + apiDomains().get(0) + "/");
        return request("https://" + str2 + "/media/albums/" + numericId + "_3x4.jpg", linkedHashMap, false, 4194304);
    }

    public List<String> imageUrls(String str, String str2) throws Exception {
        String numericId = numericId(str);
        String trim = str2 == null ? "" : str2.trim();
        if (trim.isEmpty()) {
            throw new IOException("图片文件名为空");
        }
        if (trim.startsWith("https://")) {
            URI uri = new URI(trim);
            String normalizeHost = normalizeHost(uri.getHost());
            if (normalizeHost == null || !imageDomains().contains(normalizeHost)) {
                throw new IOException("图片 URL 不是已配置图床");
            }
            String str3 = "/media/photos/" + numericId + "/";
            if (uri.getPath() == null || !uri.getPath().startsWith(str3)) {
                throw new IOException("图片路径与章节不符");
            }
            trim = uri.getRawPath().substring(str3.length()) + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        }
        int indexOf = trim.indexOf(63);
        String substring = indexOf < 0 ? trim : trim.substring(0, indexOf);
        String substring2 = indexOf >= 0 ? trim.substring(indexOf) : "";
        if (substring.contains("/") || substring.contains("\\") || substring.equals(".") || substring.equals("..") || substring.indexOf(0) >= 0) {
            throw new IOException("无效图片文件名");
        }
        String replace = URLEncoder.encode(substring, "UTF-8").replace("+", "%20");
        ArrayList<String> arrayList = new ArrayList<>();
        Iterator<String> it = imageDomains().iterator();
        while (it.hasNext()) {
            arrayList.add("https://" + it.next() + "/media/photos/" + numericId + "/" + replace + substring2);
        }
        if (arrayList.isEmpty()) {
            throw new IOException("图床列表为空");
        }
        return arrayList;
    }

    public List<String> apiDomains() {
        ArrayList<String> arrayList;
        synchronized (this.apiHosts) {
            arrayList = new ArrayList<>(this.apiHosts);
        }
        return arrayList;
    }

    public List<String> imageDomains() {
        ArrayList<String> arrayList;
        synchronized (this.imageHosts) {
            arrayList = new ArrayList<>(this.imageHosts);
        }
        return arrayList;
    }

    public static String token(String str, boolean z) throws Exception {
        return md5(str + (z ? TEMPLATE_SECRET : DATA_SECRET));
    }

    public static String decodeData(String str, String str2, String str3) throws Exception {
        if (str3 == null) {
            str3 = DATA_SECRET;
        }
        byte[] bytes = md5(str2 + str3).getBytes(StandardCharsets.UTF_8);
        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(2, new SecretKeySpec(bytes, "AES"));
        return new String(cipher.doFinal(Base64.decode(str, 0)), StandardCharsets.UTF_8);
    }

    public static String md5(String str) throws Exception {
        byte[] digest = MessageDigest.getInstance("MD5").digest(str.getBytes(StandardCharsets.UTF_8));
        char[] cArr = new char[digest.length * 2];
        char[] charArray = "0123456789abcdef".toCharArray();
        for (int i = 0; i < digest.length; i++) {
            int i2 = i * 2;
            byte b = digest[i];
            cArr[i2] = charArray[(b & 255) >>> 4];
            cArr[i2 + 1] = charArray[b & 15];
        }
        return new String(cArr);
    }

    private JSONObject api(String path, boolean requireImages) throws Exception {
        Exception last = null;
        int emptyHosts = 0;
        for (int round = 0; round < 2; round++) {
            for (String host : apiDomains()) {
                checkCancelled();
                try {
                    String ts = timestamp();
                    byte[] response = request("https://" + host + path, signedHeaders(ts, false), true, 8 * 1024 * 1024);
                    JSONObject wrapper = new JSONObject(new String(response, StandardCharsets.UTF_8));
                    if (wrapper.optInt("code", -1) != 200) throw new IOException("API " + wrapper.optInt("code") + ": " + wrapper.optString("errorMsg", wrapper.optString("msg", "请求失败")));
                    Object encoded = wrapper.opt("data");
                    Object decoded = encoded;
                    if (encoded instanceof String) decoded = new JSONTokener(decodeData((String) encoded, ts, DATA_SECRET)).nextValue();
                    if (!(decoded instanceof JSONObject)) throw new IOException("API 没有返回实体：" + path);
                    JSONObject data = (JSONObject) decoded;
                    if (requireImages && (data.optJSONArray("images") == null || data.optJSONArray("images").length() == 0)) {
                        emptyHosts++;
                        log("[探活] " + host + " 返回 0 张，切换节点");
                        continue;
                    }
                    prepend(apiHosts, Collections.singletonList(host));
                    return data;
                } catch (Exception e) { checkCancelled(); last = e; log("[API] " + host + "：" + shortError(e)); }
            }
            if (emptyHosts > 0) break; // every accessible node was tested; do not silently accept empty albums
            backoff(400L * (round + 1));
        }
        if (emptyHosts > 0) throw new IOException("各可达 API 节点均返回空图片列表：检查出口地区、限流或作品状态", last);
        throw new IOException("API 全部节点访问失败：" + path, last);
    }

    private Map<String, String> signedHeaders(String str, boolean z) throws Exception {
        LinkedHashMap<String, String> linkedHashMap = new LinkedHashMap<>();
        linkedHashMap.put("token", token(str, z));
        linkedHashMap.put("tokenparam", str + "," + this.version);
        return linkedHashMap;
    }

    private byte[] request(String target, Map<String, String> headers, boolean sendCookies, int limit) throws Exception {
        String url = target;
        for (int redirects = 0; redirects <= 4; redirects++) {
            checkCancelled();
            URL parsed = new URL(url);
            if (!"https".equalsIgnoreCase(parsed.getProtocol()) || normalizeHost(parsed.getHost()) == null)
                throw new IOException("只接受有效 HTTPS 远端地址");
            HttpURLConnection connection = (HttpURLConnection) parsed.openConnection();
            connection.setConnectTimeout(9000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept-Encoding", "gzip, deflate");
            connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            if (headers != null) for (Map.Entry<String, String> h : headers.entrySet()) connection.setRequestProperty(h.getKey(), h.getValue());
            if (sendCookies && !cookies.isEmpty()) {
                StringBuilder cookie = new StringBuilder();
                for (Map.Entry<String, String> item : cookies.entrySet()) { if (cookie.length() > 0) cookie.append("; "); cookie.append(item.getKey()).append('=').append(item.getValue()); }
                connection.setRequestProperty("Cookie", cookie.toString());
            }
            try {
                int code = connection.getResponseCode();
                checkCancelled();
                if (sendCookies) readCookies(connection);
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new IOException("重定向缺少地址");
                    URL next = new URL(parsed, location);
                    // Do not forward signatures/session cookies to a different site via redirects.
                    if (!parsed.getHost().equalsIgnoreCase(next.getHost())) throw new IOException("跨域重定向，请切换节点");
                    url = next.toString();
                    continue;
                }
                if (code != 200) throw new IOException("HTTP " + code + " " + parsed.getHost());
                long size = connection.getContentLengthLong();
                if (size > limit) throw new IOException("响应超出大小限制");
                InputStream stream = connection.getInputStream();
                String encoding = connection.getContentEncoding();
                if ("gzip".equalsIgnoreCase(encoding)) stream = new GZIPInputStream(stream);
                else if ("deflate".equalsIgnoreCase(encoding)) stream = new InflaterInputStream(stream);
                try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream(size > 0 && size < limit ? (int) size : 32768)) {
                    byte[] buffer = new byte[32768];
                    int count;
                    while ((count = in.read(buffer)) != -1) {
                        checkCancelled();
                        if (out.size() > limit - count) throw new IOException("解压后的响应超出大小限制");
                        out.write(buffer, 0, count);
                    }
                    if (out.size() == 0) throw new IOException("远端返回空响应");
                    return out.toByteArray();
                }
            } finally { connection.disconnect(); }
        }
        throw new IOException("重定向次数超限");
    }

    private void readCookies(HttpURLConnection httpURLConnection) {
        Map<String, List<String>> headerFields = httpURLConnection.getHeaderFields();
        if (headerFields == null) {
            return;
        }
        for (Map.Entry<String, List<String>> entry : headerFields.entrySet()) {
            if ("Set-Cookie".equalsIgnoreCase(entry.getKey()) && entry.getValue() != null) {
                Iterator<String> it = entry.getValue().iterator();
                while (it.hasNext()) {
                    String str = it.next().split(";", 2)[0];
                    int indexOf = str.indexOf(61);
                    if (indexOf > 0) {
                        String trim = str.substring(0, indexOf).trim();
                        String trim2 = str.substring(indexOf + 1).trim();
                        if (trim2.isEmpty()) {
                            this.cookies.remove(trim);
                        } else {
                            this.cookies.put(trim, trim2);
                        }
                    }
                }
            }
        }
    }

    private static List<String> hostsFrom(Object obj) {
        LinkedHashSet<String> linkedHashSet = new LinkedHashSet<>();
        int i = 0;
        if (obj instanceof JSONArray) {
            JSONArray jSONArray = (JSONArray) obj;
            while (i < jSONArray.length()) {
                linkedHashSet.addAll(hostsFrom(jSONArray.opt(i)));
                i++;
            }
        } else if (obj instanceof String) {
            String[] split = ((String) obj).split("[,\\s]+");
            int length = split.length;
            while (i < length) {
                String normalizeHost = normalizeHost(split[i]);
                if (normalizeHost != null) {
                    linkedHashSet.add(normalizeHost);
                }
                i++;
            }
        }
        return new ArrayList<>(linkedHashSet);
    }

    private static String normalizeHost(String str) {
        if (str != null) {
            try {
                if (!str.trim().isEmpty()) {
                    String trim = str.trim();
                    if (!trim.contains("://")) {
                        trim = "https://" + trim;
                    }
                    URI uri = new URI(trim);
                    String host = uri.getHost();
                    if (host != null && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443)) {
                        String lowerCase = host.toLowerCase(Locale.ROOT);
                        if (lowerCase.matches("[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?") && lowerCase.contains(".") && !lowerCase.matches("[0-9.]+") && !lowerCase.endsWith(".localhost")) {
                            if (!lowerCase.endsWith(".local")) {
                                return lowerCase;
                            }
                        }
                        return null;
                    }
                    return null;
                }
            } catch (Exception e) {
                return null;
            }
        }
        return null;
    }

    private static void prepend(List<String> list, List<String> list2) {
        synchronized (list) {
            LinkedHashSet<String> linkedHashSet = new LinkedHashSet<>(list2);
            linkedHashSet.addAll(list);
            list.clear();
            list.addAll(linkedHashSet);
        }
    }

    private static String numericId(String str) throws IOException {
        if (str == null || !str.matches("[0-9]{1,12}") || Long.parseLong(str) <= 0) {
            throw new IOException("无效 JM ID：" + str);
        }
        return Long.toString(Long.parseLong(str));
    }

    private static void requireEntity(JSONObject jSONObject, String str) throws IOException {
        if (jSONObject.isNull("name") || jSONObject.optString("name").isEmpty()) {
            throw new IOException("作品不存在或已下架：" + str);
        }
        String optString = jSONObject.optString("id", str);
        if (!str.equals(optString)) {
            throw new IOException("服务端返回了其他作品（会话或出口异常）：请求 " + str + "，返回 " + optString);
        }
    }

    private static boolean newer(String str, String str2) {
        String[] split = str.split("\\.");
        String[] split2 = str2.split("\\.");
        int i = 0;
        while (i < Math.max(split.length, split2.length)) {
            long parseLong = i < split.length ? Long.parseLong(split[i]) : 0L;
            long parseLong2 = i < split2.length ? Long.parseLong(split2[i]) : 0L;
            if (parseLong != parseLong2) {
                return parseLong > parseLong2;
            }
            i++;
        }
        return false;
    }

    private static String timestamp() {
        return Long.toString(System.currentTimeMillis() / 1000);
    }

    public void checkCancelled() throws InterruptedIOException {
        Cancellation cancellation;
        if (Thread.currentThread().isInterrupted() || ((cancellation = this.cancellation) != null && cancellation.cancelled())) {
            throw new InterruptedIOException("下载已取消");
        }
    }

    public void backoff(long j) throws InterruptedIOException {
        long elapsedRealtime = SystemClock.elapsedRealtime() + j;
        while (SystemClock.elapsedRealtime() < elapsedRealtime) {
            checkCancelled();
            try {
                Thread.sleep(Math.min(100L, Math.max(1L, elapsedRealtime - SystemClock.elapsedRealtime())));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("下载已取消");
            }
        }
    }

    private void log(String str) {
        Logger logger = this.logger;
        if (logger != null) {
            logger.log(str);
        }
    }

    private static String shortError(Exception exc) {
        String message = exc.getMessage();
        return message == null ? exc.getClass().getSimpleName() : message.substring(0, Math.min(160, message.length()));
    }
}
