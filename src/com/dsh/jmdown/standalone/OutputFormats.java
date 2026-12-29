package com.dsh.jmdown.standalone;

/** DownloadService output selection bits. */
public final class OutputFormats {
    public static final int IMAGES = 1;
    public static final int PDF = 2;
    public static final int ZIP = 4;
    public static final int ALL = IMAGES | PDF | ZIP;

    private OutputFormats() {}

    static int resolve(boolean explicit, int formats, boolean legacyPdf) {
        return explicit ? formats & ALL : IMAGES | (legacyPdf ? PDF : 0);
    }

    static boolean includes(int formats, int format) {
        return (formats & format) != 0;
    }
}
