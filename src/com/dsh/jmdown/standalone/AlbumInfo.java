package com.dsh.jmdown.standalone;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Plain-text snapshot of /album metadata. Empty fields were not reported. */
final class AlbumInfo {
    private static final Pattern COUNT = Pattern.compile("[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+");

    final String id;
    final String title;
    final String author;
    final String likes;
    final String views;
    final String comments;
    final String favorites;
    final String pages;
    final String description;
    final String tags;
    final String source;

    private AlbumInfo(String id, JSONObject album) {
        this.id = id;
        String reportedTitle = firstText(album, "name", "title");
        title = !reportedTitle.isEmpty() ? reportedTitle : id.isEmpty() ? "未知作品" : "JM " + id;
        author = list(album.opt("author"), "、");
        likes = firstCount(album, "likes", "like_count");
        views = firstCount(album, "total_views", "views", "view_count");
        comments = firstCount(album, "comment_total", "comment_count", "comments");
        // Deliberately do not consider is_favorite (account state), or an ambiguous favorites key.
        favorites = firstCount(album, "favorite_count", "favorites_count", "favorite_total",
                "favorites_total", "total_favorites", "total_favorite");
        pages = firstCount(album, "total_photos", "page_count", "total_pages", "pages");
        description = firstText(album, "description", "desc");
        tags = list(album.opt("tags"), " · ");
        source = firstText(album, "source");
    }

    static AlbumInfo from(String id, JSONObject album) {
        if (album == null) album = new JSONObject();
        String canonicalId = id == null ? "" : id.trim();
        if (canonicalId.isEmpty()) canonicalId = firstCount(album, "id");
        return new AlbumInfo(canonicalId, album);
    }

    private static String text(Object value) {
        if (!(value instanceof String)) return "";
        String text = ((String) value).trim();
        return "null".equalsIgnoreCase(text) ? "" : text;
    }

    private static String firstText(JSONObject album, String... keys) {
        for (String key : keys) {
            String value = text(album.opt(key));
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private static String list(Object value, String separator) {
        if (!(value instanceof JSONArray)) return text(value);
        Set<String> values = new LinkedHashSet<>();
        JSONArray array = (JSONArray) value;
        for (int i = 0; i < array.length(); i++) {
            String item = text(array.opt(i));
            if (!item.isEmpty()) values.add(item);
        }
        StringBuilder result = new StringBuilder();
        for (String item : values) {
            if (result.length() != 0) result.append(separator);
            result.append(item);
        }
        return result.toString();
    }

    private static String firstCount(JSONObject album, String... keys) {
        for (String key : keys) {
            Object value = album.opt(key);
            if (value instanceof Number) {
                try {
                    BigDecimal number = new BigDecimal(value.toString());
                    if (number.signum() >= 0) return number.toBigIntegerExact().toString();
                } catch (ArithmeticException | NumberFormatException ignored) {
                    // Negative, fractional, and invalid numbers are not counts.
                }
            } else if (value instanceof String) {
                String number = ((String) value).trim();
                if (COUNT.matcher(number).matches()) return number;
            }
        }
        return "";
    }
}
