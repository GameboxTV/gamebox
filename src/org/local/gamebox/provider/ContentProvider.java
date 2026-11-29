package org.local.gamebox.provider;

import java.io.File;
import java.util.List;

/** One external content source. Pages never touch URLs directly. */
public interface ContentProvider {
    class RomEntry {
        public String name;      // zip file name, e.g. "Snow Bros. (Japan).zip"
        public String platform;
        public long size;        // byte size of the zip, from the source listing
    }

    interface Progress { void onProgress(long got, long total); }

    String id();        // "archive.org"
    String label();     // 设置页展示名

    /** Called once with an application context for providers that read bundled assets. */
    void attach(android.content.Context ctx);

    /** Full catalog for a platform (may use local cache; force=false). */
    List<RomEntry> catalog(String platform, boolean force) throws Exception;

    /** Local filter of catalog(). */
    List<RomEntry> search(String platform, String query, int limit);

    /** Download one entry to dest. */
    void download(RomEntry e, File dest, Progress cb) throws Exception;

    /**
     * Cover art for a rom base name; null if upstream confirmed 404.
     * Throws on transient network errors so callers can retry later.
     */
    File cover(String platform, String romBase) throws Exception;

    /** Connectivity check; returns latency ms, throws on failure. */
    long probe() throws Exception;
}
