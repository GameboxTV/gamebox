package org.local.gamebox.provider;

import org.local.gamebox.Platform;

import java.io.File;
import java.util.List;

/**
 * 一个 ROM 来源：能列目录、能搜、能下。
 *
 * <p>现在只有一个实现（{@link FeedRomSource}，读当前内容源），seam 留着是因为 它把「目录长什么样」挡在了界面外面 —— 下载页不知道
 * feed、crc、镜像，只知道条目。
 *
 * <p>以前这个 seam 叫 ContentProvider，把「找 ROM」和「找封面」硬塞在同一个接口里， 结果两个 adapter 各自只实现一半。接口按供应商切，不按能力切。
 */
public interface RomSource {
    class RomEntry {
        /** 身份：规范名，不带扩展名（feed 的 name）。 */
        public String name;

        /** 落盘文件名，例如 "Snow Bros. (Japan).zip"。容器格式由来源决定。 */
        public String file;

        public Platform platform;

        /** 上游给的字节数，0 = 不知道。 */
        public long size;

        /** 容器的 crc32，null = 不知道（就没有传输校验）。 */
        public String crc32;

        /** 下载地址，按顺序试。 */
        public String[] urls;
    }

    interface Progress {
        void onProgress(long got, long total);
    }

    String id(); // "gamebox-feed"

    String label(android.content.Context c); // 设置页展示名

    /** 整个平台的目录。 */
    List<RomEntry> catalog(Platform platform) throws Exception;

    /** 在 catalog() 上做本地过滤。 */
    List<RomEntry> search(Platform platform, String query, int limit);

    /** 下一个。null 约定见 Net.getFile：文件已在 dest 或抛异常。 */
    void download(RomEntry e, File dest, Progress cb) throws Exception;

    /** 连通性检查，返回毫秒；失败抛异常。 */
    long probe() throws Exception;
}
