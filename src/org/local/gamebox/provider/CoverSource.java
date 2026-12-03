package org.local.gamebox.provider;

import org.local.gamebox.Platform;

import java.io.File;

/**
 * 封面来源。
 *
 * <p>缓存放哪、叫什么文件名，是这个模块自己的 implementation —— 以前它以 static 方法 cacheFile() 的形式漏给四个界面（海报卡、下载页、详情页、大厅），
 * 界面于是自己拼路径、自己 delete()，绕过了 seam。
 */
public interface CoverSource {
    String id();

    String label(android.content.Context c);

    /** 本地缓存文件。可能不存在，调用方自己判断。 */
    File cached(Platform platform, String romBase);

    /** 取封面：有缓存就用缓存，没有就去上游要。 null = 上游确认没有；抛异常 = 这次不行，可以留到下次再试。 */
    File get(Platform platform, String romBase) throws Exception;

    /** 丢掉缓存重新取（「刷新封面」用）。null / 抛异常的约定同 get()。 */
    File refresh(Platform platform, String romBase) throws Exception;

    /** 缓存里现在有多少张。 */
    int count();

    /** 清空缓存。 */
    void clearAll();

    /** 连通性检查，返回毫秒；失败抛异常。 */
    long probe() throws Exception;
}
