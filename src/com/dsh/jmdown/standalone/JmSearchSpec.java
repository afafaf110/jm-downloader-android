package com.dsh.jmdown.standalone;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class JmSearchSpec {
    private JmSearchSpec() {}

    enum Scope {
        ALL(0, "综合"), TITLE(1, "作品"), AUTHOR(2, "作者"), TAG(3, "标签"), CHARACTER(4, "角色");

        final int apiValue;
        final String label;

        Scope(int apiValue, String label) {
            this.apiValue = apiValue;
            this.label = label;
        }

        static Scope fromApiValue(int value) {
            for (Scope scope : values()) if (scope.apiValue == value) return scope;
            return ALL;
        }
    }

    enum Sort {
        LATEST("mr", "最新"), VIEWS("mv", "最多观看"), PHOTOS("mp", "最多图片"), LIKES("tf", "最多喜欢");

        final String apiValue;
        final String label;

        Sort(String apiValue, String label) {
            this.apiValue = apiValue;
            this.label = label;
        }

        static Sort fromApiValue(String value) {
            for (Sort sort : values()) if (sort.apiValue.equals(value)) return sort;
            return LATEST;
        }
    }

    enum TimeRange {
        ALL("a", "全部"), TODAY("t", "今天"), WEEK("w", "本周"), MONTH("m", "本月");

        final String apiValue;
        final String label;

        TimeRange(String apiValue, String label) {
            this.apiValue = apiValue;
            this.label = label;
        }

        static TimeRange fromApiValue(String value) {
            for (TimeRange range : values()) if (range.apiValue.equals(value)) return range;
            return ALL;
        }
    }

    static final class TagGroup {
        final String title;
        final List<String> tags;

        TagGroup(String title, List<String> tags) {
            this.title = title.trim();
            this.tags = immutableList(normalizedTags(tags));
        }
    }

    private static final Pattern NUMBER = Pattern.compile("(?i)(?:jm *[:#-]? *)?([0-9]{1,12})");
    private static final Pattern LINK = Pattern.compile(
            "(?i)(?:https?://[^/?#\\s\\p{Z}]+)?/(?:album|photo)/([0-9]{1,12})"
            + "(?:/[^/?#\\s\\p{Z}]+)?/?(?:[?#][^\\s\\p{Z}]*)?");
    private static final Pattern EXTRA_LINK = Pattern.compile("(?i)/(?:album|photo)/[0-9]");
    private static final Pattern SPACES = Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern CONTROLS = Pattern.compile("[\\p{Cc}\\p{Cf}]");

    static final class Query {
        final String keyword;
        final Scope scope;
        final List<String> includeTags;
        final List<String> excludeTags;
        final Sort sort;
        final TimeRange timeRange;

        Query(String keyword, Scope scope, List<String> includeTags,
              List<String> excludeTags, Sort sort, TimeRange timeRange) {
            this.keyword = keyword == null ? "" : SPACES.matcher(keyword).replaceAll(" ").trim();
            this.scope = scope == null ? Scope.ALL : scope;
            LinkedHashSet<String> included = normalizedTags(includeTags);
            LinkedHashSet<String> excluded = normalizedTags(excludeTags);
            // Never silently re-enable a tag the user excluded.
            included.removeAll(excluded);
            this.includeTags = immutableList(included);
            this.excludeTags = immutableList(excluded);
            this.sort = sort == null ? Sort.LATEST : sort;
            this.timeRange = timeRange == null ? TimeRange.ALL : timeRange;
        }

        boolean isBrowseMode() {
            return keyword.isEmpty() && includeTags.isEmpty() && excludeTags.isEmpty();
        }

        boolean hasOnlyExcludeTags() {
            return keyword.isEmpty() && includeTags.isEmpty() && !excludeTags.isEmpty();
        }

        String buildSearchQuery() {
            StringBuilder result = new StringBuilder(keyword);
            for (String tag : includeTags) result.append(" +").append(tag);
            for (String tag : excludeTags) result.append(" -").append(tag);
            return result.toString().trim();
        }

        String directAlbumId() {
            if (!includeTags.isEmpty() || !excludeTags.isEmpty()) return "";
            // Only fold full-width ASCII for ID detection. Do not rewrite a title or
            // treat a circled digit, a year inside a title or a list of IDs as a link.
            String candidate = foldWidth(keyword);
            Matcher match = NUMBER.matcher(candidate);
            if (!match.matches()) {
                match = LINK.matcher(candidate);
                if (!match.matches() || EXTRA_LINK.matcher(candidate).find(match.end(1))) return "";
            }
            long id = Long.parseLong(match.group(1));
            return id > 0 ? Long.toString(id) : "";
        }

        // Unlike history, a first-page response depends on ordering and time.
        String requestKey() {
            String id = directAlbumId();
            if (!id.isEmpty()) return "id:" + id;
            if (isBrowseMode()) return "browse:" + sort.apiValue;
            return scope.apiValue + "|" + sort.apiValue + "|" + timeRange.apiValue + "|"
                    + escape(keyword) + "|" + tagKey(includeTags) + "|" + tagKey(excludeTags);
        }

        String historyKey() {
            String id = directAlbumId();
            if (!id.isEmpty()) return "id:" + id;
            return scope.apiValue + "|" + escape(keyword.toLowerCase(Locale.ROOT)) + "|"
                    + tagKey(includeTags) + "|" + tagKey(excludeTags);
        }

        private static String escape(String value) {
            return value.replace("\\", "\\\\").replace("|", "\\|").replace(",", "\\,");
        }

        private static String tagKey(List<String> tags) {
            List<String> sorted = new ArrayList<>(tags);
            Collections.sort(sorted);
            StringBuilder key = new StringBuilder();
            for (String tag : sorted) {
                if (key.length() > 0) key.append(',');
                key.append(escape(tag));
            }
            return key.toString();
        }

        String displaySummary() {
            StringBuilder tags = new StringBuilder();
            for (String tag : includeTags) tags.append(" +").append(tag);
            for (String tag : excludeTags) tags.append(" −").append(tag);
            String label = tags.length() == 0 ? keyword
                    : keyword.isEmpty() ? tags.toString().trim() : keyword + " ·" + tags;
            return label.codePointCount(0, label.length()) <= 32 ? label
                    : label.substring(0, label.offsetByCodePoints(0, 31)) + "…";
        }

        Query withSort(Sort nextSort) {
            return new Query(keyword, scope, includeTags, excludeTags, nextSort, timeRange);
        }

        Query withTimeRange(TimeRange nextTime) {
            return new Query(keyword, scope, includeTags, excludeTags, sort, nextTime);
        }

        Query withScope(Scope nextScope) {
            return new Query(keyword, nextScope, includeTags, excludeTags, sort, timeRange);
        }

        Query withoutIncludeTag(String tag) {
            List<String> next = new ArrayList<>(includeTags);
            next.remove(normalizeTag(tag));
            return new Query(keyword, scope, next, excludeTags, sort, timeRange);
        }

        Query withoutExcludeTag(String tag) {
            List<String> next = new ArrayList<>(excludeTags);
            next.remove(normalizeTag(tag));
            return new Query(keyword, scope, includeTags, next, sort, timeRange);
        }

        Query withoutAllExcludeTags() {
            return new Query(keyword, scope, includeTags, null, sort, timeRange);
        }

        Query withoutAllIncludeTags() {
            return new Query(keyword, scope, null, excludeTags, sort, timeRange);
        }
    }

    private static String foldWidth(String raw) {
        StringBuilder folded = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            folded.append(c >= '！' && c <= '～' ? (char) (c - 0xfee0) : c);
        }
        return folded.toString();
    }

    private static String cleanTagInput(String raw) {
        if (raw == null) return "";
        String text = Normalizer.normalize(raw, Normalizer.Form.NFKC);
        text = CONTROLS.matcher(text).replaceAll(" ");
        return SPACES.matcher(text).replaceAll(" ").trim();
    }

    static String normalizeTag(String raw) {
        String tag = cleanTagInput(raw);
        int start = 0;
        while (start < tag.length() && "+-# ".indexOf(tag.charAt(start)) >= 0) start++;
        tag = tag.substring(start);
        return tag.codePointCount(0, tag.length()) <= 32 ? tag : "";
    }

    static boolean hasExcludePrefix(String raw) {
        return cleanTagInput(raw).startsWith("-");
    }

    private static LinkedHashSet<String> normalizedTags(List<String> tags) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (tags != null) {
            for (String raw : tags) {
                String tag = normalizeTag(raw);
                if (!tag.isEmpty()) result.add(tag);
            }
        }
        return result;
    }

    private static List<String> immutableList(LinkedHashSet<String> values) {
        return Collections.unmodifiableList(new ArrayList<>(values));
    }

    private static final List<TagGroup> DEFAULT_GROUPS = Collections.unmodifiableList(Arrays.asList(
            new TagGroup("主題A漫", Arrays.asList("劇情向", "校園", "純愛", "人妻", "師生", "近親",
                    "百合", "YAOI", "性轉", "NTR", "偽娘", "癡女", "全彩", "女性向")),
            new TagGroup("角色 / 扮演", Arrays.asList("蘿莉", "禦姐", "熟女", "正太", "巨乳", "貧乳",
                    "女王", "教師", "女僕", "護士", "泳裝", "眼鏡", "連褲襪", "其他制服", "兔女郎")),
            new TagGroup("特殊PLAY", Arrays.asList("群交", "足交", "SM", "肛交", "阿黑顏", "藥物",
                    "扶他", "調教", "野外露出", "催眠", "自慰", "觸手", "獸交")),
            new TagGroup("其他", Arrays.asList("CG集", "重口", "獵奇", "非H", "血腥暴力"))
    ));

    static List<TagGroup> defaultTagGroups() {
        return DEFAULT_GROUPS;
    }
}
