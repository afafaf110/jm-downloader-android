package com.dsh.jmdown.standalone;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

final class SearchHistoryStore {
    static final int MAX_ENTRIES = 16;
    private static final String PREFS = "jm-search-history";
    private static final String ENTRIES = "entries_v1";

    private SearchHistoryStore() {}

    static final class Entry {
        final String key;
        final String label;
        final JmSearchSpec.Query query;
        final long savedAt;

        Entry(JmSearchSpec.Query query, long savedAt) {
            key = query.historyKey();
            String direct = query.directAlbumId();
            String prefix = query.scope == JmSearchSpec.Scope.ALL ? "" : query.scope.label + " · ";
            label = direct.isEmpty() ? prefix + query.displaySummary() : "JM " + direct;
            this.query = query;
            this.savedAt = savedAt;
        }
    }

    private static SharedPreferences preferences(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static synchronized List<Entry> load(Context ctx) {
        try {
            return parseEntries(preferences(ctx).getString(ENTRIES, "[]"));
        } catch (ClassCastException invalidPreference) {
            return Collections.emptyList();
        }
    }

    static synchronized List<Entry> record(Context ctx, JmSearchSpec.Query query) {
        List<Entry> current = load(ctx);
        if (query == null || query.isBrowseMode()) return current;
        List<Entry> next = prepend(current, query, System.currentTimeMillis());
        preferences(ctx).edit().putString(ENTRIES, serializeEntries(next)).apply();
        return next;
    }

    static List<Entry> prepend(List<Entry> current, JmSearchSpec.Query query, long now) {
        if (query == null || query.isBrowseMode()) return current;
        Entry first = new Entry(query, now);
        List<Entry> next = new ArrayList<>();
        next.add(first);
        for (Entry entry : current) {
            if (!entry.key.equals(first.key)) next.add(entry);
            if (next.size() == MAX_ENTRIES) break;
        }
        return Collections.unmodifiableList(next);
    }

    static synchronized List<Entry> remove(Context ctx, String key) {
        List<Entry> next = new ArrayList<>(load(ctx));
        next.removeIf(entry -> entry.key.equals(key));
        preferences(ctx).edit().putString(ENTRIES, serializeEntries(next)).apply();
        return Collections.unmodifiableList(next);
    }

    static synchronized void clear(Context ctx) {
        preferences(ctx).edit().remove(ENTRIES).apply();
    }

    // Keys and labels are derived from the normalized query on every read.
    static String serializeEntries(List<Entry> entries) {
        JSONArray array = new JSONArray();
        try {
            for (Entry entry : entries) {
                JSONObject row = new JSONObject();
                row.put("keyword", entry.query.keyword);
                row.put("scope", entry.query.scope.apiValue);
                row.put("includeTags", new JSONArray(entry.query.includeTags));
                row.put("excludeTags", new JSONArray(entry.query.excludeTags));
                row.put("sort", entry.query.sort.apiValue);
                row.put("time", entry.query.timeRange.apiValue);
                row.put("savedAt", entry.savedAt);
                array.put(row);
                if (array.length() == MAX_ENTRIES) break;
            }
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
        return array.toString();
    }

    static List<Entry> parseEntries(String json) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        List<Entry> entries = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try {
            JSONTokener input = new JSONTokener(json);
            JSONArray array = new JSONArray(input);
            if (input.nextClean() != 0) return Collections.emptyList();
            for (int i = 0; i < array.length() && entries.size() < MAX_ENTRIES; i++) {
                JSONObject row = array.optJSONObject(i);
                if (row == null) continue;
                Object keyword = row.opt("keyword");
                JmSearchSpec.Query query = new JmSearchSpec.Query(
                        keyword instanceof String ? (String) keyword : "",
                        JmSearchSpec.Scope.fromApiValue(row.optInt("scope", 0)),
                        tags(row.optJSONArray("includeTags")), tags(row.optJSONArray("excludeTags")),
                        JmSearchSpec.Sort.fromApiValue(row.optString("sort")),
                        JmSearchSpec.TimeRange.fromApiValue(row.optString("time")));
                if (query.isBrowseMode()) continue;
                Entry entry = new Entry(query, row.optLong("savedAt", 0));
                if (seen.add(entry.key)) entries.add(entry);
            }
        } catch (JSONException | RuntimeException malformed) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(entries);
    }

    private static List<String> tags(JSONArray array) {
        List<String> tags = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                Object tag = array.opt(i);
                if (tag instanceof String) tags.add((String) tag);
            }
        }
        return tags;
    }
}
