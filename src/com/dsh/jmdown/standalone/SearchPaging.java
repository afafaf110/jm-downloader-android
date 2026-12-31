package com.dsh.jmdown.standalone;

/** One cursor per submitted query. Failed attempts do not advance the cursor. */
final class SearchPaging {
    int page;
    long total = -1;
    private long consumed;
    boolean hasMore;
    boolean repeated;

    void append(long reportedTotal, int rawCount, int added, boolean direct) {
        page++;
        consumed += rawCount;
        // Some nodes omit total on later pages, or report zero alongside real hits.
        if (reportedTotal > 0 || (reportedTotal == 0 && consumed == 0)) total = reportedTotal;
        repeated = rawCount > 0 && added == 0;
        // Page sizes vary by endpoint. Count server rows before filtering duplicate IDs.
        // With no reliable total, allow another manual request until the data stops.
        hasMore = !direct && rawCount > 0 && !repeated && (total < 0 || consumed < total);
    }
}
