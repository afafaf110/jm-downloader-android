package com.dsh.jmdown.standalone;

import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Unified download storage path normalization, SAF tree URI resolution,
 * and output directory routing (pure Android SDK API 24-34).
 */
public final class DownloadPaths {
    public static final String PREF_CUSTOM_DIR = "custom_download_dir";
    public static final String DEFAULT_FOLDER_NAME = "JM 下载";
    private static final String EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents";
    private static final String INVALID_SEGMENT_CHARS = ":*?\"<>|";

    private DownloadPaths() {}

    static File externalRoot() {
        return Environment.getExternalStorageDirectory();
    }

    public static File defaultRoot() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                DEFAULT_FOLDER_NAME);
    }

    private static File canonicalOrNull(File file) {
        try {
            return file.getCanonicalFile();
        } catch (IOException | SecurityException ignored) {
            return null;
        }
    }

    private static boolean tooLong(String path) {
        return path.length() >= 4096 || path.getBytes(StandardCharsets.UTF_8).length >= 4096;
    }

    private static boolean validSegment(String part) {
        if (part.trim().isEmpty() || ".".equals(part) || "..".equals(part)
                || part.getBytes(StandardCharsets.UTF_8).length > 255) return false;
        for (int index = 0; index < part.length(); index++) {
            char value = part.charAt(index);
            if (value == '/' || value == '\\' || Character.isISOControl(value)
                    || INVALID_SEGMENT_CHARS.indexOf(value) >= 0) return false;
            if (Character.isSurrogate(value)) {
                if (index + 1 >= part.length() || !Character.isSurrogatePair(value, part.charAt(index + 1))) return false;
                index++;
            }
        }
        return true;
    }

    private static String stripTrailingSlashes(String path) {
        int end = path.length();
        while (end > 1 && path.charAt(end - 1) == '/') {
            end--;
        }
        return path.substring(0, end);
    }

    private static String matchRootPrefix(String path, String rootPrefix) {
        if (rootPrefix == null || rootPrefix.isEmpty()) return null;
        if (path.equals(rootPrefix)) return "";
        if (path.startsWith(rootPrefix + "/")) {
            return path.substring(rootPrefix.length() + 1);
        }
        return null;
    }

    /**
     * Normalizes a user-supplied directory path.
     * - Empty/null input returns "" (meaning default location).
     * - Supports /storage/emulated/0/..., /sdcard/..., or relative paths like "Download/JM漫画".
     * - Strictly forbids "..", ".", control characters, invalid filename characters, and paths
     *   outside external storage root.
     * - Returns null when the input is invalid or unsafe.
     */
    public static String normalizeUserPath(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if (tooLong(raw)) return null;
        for (int index = 0; index < raw.length(); index++) {
            if (Character.isISOControl(raw.charAt(index))) return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;

        String unified = trimmed.replace('\\', '/');
        File extRoot = externalRoot();
        if (extRoot == null) return null;
        File canonRoot = canonicalOrNull(extRoot);
        if (canonRoot == null) return null;
        String canonRootPath = stripTrailingSlashes(canonRoot.getPath().replace('\\', '/'));
        String rawRootPath = stripTrailingSlashes(extRoot.getAbsolutePath().replace('\\', '/'));

        String stripped = stripTrailingSlashes(unified);
        String relative = matchRootPrefix(stripped, canonRootPath);
        if (relative == null) relative = matchRootPrefix(stripped, rawRootPath);
        boolean matchedRoot = relative != null;
        boolean isAbsolute = matchedRoot || unified.startsWith("/");
        if (!matchedRoot && isAbsolute) {
            relative = matchRootPrefix(stripped, "/storage/emulated/0");
            if (relative == null) relative = matchRootPrefix(stripped, "/sdcard");
            if (relative == null) return null;
        } else if (!matchedRoot) {
            relative = unified;
        }

        List<String> segments = new ArrayList<>();
        if (!relative.isEmpty()) {
            String[] parts = relative.split("/", -1);
            for (String part : parts) {
                if (part.isEmpty()) continue;
                if (!validSegment(part)) return null;
                segments.add(part);
            }
        }
        if (!isAbsolute && segments.isEmpty()) {
            return null;
        }

        File target = canonRoot;
        for (String segment : segments) {
            target = new File(target, segment);
        }

        if (tooLong(target.getPath())) return null;
        File canonTarget = canonicalOrNull(target);
        if (!target.equals(canonTarget) || (target.exists() && !target.isDirectory())) return null;
        String targetPath = stripTrailingSlashes(canonTarget.getPath().replace('\\', '/'));
        if (!targetPath.equals(canonRootPath) && !targetPath.startsWith(canonRootPath + "/")) {
            return null;
        }
        return targetPath;
    }

    /**
     * Resolves an ACTION_OPEN_DOCUMENT_TREE SAF URI on primary external storage into
     * an absolute filesystem path under /storage/emulated/0 (or Environment.getExternalStorageDirectory()).
     * Returns null for unsupported providers or non-primary storage volumes (e.g. removable SD cards).
     */
    public static String resolveTreeUri(Uri treeUri) {
        if (treeUri == null) return null;
        if (!"content".equals(treeUri.getScheme())
                || !EXTERNAL_STORAGE_AUTHORITY.equals(treeUri.getEncodedAuthority())
                || treeUri.getEncodedQuery() != null || treeUri.getEncodedFragment() != null) return null;
        String path = treeUri.getEncodedPath();
        if (path == null || !path.startsWith("/tree/") || path.length() == 6
                || path.indexOf('/', 6) >= 0) return null;
        final String docId;
        try {
            docId = DocumentsContract.getTreeDocumentId(treeUri);
        } catch (IllegalArgumentException | NullPointerException ignored) {
            return null;
        }
        if (docId == null) return null;
        int colon = docId.indexOf(':');
        if (colon <= 0) return null;
        String volume = docId.substring(0, colon);
        String rel = docId.substring(colon + 1);
        // A tree ID must identify one exact directory, without collapsing empty segments.
        if (rel.startsWith("/") || rel.endsWith("/") || rel.contains("//")
                || rel.indexOf('\\') >= 0 || !rel.equals(rel.trim())
                || rel.indexOf('\uFFFD') >= 0) return null;
        if ("primary".equalsIgnoreCase(volume)) {
            if (rel.isEmpty()) {
                File root = externalRoot();
                return root == null ? null : normalizeUserPath(root.getAbsolutePath());
            }
            return normalizeUserPath(rel);
        }
        if ("home".equalsIgnoreCase(volume)) {
            String mapped = rel.isEmpty()
                    ? Environment.DIRECTORY_DOCUMENTS
                    : Environment.DIRECTORY_DOCUMENTS + "/" + rel;
            return normalizeUserPath(mapped);
        }
        return null;
    }

    public static boolean isCustom(String customDir) {
        String norm = normalizeUserPath(customDir);
        return norm != null && !norm.isEmpty();
    }

    private static String requireValidPath(String customDir) {
        String norm = normalizeUserPath(customDir);
        if (norm == null) throw new IllegalArgumentException("保存目录无效，请重新选择内部存储目录");
        return norm;
    }

    public static File imagesRoot(String customDir) {
        String norm = requireValidPath(customDir);
        return norm.isEmpty() ? defaultRoot() : new File(norm);
    }

    public static File pdfDir(String customDir) {
        return exportDir(customDir, "JM PDF");
    }

    public static File zipDir(String customDir) {
        return exportDir(customDir, "JM ZIP");
    }

    private static File exportDir(String customDir, String name) {
        File directory = checkedChild(imagesRoot(customDir), name);
        if (directory.exists() && !directory.isDirectory()) {
            throw new IllegalArgumentException("导出目录已被同名文件占用：" + name);
        }
        return directory;
    }

    static File checkedChild(File parent, String name) {
        if (parent == null || !parent.isAbsolute() || name == null || !validSegment(name)) {
            throw new IllegalArgumentException("保存子路径无效，请更换目录");
        }
        File child = new File(parent, name);
        if (tooLong(child.getPath()) || !child.equals(canonicalOrNull(child))) {
            throw new IllegalArgumentException("保存子路径无效，请更换目录");
        }
        return child;
    }

    public static String shortDisplay(String customDir) {
        String norm = normalizeUserPath(customDir);
        if (norm == null) return "保存目录无效，请重新选择";
        if (norm.isEmpty()) {
            return "默认位置 · Download / JM 下载";
        }
        String rel = relativeFromExternalRoot(norm);
        if (rel == null) {
            return norm;
        }
        if (rel.isEmpty()) {
            return "内部存储";
        }
        return "内部存储 / " + rel.replace("/", " / ");
    }

    /** Returns a friendly relative path for pre-filling the input box, or full path if root. */
    static String editablePath(String customDir) {
        String norm = normalizeUserPath(customDir);
        if (norm == null || norm.isEmpty()) return "";
        String rel = relativeFromExternalRoot(norm);
        if (rel != null && !rel.isEmpty()) return rel;
        return norm;
    }

    private static String relativeFromExternalRoot(String normalizedPath) {
        File extRoot = externalRoot();
        if (extRoot != null) {
            File canonical = canonicalOrNull(extRoot);
            if (canonical == null) return null;
            String canonRoot = stripTrailingSlashes(canonical.getPath().replace('\\', '/'));
            String rel = matchRootPrefix(normalizedPath, canonRoot);
            if (rel != null) return rel;
            String rawRoot = stripTrailingSlashes(extRoot.getAbsolutePath().replace('\\', '/'));
            rel = matchRootPrefix(normalizedPath, rawRoot);
            if (rel != null) return rel;
        }
        return matchRootPrefix(normalizedPath, "/storage/emulated/0");
    }
}
