package com.dsh.jmdown.standalone;

import android.os.SystemClock;
import java.io.IOException;
import java.util.Collections;
import org.json.JSONObject;

/** Immutable result of one search request, including already resolved album metadata. */
final class SearchResponse {
    final JmClient.SearchPage page;
    final AlbumInfo album;
    final long loadedAt = SystemClock.elapsedRealtime();

    private SearchResponse(JmClient.SearchPage page, AlbumInfo album) {
        this.page = page;
        this.album = album;
    }

    static SearchResponse fetch(JmClient client, JmSearchSpec.Query query, int number) throws Exception {
        String id = number == 1 ? query.directAlbumId() : "";
        if (!id.isEmpty()) {
            // album() already initializes the client and follows series redirects.
            client.checkCancelled();
            JSONObject resolved = client.album(id);
            client.checkCancelled();
            JmClient.SearchHit hit = JmClient.parseSearchHit(resolved);
            if (hit == null) throw new IOException("作品资料不完整");
            JmClient.SearchPage page = new JmClient.SearchPage(1, 1, 1,
                    Collections.singletonList(hit), hit.id, false, false);
            return new SearchResponse(page, AlbumInfo.from(hit.id, resolved));
        }

        JmClient.SearchPage page = client.searchPage(query, number);
        if (page.hits.isEmpty() && (page.rawCount > 0 || (number == 1 && page.total > 0)))
            throw new IOException("搜索结果格式异常");
        return new SearchResponse(page, null);
    }
}
