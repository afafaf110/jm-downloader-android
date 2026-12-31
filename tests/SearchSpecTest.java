package com.dsh.jmdown.standalone;

import java.util.Arrays;
import java.util.Collections;

/** No Android runtime, network, or external test framework required. */
public final class SearchSpecTest {
    private static int checks;

    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
        checks++;
    }

    private static JmSearchSpec.Query query(String text) {
        return new JmSearchSpec.Query(text, null, null, null, null, null);
    }

    private static void input() {
        for (String text : new String[]{"0042", "JM 42", "ｊｍ：００４２", "JM #42", "JM-42",
                "https://example.org/album/42/title?from=list", "/photo/42/#part"}) {
            check("42".equals(query(text).directAlbumId()), "direct ID " + text);
            check(query(text).historyKey().equals(query("42").historyKey()), "same album " + text);
        }
        for (String text : new String[]{"", "0", "JM0", "42 43", "2024 作品", "①", "1234567890123",
                "https://example.org/album/42?next=/album/43", "JM42 JM43", "chapter/42"}) {
            check(query(text).directAlbumId().isEmpty(), "not a single ID " + text);
        }
        check(query("　月  光\tABC\n").keyword.equals("月 光 ABC"), "pasted spaces");
        check(query("　 ").isBrowseMode(), "empty browsing");
        check(query("Ｃ＋＋").buildSearchQuery().equals("Ｃ＋＋"), "preserve title punctuation");
        JmSearchSpec.Query tags = new JmSearchSpec.Query("42", null, Arrays.asList("#A", "+A", "B"),
                Collections.singletonList("－B"), null, null);
        check(tags.directAlbumId().isEmpty(), "tags must not be bypassed by an ID");
        check(tags.buildSearchQuery().equals("42 +A -B"), "exclusion wins");
        check(tags.withoutAllIncludeTags().buildSearchQuery().equals("42 -B"), "remove inclusion");
        check(tags.withoutAllExcludeTags().buildSearchQuery().equals("42 +A"), "remove exclusion");
    }

    private static void keys() {
        JmSearchSpec.Query base = query("Sketch");
        for (JmSearchSpec.Query changed : new JmSearchSpec.Query[]{
                base.withScope(JmSearchSpec.Scope.AUTHOR), base.withSort(JmSearchSpec.Sort.VIEWS),
                base.withTimeRange(JmSearchSpec.TimeRange.MONTH), query("sketch"), query("Sketch|A"),
                new JmSearchSpec.Query("Sketch", null, null, Collections.singletonList("A"), null, null)}) {
            check(!changed.requestKey().equals(base.requestKey()), "different request " + changed.requestKey());
        }
        check(base.historyKey().equals(base.withSort(JmSearchSpec.Sort.LIKES).historyKey()),
                "history remembers the latest sort without duplicates");
        check(!query("").requestKey().equals(query("").withSort(JmSearchSpec.Sort.PHOTOS).requestKey()),
                "browse sorting");
        JmSearchSpec.Query a = new JmSearchSpec.Query("a", null, Arrays.asList("b", "c"), null, null, null);
        JmSearchSpec.Query b = new JmSearchSpec.Query("a", null, Arrays.asList("c", "b"), null, null, null);
        JmSearchSpec.Query c = new JmSearchSpec.Query("a", null, Collections.singletonList("b,c"), null, null, null);
        check(a.requestKey().equals(b.requestKey()), "tag order");
        check(!a.requestKey().equals(c.requestKey()), "escaped tag delimiters");
    }

    private static void pages() {
        SearchPaging cursor = new SearchPaging();
        cursor.append(53, 20, 19, false);
        check(cursor.hasMore && cursor.page == 1, "short first page");
        cursor.append(-1, 25, 24, false);
        check(cursor.hasMore && cursor.total == 53, "preserve previous total");
        cursor.append(53, 8, 8, false);
        check(!cursor.hasMore && cursor.page == 3, "count raw rows, not unique IDs");
        cursor = new SearchPaging();
        cursor.append(-1, 4, 4, false);
        check(cursor.hasMore, "unknown page size and total");
        cursor.append(0, 3, 3, false);
        check(cursor.hasMore && cursor.total == -1, "inconsistent zero total");
        cursor.append(100, 3, 0, false);
        check(!cursor.hasMore && cursor.repeated, "repeated last page with stale total");
        cursor = new SearchPaging();
        cursor.append(-1, 1, 1, true);
        check(!cursor.hasMore, "direct result");
        cursor = new SearchPaging();
        cursor.append(0, 0, 0, false);
        check(!cursor.hasMore && cursor.total == 0, "empty result");
    }

    public static void main(String[] args) {
        input();
        keys();
        pages();
        System.out.println("PASS " + checks + " search checks");
    }
}
