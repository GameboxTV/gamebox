package org.local.gamebox.provider;

import org.local.gamebox.Platform;

import java.io.File;
import java.util.List;

/**
 * 一个 ROM 来源：能列目录、能搜、能下。
 *
 * 以前这个 seam 叫 ContentProvider，把「找 ROM」和「找封面」硬塞在同一个接口里，
 * 结果两个 adapter 各自只实现一半：封面源把 catalog/search/download 写成空壳，
 * ROM 源把 cover 写成 return null。接口按供应商切，不按能力切。
 */
public interface RomSource {
    class RomEntry {
        public String name;      // zip 文件名，例如 "Snow Bros. (Japan).zip"
        public Platform platform;
        public long size;        // 上游给的字节数，0 = 不知道
    }

    interface Progress { void onProgress(long got, long total); }

    String id();        // "archive.org"
    String label();     // 设置页展示名

    /** 整个平台的目录。 */
    List<RomEntry> catalog(Platform platform) throws Exception;

    /** 在 catalog() 上做本地过滤。 */
    List<RomEntry> search(Platform platform, String query, int limit);

    /** 下一个。null 约定见 Net.getFile：文件已在 dest 或抛异常。 */
    void download(RomEntry e, File dest, Progress cb) throws Exception;

    /** 连通性检查，返回毫秒；失败抛异常。 */
    long probe() throws Exception;
}
