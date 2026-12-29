package com.dsh.jmdown.standalone;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.IntConsumer;

/** Ordered batch preview; failed or duplicate inputs never erase earlier results. */
final class AlbumBatchPreview {
    interface Lookup { AlbumInfo get(String requestedId) throws Exception; }

    static final class Row {
        final String requestedId, label, title, coverId;
        final AlbumInfo info;
        Row(String requestedId, String label, AlbumInfo info) {
            this.requestedId = requestedId;
            this.label = label;
            this.title = info == null ? "解析失败，可重试" : info.title;
            this.coverId = info == null ? null : info.id;
            this.info = info;
        }
    }

    static final class Result {
        final List<Row> rows = new ArrayList<>();
        final LinkedHashSet<String> downloadIds = new LinkedHashSet<>();
        int failed;
        int duplicates;
    }

    static Result resolve(List<String> ids, Lookup lookup, IntConsumer beforeItem) {
        Result result = new Result();
        HashMap<String, AlbumInfo> resolved = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            String id = ids.get(i);
            beforeItem.accept(i);
            String prefix = (i + 1) + ". JM " + id;
            try {
                if (!resolved.containsKey(id)) resolved.put(id, lookup.get(id));
                AlbumInfo album = resolved.get(id);
                if (album == null) throw new IllegalArgumentException("Missing album");
                String identity = id.equals(album.id) ? prefix : prefix + " → JM " + album.id;
                boolean distinct = result.downloadIds.add(album.id);
                if (!distinct) result.duplicates++;
                result.rows.add(new Row(id, identity + (distinct ? "" : " · 同一本，已合并"), album));
            } catch (CancellationException error) {
                throw error;
            } catch (Exception error) {
                if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                resolved.put(id, null);
                result.rows.add(new Row(id, prefix, null));
                result.failed++;
            }
        }
        return result;
    }
}
