package org.local.gamebox.provider;

import org.local.gamebox.Platform;

import java.io.File;
import java.util.List;

/** One external content source. Pages never touch URLs directly. */
public interface ContentProvider {
    class RomEntry {
        public String name;      // 下载文件名，e.g. "Snow Bros. (Japan).zip"
        public Platform platform;
        public long size;        // 文件字节数（用来显示体积/进度）
        /** 可直接 GET 的镜像列表，best first。空表示由 provider 自己拼地址（街机）。 */
        public java.util.List<String> urls = new java.util.ArrayList<>();
        /** urls[] 里那份字节的 CRC32；有则下载时边下边校验。 */
        public String crc32;
        /** 目录里的质量标签：official / unlicensed / aftermarket / pirate / beta / proto / demo / hack。 */
        public String quality;
    }

    interface Progress { void onProgress(long got, long total); }

    String id();        // "archive.org"
    String label();     // 设置页展示名

    /** Called once with an application context for providers that read bundled assets. */
    void attach(android.content.Context ctx);

    /** 整个平台的目录。 */
    List<RomEntry> catalog(Platform platform) throws Exception;

    /** 在 catalog() 上做本地过滤。 */
    List<RomEntry> search(Platform platform, String query, int limit);

    /** Download one entry to dest. */
    void download(RomEntry e, File dest, Progress cb) throws Exception;

    /**
     * Cover art for a rom base name; null if upstream confirmed 404.
     * Throws on transient network errors so callers can retry later.
     */
    File cover(Platform platform, String romBase) throws Exception;

    /** Connectivity check; returns latency ms, throws on failure. */
    long probe() throws Exception;
}
